package com.angellight.spacegame;

import static org.junit.jupiter.api.Assertions.*;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import com.angellight.engine.Registry;

class GameSimulationHeadlessTest {
    @Test
    void standaloneJvmAdvancesWithoutLoadingClientInputSnapshotsOrWindowHosts() throws Exception {
        String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        String classpath = String.join(File.pathSeparator, location(GameState.class), location(GameSimulationHeadlessProbe.class), location(Registry.class));
        Path output = Path.of("build", "reports", "headless-simulation.log");
        Files.createDirectories(output.getParent());
        Process process = new ProcessBuilder(java, "-Djava.awt.headless=true", "-Xlog:class+load=info", "-cp", classpath, GameSimulationHeadlessProbe.class.getName()).redirectErrorStream(true).redirectOutput(output.toFile()).start();
        try {
            assertTrue(process.waitFor(20, TimeUnit.SECONDS), "Headless probe did not finish");
            String log = Files.readString(output);
            assertEquals(0, process.exitValue(), log);
            assertTrue(log.contains("HEADLESS_SIMULATION_OK"));
            assertFalse(log.contains("com.angellight.engine.input."));
            assertFalse(log.contains("com.angellight.engine.window."));
            assertFalse(log.contains("com.angellight.spacegame.snapshot."));
            assertFalse(log.contains("com.angellight.spacegame.inspection."));
            assertFalse(log.contains("com.angellight.spacegame.GameLoop source:"));
        } finally {
            if (process.isAlive()) {
                process.destroyForcibly();
            }
        }
    }

    private static String location(Class<?> type) throws Exception {
        return Path.of(type.getProtectionDomain().getCodeSource().getLocation().toURI()).toString();
    }
}
