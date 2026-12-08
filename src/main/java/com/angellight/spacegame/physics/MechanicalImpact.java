package com.angellight.spacegame.physics;

import java.util.Objects;

/** One resolved rigid impact and its normal and tangential impulse magnitudes. */
public record MechanicalImpact(PhysicalBody a, PhysicalBody b, double normalImpulseNewtonSeconds, double tangentialImpulseNewtonSeconds, double timeOffsetSeconds) {
    public MechanicalImpact {
        Objects.requireNonNull(a, "a");
        Objects.requireNonNull(b, "b");
        if (a == b || !Double.isFinite(normalImpulseNewtonSeconds) || normalImpulseNewtonSeconds < 0 || !Double.isFinite(tangentialImpulseNewtonSeconds) || tangentialImpulseNewtonSeconds < 0 || !Double.isFinite(timeOffsetSeconds) || timeOffsetSeconds < 0) {
            throw new IllegalArgumentException("Impact bodies, impulses, and time offset are invalid");
        }
    }
}
