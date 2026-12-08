package com.angellight.spacegame.geometry;

import java.util.Objects;

/** Uniform-density planar mass properties; inertia is about the centroid in kg·m². */
public record MassProperties(double area, Point centerOfMass, double momentOfInertia) {
    public MassProperties {
        Objects.requireNonNull(centerOfMass, "centerOfMass");
        if (!(area > 0) || !Double.isFinite(area) || !(momentOfInertia > 0) || !Double.isFinite(momentOfInertia)) {
            throw new IllegalArgumentException("Area and inertia must be positive and finite");
        }
    }

    /** Rejects mass values that cannot describe a positive finite physical body. */
    static void validateMass(double mass) {
        if (!(mass > 0) || !Double.isFinite(mass)) {
            throw new IllegalArgumentException("Mass must be positive and finite");
        }
    }
}
