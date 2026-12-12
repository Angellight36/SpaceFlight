package com.angellight.spacegame;

import com.angellight.spacegame.math.Vec2;

/** Mechanical mass properties shared by physical bodies and construction components. */
public interface MassProperties {
    /** {@return inertial mass in kilograms} */
    double getMass();

    /** {@return center of mass in body-local coordinates and meters} */
    Vec2 getCenterOfMass();

    /** {@return moment of inertia about the center of mass in kg·m²} */
    double getMomentOfInertia();
}
