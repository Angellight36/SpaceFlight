package com.angellight.spacegame.server;

import com.angellight.spacegame.GameState;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.PrintStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Optional;
import java.util.function.LongSupplier;
import com.angellight.engine.Engine.RenderFrame;

/** Reports state on the scheduler thread, optionally mirroring each report to a file. */
final class HeadlessDiagnostics implements RenderFrame, AutoCloseable {
    private final GameState state;
    private final LongSupplier updates;
    private final PrintStream terminal;
    private final BufferedWriter file;
    private long lastReportedUpdate = -1;

    HeadlessDiagnostics(GameState state, LongSupplier updates, PrintStream terminal, Optional<Path> file) throws IOException {
        this.state = state;
        this.updates = updates;
        this.terminal = terminal;
        this.file = file.isPresent() ? open(file.orElseThrow()) : null;
    }

    private static BufferedWriter open(Path path) throws IOException {
        Path absolutePath = path.toAbsolutePath().normalize();
        Path parent = absolutePath.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        return Files.newBufferedWriter(absolutePath, StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
    }

    @Override
    public void render() {
        long update = updates.getAsLong();
        String report = "Simulation seconds: " + state.getSimulationSeconds() + "\n"
                + "Updates: " + update + "\n"
                + "Environment: " + state.getEnvironment().getArgument() + "\n"
                + "Physical bodies: " + state.physics.bodies.size() + "\n\n";
        terminal.print(report);
        terminal.flush();
        if (file != null) {
            try {
                file.write(report);
                file.flush();
            } catch (IOException failure) {
                throw new UncheckedIOException(failure);
            }
        }
        lastReportedUpdate = update;
    }

    /** Emits the final state even when the run ended before the next diagnostic deadline. */
    void writeFinal() {
        if (lastReportedUpdate != updates.getAsLong()) {
            render();
        }
    }

    @Override
    public void close() throws IOException {
        if (file != null) {
            file.close();
        }
    }
}
