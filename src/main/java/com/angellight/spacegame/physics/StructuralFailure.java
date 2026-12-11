package com.angellight.spacegame.physics;

// TODO [DAMAGE-REWORK] Review this code when reworking damage and collision results.

import java.util.Objects;

/**
 * The single authoritative transition emitted when one structural component fails.
 *
 * @param bodyId persistent ID of the physical body that first failed
 * @param otherBodyId persistent physical-body ID of the collision partner, or {@code -1} if unavailable
 * @param source diagnostic description of the load that caused failure
 * @param simulationSeconds simulated time of the failure event, in seconds
 * @param integrityBeforeFailure raw integrity points remaining immediately before the fatal event
 * @param catastrophic whether the load reached effective ultimate strength
 */
public record StructuralFailure(long bodyId, long otherBodyId, String source, double simulationSeconds, double integrityBeforeFailure, boolean catastrophic) {
    /**
     * Records the first transition to structural failure for a physical body.
     *
     * @param bodyId persistent ID of the physical body that first failed
     * @param otherBodyId persistent physical-body ID of the collision partner, or {@code -1} if unavailable
     * @param source diagnostic description of the load that caused failure
     * @param simulationSeconds simulated time of the failure event, in seconds
     * @param integrityBeforeFailure raw integrity points remaining immediately before the fatal event
     * @param catastrophic whether the load reached effective ultimate strength
     * @throws NullPointerException if the load description is absent
     * @throws IllegalArgumentException if an ID, event time or integrity value is invalid
     */
    public StructuralFailure {
        if (bodyId < 0 || otherBodyId < -1 || !Double.isFinite(simulationSeconds) || simulationSeconds < 0 || !Double.isFinite(integrityBeforeFailure) || integrityBeforeFailure <= 0) {
            throw new IllegalArgumentException("Structural failure identity and values are invalid");
        }
        Objects.requireNonNull(source, "source");
    }
}
