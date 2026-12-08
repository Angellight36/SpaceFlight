package com.angellight.spacegame.physics;

import java.util.Objects;

/** One resolved rigid impact and its normal and tangential impulse magnitudes. */
public record MechanicalImpact(PhysicalBody a, PhysicalBody b, double normalImpulseNewtonSeconds, double tangentialImpulseNewtonSeconds, double normalSpeedBeforeMetersPerSecond, double tangentialSpeedBeforeMetersPerSecond, double normalSpeedAfterMetersPerSecond, double normalEffectiveMassKilograms, double timeOffsetSeconds) {
    /** Creates a synthetic impact without solver kinematics; its effective mass is marked unavailable as -1. */
    public MechanicalImpact(PhysicalBody a, PhysicalBody b, double normalImpulseNewtonSeconds, double tangentialImpulseNewtonSeconds, double timeOffsetSeconds) {
        this(a, b, normalImpulseNewtonSeconds, tangentialImpulseNewtonSeconds, 0, 0, 0, -1, timeOffsetSeconds);
    }

    public MechanicalImpact {
        Objects.requireNonNull(a, "a");
        Objects.requireNonNull(b, "b");
        if (a == b || !Double.isFinite(normalImpulseNewtonSeconds) || normalImpulseNewtonSeconds < 0 || !Double.isFinite(tangentialImpulseNewtonSeconds) || tangentialImpulseNewtonSeconds < 0 || !Double.isFinite(normalSpeedBeforeMetersPerSecond) || !Double.isFinite(tangentialSpeedBeforeMetersPerSecond) || !Double.isFinite(normalSpeedAfterMetersPerSecond) || !Double.isFinite(normalEffectiveMassKilograms) || (normalEffectiveMassKilograms <= 0 && normalEffectiveMassKilograms != -1) || !Double.isFinite(timeOffsetSeconds) || timeOffsetSeconds < 0) {
            throw new IllegalArgumentException("Impact bodies, impulses, contact speeds, effective mass, and time offset are invalid");
        }
    }
}
