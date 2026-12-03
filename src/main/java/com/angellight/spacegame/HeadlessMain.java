package com.angellight.spacegame;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import com.angellight.engine.Engine;
import com.angellight.spacegame.serialization.SaveStorage;

/** Starts the independent Engine scheduler with no desktop window. */
public final class HeadlessMain {
    private HeadlessMain() { }

    public static void main(String[] args) throws IOException {
        if (args.length == 1 && args[0].equals("--help")) {
            System.out.print(HeadlessOptions.USAGE);
            return;
        }
        HeadlessOptions options = HeadlessOptions.parse(args);
        run(options);
    }

    static void run(HeadlessOptions options) throws IOException {
        Path defaultDirectory = Path.of(System.getProperty("user.home"), "SpaceFlight", "saves");
        SaveStorage storage = new SaveStorage(options.saveDirectory().orElse(defaultDirectory));
        GameState state = options.loadFile().isPresent() ? storage.load(options.loadFile().orElseThrow()) : GameInitializer.create(options.environment());
        GameStateProvider states = new GameStateProvider(state);
        Engine engine = new Engine();
        HeadlessLoop loop = new HeadlessLoop(states, options.substeps(), options.duration(), engine::stop);

        try (HeadlessDiagnostics diagnostics = new HeadlessDiagnostics(state, loop::getUpdates, System.out, options.diagnosticsFile())) {
            engine.setSimulationUpdatesPerSecond(options.updatesPerSecond());
            engine.setRenderFramesPerSecond(options.diagnosticsPerSecond());
            engine.setSimulationUpdate(loop);
            engine.setRenderFrame(diagnostics);

            if (!loop.isComplete()) engine.run();
            diagnostics.writeFinal();
        } catch (UncheckedIOException failure) {
            throw failure.getCause();
        }

        if (options.saveFile().isPresent()) storage.saveNew(options.saveFile().orElseThrow(), state);
    }
}
