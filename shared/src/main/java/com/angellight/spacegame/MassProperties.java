package com.angellight.spacegame;

import com.angellight.spacegame.math.Vec2;

/** Mechanical mass properties shared by physical bodies and construction components. */
public interface MassProperties {
    /** {@return inertial mass in kilograms} */
    double getMass();

    /** {@return center of mass in body-local coordinates and meters} */
    Vec2 getCenterOfMass();

    /** Writes the body-local center of mass into caller-owned storage. */
    default void getCenterOfMass(Vec2 output) {
        Vec2 center = getCenterOfMass();
        output.x = center.x;
        output.y = center.y;
    }

    /** {@return moment of inertia about the center of mass in kg·m²} */
    double getMomentOfInertia();
}
