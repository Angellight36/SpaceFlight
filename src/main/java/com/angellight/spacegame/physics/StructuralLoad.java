package com.angellight.spacegame.physics;

import java.util.Objects;

/** Independent force and torque magnitudes applied through a structural component. */
public record StructuralLoad(PhysicalBody body, double forceMagnitudeNewtons, double torqueMagnitudeNewtonMeters, String source) {
    public StructuralLoad {
        Objects.requireNonNull(body, "body");
        Objects.requireNonNull(source, "source");
        if (!Double.isFinite(forceMagnitudeNewtons) || forceMagnitudeNewtons < 0 || !Double.isFinite(torqueMagnitudeNewtonMeters) || torqueMagnitudeNewtonMeters < 0) {
            throw new IllegalArgumentException("Structural load magnitudes must be finite and nonnegative");
        }
    }
}
