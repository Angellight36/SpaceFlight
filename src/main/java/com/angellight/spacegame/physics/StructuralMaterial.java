package com.angellight.spacegame.physics;

// TODO [DAMAGE-REWORK] Review this code when reworking damage and collision results.

/**
 * Immutable SI material strengths and mechanical damage tuning. Damage resistance values are
 * expressed per raw integrity point: Pa per point for instantaneous and accumulated damage,
 * and Pa seconds per point for sustained damage. The accumulation threshold applies to each
 * impact and to the amplitude of a rising continuous-load excursion from its latest local trough.
 *
 * @param densityKilogramsPerCubicMeter material density in kg/m³, independent of the current body's mass
 * @param yieldStrengthPascals full-integrity threshold for overload damage, in pascals
 * @param ultimateStrengthPascals full-integrity threshold for catastrophic failure, in pascals
 * @param instantaneousDamageResistance stress above yield in pascals required to remove one raw point on an impact
 * @param sustainedDamageResistance overload exposure in Pa·s required to remove one raw point
 * @param minStressToCountTowardsAccumulation minimum impact stress or continuous load excursion added to fatigue
 *     exposure, in pascals
 * @param accumulatedStressCapacityPascals rolling stress exposure allowed before fatigue causes damage, in pascals
 * @param accumulatedStressDamageResistance excess rolling exposure in pascals required to remove one raw point
 * @param stressAccumulationWindowSeconds time in simulated seconds for which stress contributes to fatigue
 * @param estimatedImpactDurationSeconds hypothetical deformation time in seconds used to estimate impact force
 * @param effectiveContactAreaSquareMeters assumed impact patch in m² used to convert average force to stress
 */
public record StructuralMaterial(double densityKilogramsPerCubicMeter, double yieldStrengthPascals, double ultimateStrengthPascals, double instantaneousDamageResistance, double sustainedDamageResistance, double minStressToCountTowardsAccumulation, double accumulatedStressCapacityPascals, double accumulatedStressDamageResistance, double stressAccumulationWindowSeconds, double estimatedImpactDurationSeconds, double effectiveContactAreaSquareMeters) {
    /**
     * Creates a material with SI strengths, damage resistances and contact estimates.
     *
     * @param densityKilogramsPerCubicMeter material density in kg/m³, independent of the current body's mass
     * @param yieldStrengthPascals full-integrity stress threshold for overload damage in pascals
     * @param ultimateStrengthPascals full-integrity stress causing catastrophic failure, at least the yield
     *     strength
     * @param instantaneousDamageResistance stress in pascals above yield required to remove one raw point on an
     *     impact
     * @param sustainedDamageResistance amount of overload exposure in Pa·s required to remove one raw point
     * @param minStressToCountTowardsAccumulation minimum impact stress or continuous excursion amplitude added to
     *     fatigue exposure, in pascals
     * @param accumulatedStressCapacityPascals rolling stress exposure in pascals permitted before fatigue causes
     *     damage
     * @param accumulatedStressDamageResistance excess rolling exposure in pascals required to remove one raw point
     * @param stressAccumulationWindowSeconds time in simulated seconds for which stress contributes to fatigue
     * @param estimatedImpactDurationSeconds hypothetical deformation time in seconds used to estimate average
     *     impact force
     * @param effectiveContactAreaSquareMeters assumed impact patch in m² used to estimate stress
     * @throws IllegalArgumentException if a value is nonfinite, violates its sign constraint, or places ultimate
     *     strength below yield
     */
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
