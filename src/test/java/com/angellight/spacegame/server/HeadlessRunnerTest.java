package com.angellight.spacegame.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.api.io.TempDir;
import com.angellight.engine.Engine.SimulationUpdate;
import com.angellight.engine.SimulationLoop;
import com.angellight.spacegame.GameState;
import com.angellight.spacegame.GameSimulation;
import com.angellight.spacegame.GameStateProvider;
import com.angellight.spacegame.serialization.SaveStorage;
import com.angellight.spacegame.serialization.SerializationBuffer;
import com.angellight.spacegame.world.SimulationEnvironment;

class HeadlessRunnerTest {
    @Test
    void defaultsAndOverridesAreParsed() {
        HeadlessOptions defaults = HeadlessOptions.parse(new String[0]);
        assertEquals(240, defaults.updatesPerSecond());
        assertEquals(ServerLoop.DEFAULT_PHYSICS_SUBSTEPS, defaults.substeps());
        assertEquals(1, defaults.diagnosticsPerSecond());
        assertTrue(defaults.duration().isEmpty());
        assertEquals(SimulationEnvironment.SOLAR_SYSTEM, defaults.environment());

        HeadlessOptions configured = HeadlessOptions.parse(new String[] {"--updates-per-second=120", "--substeps=7", "--diagnostics-per-second=8", "--duration=0.25", "--environment=single-planet", "--save-directory=other saves", "--save=finish.save", "--diagnostics-file=out/log.txt"});
        assertEquals(120, configured.updatesPerSecond());
        assertEquals(7, configured.substeps());
        assertEquals(8, configured.diagnosticsPerSecond());
        assertEquals(0.25, configured.duration().orElseThrow());
        assertEquals(SimulationEnvironment.SINGLE_PLANET, configured.environment());
        assertEquals(Path.of("other saves"), configured.saveDirectory().orElseThrow());
        assertEquals("finish.save", configured.saveFile().orElseThrow());
        assertEquals(Path.of("out/log.txt"), configured.diagnosticsFile().orElseThrow());
    }

    @Test
    void conflictingInvalidAndUnknownOptionsAreRejected() {
        assertThrows(IllegalArgumentException.class, new Parse("--load=world.save", "--environment=empty-space"));
        assertThrows(IllegalArgumentException.class, new Parse("--substeps=1", "--substeps=2"));
        assertThrows(IllegalArgumentException.class, new Parse("--updates-per-second=0"));
        assertThrows(IllegalArgumentException.class, new Parse("--updates-per-second=1000000001"));
        assertThrows(IllegalArgumentException.class, new Parse("--substeps=nope"));
        assertThrows(IllegalArgumentException.class, new Parse("--diagnostics-per-second=-1"));
        assertThrows(IllegalArgumentException.class, new Parse("--duration=NaN"));
        assertThrows(IllegalArgumentException.class, new Parse("--duration=-1"));
        assertThrows(IllegalArgumentException.class, new Parse("--unknown=value"));
    }

    @Test
    void diagnosticFrequencyValidationDependsOnExecutionMode() {
        assertEquals(0.625, HeadlessOptions.parse(new String[] {"--diagnostics-per-second=0.625", "--unrestricted"}).diagnosticsPerSecond());
        assertEquals(0, HeadlessOptions.parse(new String[] {"--unrestricted", "--diagnostics-per-second=0"}).diagnosticsPerSecond());
        assertEquals(Double.MAX_VALUE, HeadlessOptions.parse(new String[] {"--unrestricted", "--diagnostics-per-second=" + Double.MAX_VALUE}).diagnosticsPerSecond());
        for (String invalid : new String[] {"-0.5", "NaN", "Infinity", "-Infinity", "1e309", "bad"}) {
            assertThrows(IllegalArgumentException.class, new Parse("--unrestricted", "--diagnostics-per-second=" + invalid));
        }
        for (String invalid : new String[] {"0", "0.625", "1.0", "1000000001"}) {
            assertThrows(IllegalArgumentException.class, new Parse("--diagnostics-per-second=" + invalid));
        }
        assertEquals(8, HeadlessOptions.parse(new String[] {"--diagnostics-per-second=8"}).diagnosticsPerSecond());
    }

    @Test
    void unrestrictedFractionalReportsKeepTheRemainderBetweenUpdates(@TempDir Path directory) throws IOException {
        Path log = directory.resolve("fractional.txt");
        HeadlessMain.main(new String[] {"--unrestricted", "--environment=empty-space", "--duration=8.25", "--updates-per-second=4", "--substeps=1", "--diagnostics-per-second=0.625", "--diagnostics-file=" + log});

        var updates = Files.readAllLines(log).stream().filter(HeadlessRunnerTest::isUpdateCount).toList();
        assertEquals(java.util.List.of("Updates: 7", "Updates: 13", "Updates: 20", "Updates: 26", "Updates: 32", "Updates: 33"), updates);
    }

