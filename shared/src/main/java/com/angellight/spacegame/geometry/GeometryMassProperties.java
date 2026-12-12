package com.angellight.spacegame.geometry;

import java.util.Objects;

/**
 * Uniform-density planar mass properties; inertia is about the centroid in kg·m².
 *
 * @param area positive finite occupied area in square meters
 * @param centerOfMass uniform-density centroid in local meters
 * @param momentOfInertia positive finite inertia about the centroid, in kg·m²
 */
public record GeometryMassProperties(double area, Point centerOfMass, double momentOfInertia) {
    /**
     * Creates mass properties for a shape with a defined centroid and positive area.
     *
     * @param area positive finite occupied area in square meters
     * @param centerOfMass uniform-density centroid in local meters
     * @param momentOfInertia positive finite inertia about the centroid, in kg·m²
     * @throws IllegalArgumentException if area or moment of inertia is nonpositive or nonfinite
     */
    public GeometryMassProperties {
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
