package com.angellight.spacegame.physics;

// TODO [DAMAGE-REWORK] Review this code when reworking damage and collision results.

import java.util.Objects;

/**
 * One resolved rigid impact and its normal and tangential impulse magnitudes.
 *
 * @param a first physical body in the contact pair
 * @param b second physical body in the contact pair, distinct from the first
 * @param normalImpulseNewtonSeconds nonnegative magnitude of the impulse along the contact normal, in N·s
 * @param tangentialImpulseNewtonSeconds nonnegative magnitude of the friction impulse along the contact tangent,
 *     in N·s
 * @param normalSpeedBeforeMetersPerSecond signed pre-impact relative speed along the contact normal in m/s,
 *     negative when closing
 * @param tangentialSpeedBeforeMetersPerSecond signed pre-impact relative speed along the contact tangent, in m/s
 * @param normalSpeedAfterMetersPerSecond signed post-impact relative speed along the contact normal in m/s,
 *     positive when separating
 * @param normalEffectiveMassKilograms effective normal contact mass in kg, or {@code -1} when solver kinematics
 *     are unavailable
 * @param timeOffsetSeconds elapsed simulated seconds from the beginning of the advanced interval
 */
public record MechanicalImpact(PhysicalBody a, PhysicalBody b, double normalImpulseNewtonSeconds, double tangentialImpulseNewtonSeconds, double normalSpeedBeforeMetersPerSecond, double tangentialSpeedBeforeMetersPerSecond, double normalSpeedAfterMetersPerSecond, double normalEffectiveMassKilograms, double timeOffsetSeconds) {
    /**
     * Creates a synthetic impact without solver kinematics, using zero contact speeds and an unavailable effective mass.
     *
     * @param a first physical body in the contact pair
     * @param b second physical body in the contact pair, distinct from the first
     * @param normalImpulseNewtonSeconds nonnegative magnitude of the impulse along the contact normal, in N·s
     * @param tangentialImpulseNewtonSeconds nonnegative magnitude of the friction impulse along the contact
     *     tangent, in N·s
     * @param timeOffsetSeconds elapsed simulated seconds from the beginning of the advanced interval
     * @throws NullPointerException if either physical body is absent
     * @throws IllegalArgumentException if the bodies are the same, the impulse or time is invalid, or the
     *     kinematics contain invalid values
     */
    public MechanicalImpact(PhysicalBody a, PhysicalBody b, double normalImpulseNewtonSeconds, double tangentialImpulseNewtonSeconds, double timeOffsetSeconds) {
        this(a, b, normalImpulseNewtonSeconds, tangentialImpulseNewtonSeconds, 0, 0, 0, -1, timeOffsetSeconds);
    }

    /**
     * Records a pairwise impulse and its contact kinematics at a solver event.
     *
     * @param a first physical body in the contact pair
     * @param b second physical body in the contact pair, distinct from the first
     * @param normalImpulseNewtonSeconds nonnegative magnitude of the impulse along the contact normal, in N·s
     * @param tangentialImpulseNewtonSeconds nonnegative magnitude of the friction impulse along the contact
     *     tangent, in N·s
     * @param normalSpeedBeforeMetersPerSecond signed pre-impact relative speed along the contact normal in m/s,
     *     negative when closing
     * @param tangentialSpeedBeforeMetersPerSecond signed pre-impact relative speed along the contact tangent, in
     *     m/s
     * @param normalSpeedAfterMetersPerSecond signed post-impact relative speed along the contact normal in m/s,
     *     positive when separating
     * @param normalEffectiveMassKilograms effective normal contact mass in kg, or {@code -1} when solver
     *     kinematics are unavailable
     * @param timeOffsetSeconds elapsed simulated seconds from the beginning of the advanced interval
     * @throws NullPointerException if either physical body is absent
     * @throws IllegalArgumentException if the bodies are the same, the impulse or time is invalid, or the
     *     kinematics contain invalid values
     */
    public MechanicalImpact {
        Objects.requireNonNull(a, "a");
        Objects.requireNonNull(b, "b");
        if (a == b || !Double.isFinite(normalImpulseNewtonSeconds) || normalImpulseNewtonSeconds < 0 || !Double.isFinite(tangentialImpulseNewtonSeconds) || tangentialImpulseNewtonSeconds < 0 || !Double.isFinite(normalSpeedBeforeMetersPerSecond) || !Double.isFinite(tangentialSpeedBeforeMetersPerSecond) || !Double.isFinite(normalSpeedAfterMetersPerSecond) || !Double.isFinite(normalEffectiveMassKilograms) || (normalEffectiveMassKilograms <= 0 && normalEffectiveMassKilograms != -1) || !Double.isFinite(timeOffsetSeconds) || timeOffsetSeconds < 0) {
            throw new IllegalArgumentException("Impact bodies, impulses, contact speeds, effective mass, and time offset are invalid");
        }
    }
}
