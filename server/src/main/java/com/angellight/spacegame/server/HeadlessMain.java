package com.angellight.spacegame.server;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.OptionalDouble;
import com.angellight.engine.Engine;
import com.angellight.spacegame.GameInitializer;
import com.angellight.spacegame.GameState;
import com.angellight.spacegame.GameStateProvider;
import com.angellight.spacegame.serialization.SaveStorage;

/** Starts the independent Engine scheduler with no desktop window. */
public final class HeadlessMain {
    private HeadlessMain() {
    }

    /**
     * Starts the rendering-free simulator with optional load, duration and diagnostic settings.
     *
     * @param args command-line options for the starting state, simulated duration and output files
     * @throws IOException if a requested save or diagnostics file cannot be read or written
     */
    public static void main(String[] args) throws IOException {
        if (args.length == 1 && args[0].equals("--help")) {
            System.out.print(HeadlessOptions.USAGE);
            return;
        }
        HeadlessOptions options = HeadlessOptions.parse(args);

        if (options.unrestricted()) {
            runUnrestricted(options);
        }
        else {
            run(options);
        }

    }

    /** Runs a loaded or generated state under the engine scheduler, then emits diagnostics and an optional save. */
    static void run(HeadlessOptions options) throws IOException {
        Path defaultDirectory = Path.of(System.getProperty("user.home"), "SpaceFlight", "saves");
        SaveStorage storage = new SaveStorage(options.saveDirectory().orElse(defaultDirectory));
        GameState state = options.loadFile().isPresent() ? storage.load(options.loadFile().orElseThrow()) : GameInitializer.createWorld(options.environment());
        GameStateProvider states = new GameStateProvider(state);
        Engine engine = new Engine();
        HeadlessLoop loop = new HeadlessLoop(states, options.substeps(), options.duration(), engine::stop);

        try (loop; HeadlessDiagnostics diagnostics = new HeadlessDiagnostics(state, loop::getUpdates, System.out, options.diagnosticsFile())) {
            engine.setSimulationUpdatesPerSecond(options.updatesPerSecond());
            engine.setRenderFramesPerSecond((int) options.diagnosticsPerSecond());
            engine.setSimulationUpdate(loop);
            engine.setRenderFrame(diagnostics);

            if (!loop.isComplete()) {
                engine.run();
            }
            diagnostics.writeFinal();
        } catch (UncheckedIOException failure) {
            throw failure.getCause();
        }

        if (options.saveFile().isPresent()) {
            storage.saveNew(options.saveFile().orElseThrow(), state);
        }
    }
    /** Runs the same headless simulation without scheduler pacing, then emits diagnostics and an optional save. */
    static void runUnrestricted(HeadlessOptions options) throws IOException {
        Path defaultDirectory = Path.of(System.getProperty("user.home"), "SpaceFlight", "saves");
        SaveStorage storage = new SaveStorage(options.saveDirectory().orElse(defaultDirectory));
        GameState state = options.loadFile().isPresent() ? storage.load(options.loadFile().orElseThrow()) : GameInitializer.createWorld(options.environment());
        GameStateProvider states = new GameStateProvider(state);
        HeadlessLoop loop = new HeadlessLoop(states, options.substeps(), options.duration(), HeadlessMain::onUnrestrictedComplete);

        try (loop; HeadlessDiagnostics diagnostics = new HeadlessDiagnostics(state, loop::getUpdates, System.out, options.diagnosticsFile())) {

            if (!loop.isComplete()) {
                unrestrictedRunActual(loop, diagnostics, options);
            }
            diagnostics.writeFinal();
        } catch (UncheckedIOException failure) {
            throw failure.getCause();
        }

        if (options.saveFile().isPresent()) {
            storage.saveNew(options.saveFile().orElseThrow(), state);
        }
    }

    private static void unrestrictedRunActual(HeadlessLoop loop, HeadlessDiagnostics diagnostics, HeadlessOptions options) {
        double secondsPerUpdate = 1d / options.updatesPerSecond();
        double reportsPerUpdate = Math.min(1, options.diagnosticsPerSecond() / options.updatesPerSecond());
        long lastReport = 0;

        while (!loop.isComplete()) {
            loop.update(secondsPerUpdate);
            if (reportsPerUpdate == 0) {
                continue;
            }
            // Using the total update count carries forward the fractional part of each interval.
            long report = (long) (loop.getUpdates() * reportsPerUpdate);
            if (report > lastReport) {
                lastReport = report;
                diagnostics.render();
            }
        }
    }

    private static void onUnrestrictedComplete() {
    }
}
