package com.angellight.spacegame.diagnostics;

// TODO [DAMAGE-REWORK] Review this code when reworking damage and collision results.

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.angellight.spacegame.GameInitializer;
import com.angellight.spacegame.GameSimulation;
import com.angellight.spacegame.GameState;
import com.angellight.spacegame.network.DiagnosticCapturePacket;
import com.angellight.spacegame.physics.MechanicalDamageSystem;
import com.angellight.spacegame.physics.MechanicalImpact;
import com.angellight.spacegame.physics.PhysicalBody;
import com.angellight.spacegame.physics.StructuralFailure;
import com.angellight.spacegame.ship.SpaceShip;
import com.angellight.spacegame.world.SimulationEnvironment;

class DiagnosticRecorderIntegrationTest {
    @Test
    void followsRespawnAndRecordsReplacementThroughStructuralFailure(@TempDir Path outputRoot) throws Exception {
        GameState state = GameInitializer.createWorld(SimulationEnvironment.EMPTY_SPACE);
        GameState.Player player = GameInitializer.spawnPlayer(state, 1);
        SpaceShip wreck = player.spacecraft();
        wreck.becomeWreck();
        long wreckId = wreck.physicalBody.getID();
        DiagnosticCapturePacket request = DiagnosticCapturePacket.startFollowing(DiagnosticCapturePacket.KINEMATICS | DiagnosticCapturePacket.STRUCTURE);
        Path captureDirectory;
        try (DiagnosticRecorder recorder = DiagnosticRecorder.open(request, player.id(), wreckId, outputRoot)) {
            captureDirectory = Path.of(recorder.relativePath());
            recorder.recordUpdate(state.getSimulationSeconds(), false, wreck.physicalBody, state);

            SpaceShip replacement = GameInitializer.respawnPlayer(state, player);
            long replacementId = replacement.physicalBody.getID();
            recorder.transitionTarget(replacementId, "respawn", state.getSimulationSeconds());
            assertTrue(replacementId != wreckId);
            recorder.recordUpdate(state.getSimulationSeconds(), false, replacement.physicalBody, state);

            GameSimulation simulation = new GameSimulation(state);
            simulation.setStructuralDamageTrace(recorder);
            simulation.advance(1d / 240, 2, Map.of());
            recorder.recordUpdate(state.getSimulationSeconds(), false, replacement.physicalBody, state);
            simulation.advance(1d / 240, 2, Map.of());
            recorder.recordUpdate(state.getSimulationSeconds(), false, replacement.physicalBody, state);
            simulation.advance(1d / 240, 2, Map.of());

            var material = replacement.physicalBody.getStructuralIntegrity().material();
            double impulse = material.ultimateStrengthPascals() * material.effectiveContactAreaSquareMeters() * material.estimatedImpactDurationSeconds() * 2;
            PhysicalBody impactPartner = new PhysicalBody(state.identification, 1);
            MechanicalImpact impact = new MechanicalImpact(replacement.physicalBody, impactPartner, impulse, 0, 0);
            MechanicalDamageSystem damage = new MechanicalDamageSystem(state.physics);
            List<StructuralFailure> failures = damage.applyImpactBatch(state.getSimulationSeconds(), List.of(impact), recorder, 3, 0, 0);
            state.applyStructuralFailures(failures);
            assertTrue(replacement.physicalBody.getStructuralIntegrity().failed());
            assertTrue(replacement.isWreck());
            recorder.recordUpdate(state.getSimulationSeconds(), false, replacement.physicalBody, state);
        }

        assertIdentityTransition(captureDirectory.resolve("events.csv"), wreckId, replacementIdFrom(captureDirectory));
        assertHealthyAndFailedKinematics(captureDirectory.resolve("kinematics.csv"), replacementIdFrom(captureDirectory));
        assertImpactFailure(captureDirectory.resolve("structure.csv"));
        assertTrue(Files.readAllLines(captureDirectory.resolve("load_contributions.csv")).size() > 1);
        assertRecordedSubdivisions(captureDirectory.resolve("structure.csv"));
        assertCsvColumnCounts(captureDirectory.resolve("events.csv"));
        assertCsvColumnCounts(captureDirectory.resolve("kinematics.csv"));
        assertCsvColumnCounts(captureDirectory.resolve("structure.csv"));
        assertCsvColumnCounts(captureDirectory.resolve("load_contributions.csv"));
    }

