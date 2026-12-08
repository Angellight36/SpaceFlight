package com.angellight.spacegame.physics;

import java.util.Objects;

/** The single authoritative transition emitted when one structural component fails. */
public record StructuralFailure(long bodyId, long otherBodyId, String source, double simulationSeconds, double integrityBeforeFailure, boolean catastrophic) {
    public StructuralFailure {
        if (bodyId < 0 || otherBodyId < -1 || !Double.isFinite(simulationSeconds) || simulationSeconds < 0 || !Double.isFinite(integrityBeforeFailure) || integrityBeforeFailure <= 0) {
            throw new IllegalArgumentException("Structural failure identity and values are invalid");
        }
        Objects.requireNonNull(source, "source");
    }
}
