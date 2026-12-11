package com.angellight.spacegame.physics;

// TODO [DAMAGE-REWORK] Review this code when reworking damage and collision results.

import java.util.Objects;

/**
 * Independent force and torque magnitudes applied through a structural component over one interval.
 *
 * @param body physical body whose structural component receives the load
 * @param forceMagnitudeNewtons nonnegative magnitude of the applied force in newtons
 * @param torqueMagnitudeNewtonMeters nonnegative magnitude of torque about the center of mass, in N·m
 * @param source diagnostic description of the force or torque source
 * @param startOffsetSeconds finite nonnegative start offset from the damage interval start, in seconds
 * @param endOffsetSeconds end offset from the interval start, or positive infinity for a load that remains active
 */
public record StructuralLoad(PhysicalBody body, double forceMagnitudeNewtons, double torqueMagnitudeNewtonMeters, String source, double startOffsetSeconds, double endOffsetSeconds) {
    /**
     * Creates a load that remains active for the full damage interval.
     *
     * @param body physical body whose structural component receives the load
     * @param forceMagnitudeNewtons nonnegative magnitude of the applied force in newtons
     * @param torqueMagnitudeNewtonMeters nonnegative magnitude of torque about the center of mass, in N·m
     * @param source diagnostic description of the force or torque source
     * @throws NullPointerException if the body or load description is absent
     * @throws IllegalArgumentException if a magnitude is negative or nonfinite, or the active span is invalid
     */
    public StructuralLoad(PhysicalBody body, double forceMagnitudeNewtons, double torqueMagnitudeNewtonMeters, String source) {
        this(body, forceMagnitudeNewtons, torqueMagnitudeNewtonMeters, source, 0, Double.POSITIVE_INFINITY);
    }

    /**
     * Records force and torque magnitudes with their active span relative to the damage interval.
     *
     * @param body physical body whose structural component receives the load
     * @param forceMagnitudeNewtons nonnegative magnitude of the applied force in newtons
     * @param torqueMagnitudeNewtonMeters nonnegative magnitude of torque about the center of mass, in N·m
     * @param source diagnostic description of the force or torque source
     * @param startOffsetSeconds finite nonnegative start offset from the damage interval start, in seconds
     * @param endOffsetSeconds end offset from the interval start, or positive infinity for a load that remains
     *     active
     * @throws NullPointerException if the body or load description is absent
     * @throws IllegalArgumentException if a magnitude is negative or nonfinite, or the active span is invalid
     */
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
