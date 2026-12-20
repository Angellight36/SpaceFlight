package com.angellight.spacegame.geometry;

import com.angellight.spacegame.math.Vec3;

/** Immutable occupied volume in component-local coordinates. */
public interface Geometry {
    double boundingRadius();
    double support(Vec3 direction);
    boolean contains(Vec3 point);
    GeometryMassProperties massProperties(double mass);

    static void requireMass(double mass) {
        if (!(mass > 0) || !Double.isFinite(mass)) throw new IllegalArgumentException("Mass must be positive and finite");
    }
}