    @Test
    void unrestrictedZeroFrequencyKeepsOnlyTheFinalReport(@TempDir Path directory) throws IOException {
        Path log = directory.resolve("final-only.txt");
        HeadlessMain.main(new String[] {"--unrestricted", "--environment=empty-space", "--duration=2", "--updates-per-second=4", "--substeps=1", "--diagnostics-per-second=0", "--diagnostics-file=" + log});

        assertEquals("Simulation seconds: 2.0\nUpdates: 8\nEnvironment: empty-space\nPhysical bodies: 0\n\n", Files.readString(log));
    }

    private static boolean isUpdateCount(String line) {
        return line.startsWith("Updates: ");
    }

    @Test
    void shortenedUpdateUsesConfiguredSubstepsAndLaterCallbacksAreIgnored() {
        GameState state = com.angellight.spacegame.TestWorlds.create(SimulationEnvironment.SINGLE_PLANET);
        GameState expected = com.angellight.spacegame.TestWorlds.create(SimulationEnvironment.SINGLE_PLANET);
        Counter completion = new Counter();
        try (GameSimulation reference = new GameSimulation(expected); HeadlessLoop loop = new HeadlessLoop(new GameStateProvider(state), 7, OptionalDouble.of(0.125), completion)) {
            SimulationLoop desktopCallback = loop;
            SimulationUpdate independentCallback = loop;
            assertTrue(desktopCallback.getRunCondition().shouldRun());
            desktopCallback.step(0.0625, null, null);
            independentCallback.update(0.25);
            independentCallback.update(0.25);
            reference.advance(0.0625, 7);
            reference.advance(0.0625, 7);
            assertEquals(0.125, state.getSimulationSeconds());
            assertEquals(serialized(expected), serialized(state));
            assertEquals(2, loop.getUpdates());
            assertEquals(1, completion.count);
            assertFalse(desktopCallback.getRunCondition().shouldRun());
        }
    }

    @Test
    void omittedDurationLeavesTheLoopRunning() {
        GameState state = com.angellight.spacegame.TestWorlds.create(SimulationEnvironment.EMPTY_SPACE);
        Counter completion = new Counter();
        try (HeadlessLoop loop = new HeadlessLoop(new GameStateProvider(state), 1, OptionalDouble.empty(), completion)) {
            loop.update(0.25);
            loop.update(0.25);
            assertEquals(0.5, state.getSimulationSeconds());
            assertFalse(loop.isComplete());
            assertEquals(0, completion.count);
        }
    }

    @Test
    void schedulerResumesAFixedDurationAndWritesFinalStateAndDiagnostics(@TempDir Path directory) throws IOException {
        SaveStorage storage = new SaveStorage(directory);
        GameState initial = com.angellight.spacegame.TestWorlds.create(SimulationEnvironment.SINGLE_PLANET);
        try (GameSimulation simulation = new GameSimulation(initial)) {
            simulation.advance(0.25, 4);
        }
        storage.saveNew("start.save", initial);
        Path log = directory.resolve("reports").resolve("diagnostics.txt");

        HeadlessMain.main(new String[] {"--save-directory=" + directory, "--load=start.save", "--save=final.save", "--diagnostics-file=" + log, "--duration=0.09375", "--updates-per-second=32", "--substeps=3", "--diagnostics-per-second=4"});

        assertEquals(0.25, storage.load("start.save").getSimulationSeconds());
        GameState result = storage.load("final.save");
        try (GameSimulation reference = new GameSimulation(initial)) {
            for (int i = 0; i < 3; i++) reference.advance(0.03125, 3);
        }
        assertEquals(serialized(initial), serialized(result));
        assertEquals("Simulation seconds: 0.34375\nUpdates: 3\nEnvironment: single-planet\nPhysical bodies: 1\n\n", Files.readString(log));
    }

    @Test
    void diagnosticsMirrorReportsAndSuppressDuplicateFinalOutput(@TempDir Path directory) throws IOException {
        GameState state = com.angellight.spacegame.TestWorlds.create(SimulationEnvironment.EMPTY_SPACE);
        Counter updates = new Counter();
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        Path log = directory.resolve("diagnostics.txt");
        try (PrintStream terminal = new PrintStream(bytes, true, StandardCharsets.UTF_8);
                HeadlessDiagnostics diagnostics = new HeadlessDiagnostics(state, updates::getCount, terminal, Optional.of(log))) {
            diagnostics.render();
            try (GameSimulation simulation = new GameSimulation(state)) {
                simulation.step(0.125);
            }
            updates.run();
            diagnostics.writeFinal();
            diagnostics.writeFinal();
        }
        String output = bytes.toString(StandardCharsets.UTF_8);
        assertEquals(output, Files.readString(log));
        assertTrue(output.contains("Physical bodies: 0\n\nSimulation seconds: 0.125\nUpdates: 1"));
        assertEquals(2, output.split("Simulation seconds: ", -1).length - 1);
    }

    private static String serialized(GameState state) {
        SerializationBuffer data = new SerializationBuffer();
        data.put("GameState", state);
        return data.toString();
    }

    private record Parse(String... args) implements Executable {
        @Override
        public void execute() {
            HeadlessOptions.parse(args);
        }
    }

    private static final class Counter implements Runnable {
        private int count;

        @Override
        public void run() {
            count++;
        }

        private long getCount() {
            return count;
        }
    }
}
