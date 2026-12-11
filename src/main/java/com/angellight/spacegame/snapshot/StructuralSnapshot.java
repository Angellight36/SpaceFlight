package com.angellight.spacegame.snapshot;

// TODO [DAMAGE-REWORK] Review this code when reworking damage and collision results.

import java.util.Objects;

import com.angellight.spacegame.physics.StructuralIntegrity;

/**
 * Immutable authoritative inspection data for one configured structural component.
 *
 * @param integrity remaining raw integrity points
 * @param maximumIntegrity raw integrity points with the component undamaged
 * @param baseYieldStrengthPascals yield strength at full integrity, in pascals
 * @param effectiveYieldStrengthPascals current yield strength after weakening, in pascals
 * @param baseUltimateStrengthPascals catastrophic failure threshold at full integrity, in pascals
 * @param effectiveUltimateStrengthPascals current catastrophic failure threshold, in pascals
 * @param accumulatedStressPascals unexpired stress exposure retained after fatigue damage, in pascals
 * @param stressCapacityPascals rolling exposure limit before fatigue damage, in pascals
 * @param currentSustainedStressPascals last sampled continuous stress, in pascals
 * @param estimatedImpactForceNewtons estimated average resultant force of the most recent impact, in newtons
 * @param estimatedImpactStressPascals estimated average contact stress of the most recent impact, in pascals
 * @param lastImpactSimulationSeconds simulated time of the most recent impact in seconds, or {@code -1} before
 *     contact
 * @param lastImpactSource diagnostic source of the most recent impact, or {@code "none"} before contact
 * @param lastImpactOtherBodyId physical-body ID of the most recent collision partner, or {@code -1} if unavailable
 * @param recentDamage raw integrity points removed by the most recent damaging event
 * @param recentDamageSource diagnostic source of the most recent damage, or {@code "none"} before damage
 * @param recentDamageSimulationSeconds simulated time of the most recent damage in seconds, or {@code -1} before
 *     damage
 * @param recentDamageOtherBodyId physical-body ID involved in the most recent damage, or {@code -1} if unavailable
 * @param failed whether this component has reached zero integrity
 * @param catastrophicFailure whether the original failure came from reaching effective ultimate strength
 * @param failureSource diagnostic source recorded when the body first failed, or {@code "none"} while intact
 * @param failureOtherBodyId physical-body ID implicated in the first failure, or {@code -1} if unavailable
 * @param failureSimulationSeconds simulated time of the first structural failure in seconds, or {@code -1} while
 *     intact
 */
public record StructuralSnapshot(double integrity, double maximumIntegrity, double baseYieldStrengthPascals, double effectiveYieldStrengthPascals, double baseUltimateStrengthPascals, double effectiveUltimateStrengthPascals, double accumulatedStressPascals, double stressCapacityPascals, double currentSustainedStressPascals, double estimatedImpactForceNewtons, double estimatedImpactStressPascals, double lastImpactSimulationSeconds, String lastImpactSource, long lastImpactOtherBodyId, double recentDamage, String recentDamageSource, double recentDamageSimulationSeconds, long recentDamageOtherBodyId, boolean failed, boolean catastrophicFailure, String failureSource, long failureOtherBodyId, double failureSimulationSeconds) implements SnapshotComponent {
    /**
     * Validates a frozen structural state and its diagnostic timestamps and identifiers.
     *
     * @param integrity remaining raw integrity points
     * @param maximumIntegrity raw integrity points with the component undamaged
     * @param baseYieldStrengthPascals yield strength at full integrity, in pascals
     * @param effectiveYieldStrengthPascals current yield strength after weakening, in pascals
     * @param baseUltimateStrengthPascals catastrophic failure threshold at full integrity, in pascals
     * @param effectiveUltimateStrengthPascals current catastrophic failure threshold, in pascals
     * @param accumulatedStressPascals unexpired stress exposure retained after fatigue damage, in pascals
     * @param stressCapacityPascals rolling exposure limit before fatigue damage, in pascals
     * @param currentSustainedStressPascals last sampled continuous stress, in pascals
     * @param estimatedImpactForceNewtons estimated average resultant force of the most recent impact, in newtons
     * @param estimatedImpactStressPascals estimated average contact stress of the most recent impact, in pascals
     * @param lastImpactSimulationSeconds simulated time of the most recent impact in seconds, or {@code -1} before
     *     contact
     * @param lastImpactSource diagnostic source of the most recent impact, or {@code "none"} before contact
     * @param lastImpactOtherBodyId physical-body ID of the most recent collision partner, or {@code -1} if
     *     unavailable
     * @param recentDamage raw integrity points removed by the most recent damaging event
     * @param recentDamageSource diagnostic source of the most recent damage, or {@code "none"} before damage
     * @param recentDamageSimulationSeconds simulated time of the most recent damage in seconds, or {@code -1}
     *     before damage
     * @param recentDamageOtherBodyId physical-body ID involved in the most recent damage, or {@code -1} if
     *     unavailable
     * @param failed whether this component has reached zero integrity
     * @param catastrophicFailure whether the original failure came from reaching effective ultimate strength
     * @param failureSource diagnostic source recorded when the body first failed, or {@code "none"} while intact
     * @param failureOtherBodyId physical-body ID implicated in the first failure, or {@code -1} if unavailable
     * @param failureSimulationSeconds simulated time of the first structural failure in seconds, or {@code -1}
     *     while intact
     * @throws IllegalArgumentException if integrity, strengths or diagnostics are invalid or failure flags
     *     disagree with integrity
     */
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

    /**
     * Copies live integrity state into an immutable publication component.
     *
     * @param integrity live structural component sampled on the authoritative thread
     * @return immutable copy of structural health, stress and failure diagnostics
     */
    public static StructuralSnapshot capture(StructuralIntegrity integrity) {
        Objects.requireNonNull(integrity, "integrity");
        return new StructuralSnapshot(integrity.integrity(), integrity.maxIntegrity(), integrity.material().yieldStrengthPascals(), integrity.effectiveYieldStrengthPascals(), integrity.material().ultimateStrengthPascals(), integrity.effectiveUltimateStrengthPascals(), integrity.accumulatedStressPascals(), integrity.stressCapacityPascals(), integrity.previousContinuousStressPascals(), integrity.estimatedImpactForceNewtons(), integrity.estimatedImpactStressPascals(), integrity.lastImpactSimulationSeconds(), integrity.lastImpactSource(), integrity.lastImpactOtherBodyId(), integrity.recentDamage(), integrity.recentDamageSource(), integrity.recentDamageSimulationSeconds(), integrity.recentDamageOtherBodyId(), integrity.failed(), integrity.catastrophicFailure(), integrity.failureSource(), integrity.failureOtherBodyId(), integrity.failureSimulationSeconds());
    }

    /** {@return normalized remaining integrity as a fraction from zero to one} */
    public double integrityRatio() {
        return integrity / maximumIntegrity;
    }

    /** {@return normalized remaining integrity as a percentage} */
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
