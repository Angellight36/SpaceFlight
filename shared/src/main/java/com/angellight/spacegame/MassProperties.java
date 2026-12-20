package com.angellight.spacegame;

import com.angellight.spacegame.math.InertiaTensor;
import com.angellight.spacegame.math.Vec3;

/** Inertial properties in body-local axes. */
public interface MassProperties {
    double getMass();
    Vec3 getCenterOfMass();
    InertiaTensor getInertiaTensor();

    default void getCenterOfMass(Vec3 output) { output.set(getCenterOfMass()); }
}