    private static long replacementIdFrom(Path captureDirectory) throws IOException {
        for (String row : Files.readAllLines(captureDirectory.resolve("events.csv"))) {
            String[] fields = row.split(",", -1);
            if (fields.length > 7 && fields[4].equals("IDENTITY_TRANSITION")) return Long.parseLong(fields[7]);
        }
        throw new AssertionError("Missing respawn identity transition");
    }

    private static void assertIdentityTransition(Path events, long wreckId, long replacementId) throws IOException {
        boolean found = false;
        for (String row : Files.readAllLines(events)) {
            String[] fields = row.split(",", -1);
            if (fields.length > 7 && fields[4].equals("IDENTITY_TRANSITION")) {
                assertEquals(Long.toString(wreckId), fields[6]);
                assertEquals(Long.toString(replacementId), fields[7]);
                found = true;
            }
        }
        assertTrue(found);
    }

    private static void assertHealthyAndFailedKinematics(Path kinematics, long replacementId) throws IOException {
        Double healthyTime = null;
        Double failedTime = null;
        for (String row : Files.readAllLines(kinematics)) {
            String[] fields = row.split(",", -1);
            if (fields.length > 22 && fields[4].equals(Long.toString(replacementId))) {
                if (fields[22].equals("true")) {
                    assertEquals("true", fields[7]);
                    failedTime = Double.parseDouble(fields[2]);
                } else {
                    healthyTime = Double.parseDouble(fields[2]);
                }
            }
        }
        assertTrue(healthyTime != null && failedTime != null && failedTime > healthyTime, "The recording must sample the replacement before and after structural failure; healthy=" + healthyTime + ", failed=" + failedTime);
    }

    private static void assertRecordedSubdivisions(Path structure) throws IOException {
        boolean subdivisionZero = false;
        boolean subdivisionOne = false;
        for (String row : Files.readAllLines(structure)) {
            String[] fields = row.split(",", -1);
            if (fields.length > 2 && fields[4].equals("CONTINUOUS") && fields[1].equals("0")) {
                subdivisionZero |= fields[2].equals("0");
                subdivisionOne |= fields[2].equals("1");
            }
        }
        assertTrue(subdivisionZero && subdivisionOne, "Structural events must retain each physics subdivision rather than only the outer update");
    }

    private static void assertImpactFailure(Path structure) throws IOException {
        List<String> rows = Files.readAllLines(structure);
        String[] header = rows.get(0).split(",", -1);
        int eventColumn = column(header, "event");
        int mechanismColumn = column(header, "failure_mechanism");
        int failureTimeColumn = column(header, "failure_simulation_seconds");
        int impactDamageColumn = column(header, "instantaneous_impact_damage");
        int yieldColumn = column(header, "yield_strength_used_pa");
        int ultimateColumn = column(header, "ultimate_strength_used_pa");
        boolean found = false;
        for (int index = 1; index < rows.size(); index++) {
            String[] fields = rows.get(index).split(",", -1);
            if (fields[eventColumn].equals("IMPACT") && !fields[mechanismColumn].equals("none")) {
                assertTrue(Double.parseDouble(fields[failureTimeColumn]) >= 0);
                assertTrue(Double.parseDouble(fields[impactDamageColumn]) > 0);
                assertTrue(Double.parseDouble(fields[yieldColumn]) > 0);
                assertTrue(Double.parseDouble(fields[ultimateColumn]) > 0);
                found = true;
            }
        }
        assertTrue(found, "The structural capture should preserve the actual impact failure calculation");
    }

    private static int column(String[] header, String name) {
        for (int index = 0; index < header.length; index++) {
            if (header[index].equals(name)) return index;
        }
        throw new AssertionError("Missing CSV column " + name);
    }

    private static void assertCsvColumnCounts(Path csv) throws IOException {
        List<String> rows = Files.readAllLines(csv);
        int expectedColumns = rows.get(0).split(",", -1).length;
        for (int index = 1; index < rows.size(); index++) {
            assertEquals(expectedColumns, rows.get(index).split(",", -1).length, "CSV row width at line " + (index + 1) + " in " + csv.getFileName());
        }
    }
}
