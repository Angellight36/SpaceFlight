package com.angellight.spacegame.physics;

/**
 * Immutable SI material strengths and mechanical damage tuning. Damage resistance values are
 * expressed per raw integrity point: Pa per point for instantaneous and accumulated damage,
 * and Pa seconds per point for sustained damage. The accumulation threshold applies to an
 * individual impact stress or a positive continuous stress increase.
 */
public record StructuralMaterial(double densityKilogramsPerCubicMeter, double yieldStrengthPascals, double ultimateStrengthPascals, double instantaneousDamageResistance, double sustainedDamageResistance, double minStressToCountTowardsAccumulation, double accumulatedStressCapacityPascals, double accumulatedStressDamageResistance, double stressAccumulationWindowSeconds, double estimatedImpactDurationSeconds, double effectiveContactAreaSquareMeters) {
    public StructuralMaterial {
        requirePositiveFinite(densityKilogramsPerCubicMeter, "Density");
        requirePositiveFinite(yieldStrengthPascals, "Yield strength");
        if (!Double.isFinite(ultimateStrengthPascals) || ultimateStrengthPascals < yieldStrengthPascals) {
            throw new IllegalArgumentException("Ultimate strength must be finite and at least the yield strength");
        }
        requirePositiveFinite(instantaneousDamageResistance, "Instantaneous damage resistance");
        requirePositiveFinite(sustainedDamageResistance, "Sustained damage resistance");
        if (!Double.isFinite(minStressToCountTowardsAccumulation) || minStressToCountTowardsAccumulation < 0) {
            throw new IllegalArgumentException("Accumulation threshold must be finite and nonnegative");
        }
        if (!Double.isFinite(accumulatedStressCapacityPascals) || accumulatedStressCapacityPascals < 0) {
            throw new IllegalArgumentException("Accumulated stress capacity must be finite and nonnegative");
        }
        requirePositiveFinite(accumulatedStressDamageResistance, "Accumulated stress damage resistance");
        requirePositiveFinite(stressAccumulationWindowSeconds, "Stress accumulation window");
        requirePositiveFinite(estimatedImpactDurationSeconds, "Estimated impact duration");
        requirePositiveFinite(effectiveContactAreaSquareMeters, "Effective contact area");
    }

    private static void requirePositiveFinite(double value, String name) {
        if (!Double.isFinite(value) || value <= 0) {
            throw new IllegalArgumentException(name + " must be positive and finite");
        }
    }
}
