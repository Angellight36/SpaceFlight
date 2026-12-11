package com.angellight.spacegame.client.inspection;

// TODO [DAMAGE-REWORK] Review this code when reworking damage and collision results.

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;

import org.junit.jupiter.api.Test;

import com.angellight.spacegame.GameInitializer;
import com.angellight.spacegame.physics.ImpactStressEstimator;
import com.angellight.spacegame.physics.StructuralIntegrity;
import com.angellight.spacegame.snapshot.SnapshotContext;
import com.angellight.spacegame.snapshot.SnapshotGenerator;
import com.angellight.spacegame.world.SimulationEnvironment;

class StructuralDiagnosticsTextTest {
    @Test
    void explainsShipIntegrityMaterialStressImpactDamageAndFailureFromSnapshot() {
        var state = GameInitializer.create(SimulationEnvironment.EMPTY_SPACE);
        var ship = state.getFirstPlayer().spacecraft();
        StructuralIntegrity integrity = ship.physicalBody.getStructuralIntegrity();
        integrity.applyContinuousStress(12_345, 0, "support reaction", 1.0);
        integrity.applyImpact(new ImpactStressEstimator.Estimate(0.004, 0.02, 20_000_000, 0, 1_000_000_000), "projectile impact", 88, 1.25);
        integrity.applyImpact(new ImpactStressEstimator.Estimate(0.004, 0.02, 0, 0, 0), "contact after failure", 89, 1.5);
        ship.becomeWreck();
        SnapshotGenerator generator = new SnapshotGenerator();
        generator.publish(state, Map.of(), new SnapshotContext(4, 1.5, 1, "empty-space"));

        String text = StructuralDiagnosticsText.format(generator.snapshotOf(ship.physicalBody).orElseThrow());

        assertTrue(text.contains("STRUCTURAL INTEGRITY"));
        assertTrue(text.contains("Integrity 0.0000 / 100.0000 (0.00%)"));
        assertTrue(text.contains("Yield 250000 Pa base"));
        assertTrue(text.contains("Ultimate 3.00000e+06 Pa base"));
        assertTrue(text.contains("Accumulated stress"));
        assertTrue(text.contains("Current sustained stress 12345.0 Pa"));
        assertTrue(text.contains("Most recent impact 0.00000 N / 0.00000 Pa at 1.50000 s | source: contact after failure (other body #89)"));
        assertTrue(text.contains("Most recent damage 100.000 integrity points at 1.25000 s | source: projectile impact (other body #88)"));
        assertTrue(text.contains("Original failure: catastrophic by projectile impact at 1.25000 s (other body #88)"));
        assertTrue(text.contains("Later impact on failed wreck at 1.50000 s | source: contact after failure (other body #89)"));
        assertTrue(text.contains("Operational: no (wreck)"));
    }
}
