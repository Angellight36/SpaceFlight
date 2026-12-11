package com.angellight.spacegame.physics;

// TODO [DAMAGE-REWORK] Review this code when reworking damage and collision results.

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class ImpactStressEstimatorTest {
    @Test
    void usesLongerConfiguredDurationSmallerAreaAndBothImpulseAxes() {
        StructuralMaterial first = material(0.01, 0.004);
        StructuralMaterial second = material(0.02, 0.002);

        ImpactStressEstimator.Estimate estimate = ImpactStressEstimator.estimate(first, second, 0.04, 0.03);

        assertEquals(0.02, estimate.durationSeconds(), 0);
        assertEquals(0.002, estimate.effectiveContactAreaSquareMeters(), 0);
        assertEquals(2, estimate.normalForceNewtons(), 1e-12);
        assertEquals(1.5, estimate.tangentialForceNewtons(), 1e-12);
        assertEquals(1250, estimate.stressPascals(), 1e-9);
    }

    @Test
    void estimatesOneConfiguredBodyAgainstAnUndamageableBody() {
        StructuralMaterial material = material(0.005, 0.003);

        ImpactStressEstimator.Estimate estimate = ImpactStressEstimator.estimate(material, null, 0.01, 0);

        assertEquals(0.005, estimate.durationSeconds(), 0);
        assertEquals(0.003, estimate.effectiveContactAreaSquareMeters(), 0);
        assertEquals(2 / 0.003, estimate.stressPascals(), 1e-6);
    }

    @Test
    void rejectsMissingMaterialsAndInvalidImpulses() {
        assertThrows(IllegalArgumentException.class, new NoMaterials());
        assertThrows(IllegalArgumentException.class, new NegativeImpulse());
        assertThrows(IllegalArgumentException.class, new InvalidMaterial());
    }

    private static StructuralMaterial material(double duration, double area) {
        return new StructuralMaterial(2700, 1e6, 2e6, 1e4, 1e5, 100, 1e5, 1e4, 2, duration, area);
    }

    private static final class NoMaterials implements org.junit.jupiter.api.function.Executable {
        @Override public void execute() { ImpactStressEstimator.estimate(null, null, 0, 0); }
    }

    private static final class NegativeImpulse implements org.junit.jupiter.api.function.Executable {
        @Override public void execute() { ImpactStressEstimator.estimate(material(0.01, 0.01), null, -1, 0); }
    }

    private static final class InvalidMaterial implements org.junit.jupiter.api.function.Executable {
        @Override public void execute() { new StructuralMaterial(2700, 2e6, 1e6, 1, 1, 0, 1, 1, 1, 0.01, 1); }
    }
}
