package com.angellight.spacegame.physics;

import java.util.Objects;

/** Independent force and torque magnitudes applied through a structural component over one interval. */
public record StructuralLoad(PhysicalBody body, double forceMagnitudeNewtons, double torqueMagnitudeNewtonMeters, String source, double startOffsetSeconds, double endOffsetSeconds) {
    /** Creates a load that remains active for the full damage interval. */
    public StructuralLoad(PhysicalBody body, double forceMagnitudeNewtons, double torqueMagnitudeNewtonMeters, String source) {
        this(body, forceMagnitudeNewtons, torqueMagnitudeNewtonMeters, source, 0, Double.POSITIVE_INFINITY);
    }

    public StructuralLoad {
        Objects.requireNonNull(body, "body");
        Objects.requireNonNull(source, "source");
        if (!Double.isFinite(forceMagnitudeNewtons) || forceMagnitudeNewtons < 0 || !Double.isFinite(torqueMagnitudeNewtonMeters) || torqueMagnitudeNewtonMeters < 0) {
            throw new IllegalArgumentException("Structural load magnitudes must be finite and nonnegative");
        }
        if (!Double.isFinite(startOffsetSeconds) || startOffsetSeconds < 0 || Double.isNaN(endOffsetSeconds) || endOffsetSeconds < startOffsetSeconds) {
            throw new IllegalArgumentException("Structural load interval must have a finite nonnegative start and a nonnegative end");
        }
    }
}
