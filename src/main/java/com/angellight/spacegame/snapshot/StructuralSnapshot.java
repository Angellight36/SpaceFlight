package com.angellight.spacegame.snapshot;

import java.util.Objects;

import com.angellight.spacegame.physics.StructuralIntegrity;

/** Immutable authoritative inspection data for one configured structural component. */
public record StructuralSnapshot(double integrity, double maximumIntegrity, double baseYieldStrengthPascals, double effectiveYieldStrengthPascals, double baseUltimateStrengthPascals, double effectiveUltimateStrengthPascals, double accumulatedStressPascals, double stressCapacityPascals, double currentSustainedStressPascals, double estimatedImpactForceNewtons, double estimatedImpactStressPascals, double lastImpactSimulationSeconds, String lastImpactSource, long lastImpactOtherBodyId, double recentDamage, String recentDamageSource, double recentDamageSimulationSeconds, long recentDamageOtherBodyId, boolean failed, boolean catastrophicFailure, String failureSource, long failureOtherBodyId, double failureSimulationSeconds) implements SnapshotComponent {
    public StructuralSnapshot {
        requireFiniteNonnegative(integrity, "integrity");
        requireFinitePositive(maximumIntegrity, "maximumIntegrity");
        if (integrity > maximumIntegrity) {
            throw new IllegalArgumentException("Structural snapshot integrity cannot exceed its maximum");
        }
        requireFiniteNonnegative(baseYieldStrengthPascals, "baseYieldStrengthPascals");
        requireFiniteNonnegative(effectiveYieldStrengthPascals, "effectiveYieldStrengthPascals");
        requireFiniteNonnegative(baseUltimateStrengthPascals, "baseUltimateStrengthPascals");
        requireFiniteNonnegative(effectiveUltimateStrengthPascals, "effectiveUltimateStrengthPascals");
        requireFiniteNonnegative(accumulatedStressPascals, "accumulatedStressPascals");
        requireFiniteNonnegative(stressCapacityPascals, "stressCapacityPascals");
        requireFiniteNonnegative(currentSustainedStressPascals, "currentSustainedStressPascals");
        requireFiniteNonnegative(estimatedImpactForceNewtons, "estimatedImpactForceNewtons");
        requireFiniteNonnegative(estimatedImpactStressPascals, "estimatedImpactStressPascals");
        requireAtLeastMinusOne(lastImpactSimulationSeconds, "lastImpactSimulationSeconds");
        Objects.requireNonNull(lastImpactSource, "lastImpactSource");
        requireFiniteNonnegative(recentDamage, "recentDamage");
        requireAtLeastMinusOne(recentDamageSimulationSeconds, "recentDamageSimulationSeconds");
        Objects.requireNonNull(recentDamageSource, "recentDamageSource");
        if (lastImpactOtherBodyId < -1 || recentDamageOtherBodyId < -1) {
            throw new IllegalArgumentException("Structural event source body IDs must be at least -1");
        }
        Objects.requireNonNull(failureSource, "failureSource");
        if (failed != (integrity == 0) || (catastrophicFailure && !failed) || failureOtherBodyId < -1 || !Double.isFinite(failureSimulationSeconds) || failureSimulationSeconds < -1) {
            throw new IllegalArgumentException("Structural snapshot failure details are inconsistent");
        }
    }

    /** Copies live integrity state into an immutable publication component. */
    public static StructuralSnapshot capture(StructuralIntegrity integrity) {
        Objects.requireNonNull(integrity, "integrity");
        return new StructuralSnapshot(integrity.integrity(), integrity.maxIntegrity(), integrity.material().yieldStrengthPascals(), integrity.effectiveYieldStrengthPascals(), integrity.material().ultimateStrengthPascals(), integrity.effectiveUltimateStrengthPascals(), integrity.accumulatedStressPascals(), integrity.stressCapacityPascals(), integrity.previousContinuousStressPascals(), integrity.estimatedImpactForceNewtons(), integrity.estimatedImpactStressPascals(), integrity.lastImpactSimulationSeconds(), integrity.lastImpactSource(), integrity.lastImpactOtherBodyId(), integrity.recentDamage(), integrity.recentDamageSource(), integrity.recentDamageSimulationSeconds(), integrity.recentDamageOtherBodyId(), integrity.failed(), integrity.catastrophicFailure(), integrity.failureSource(), integrity.failureOtherBodyId(), integrity.failureSimulationSeconds());
    }

    /** Returns normalized remaining integrity as a fraction from zero to one. */
    public double integrityRatio() {
        return integrity / maximumIntegrity;
    }

    /** Returns normalized remaining integrity as a percentage. */
    public double integrityPercent() {
        return integrityRatio() * 100;
    }

    private static void requireFiniteNonnegative(double value, String name) {
        if (!Double.isFinite(value) || value < 0) {
            throw new IllegalArgumentException(name + " must be finite and nonnegative");
        }
    }

    private static void requireFinitePositive(double value, String name) {
        if (!Double.isFinite(value) || value <= 0) {
            throw new IllegalArgumentException(name + " must be finite and positive");
        }
    }

    private static void requireAtLeastMinusOne(double value, String name) {
        if (!Double.isFinite(value) || value < -1) {
            throw new IllegalArgumentException(name + " must be finite and at least -1");
        }
    }
}
