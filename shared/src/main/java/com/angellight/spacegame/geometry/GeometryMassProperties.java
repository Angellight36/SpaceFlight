package com.angellight.spacegame.geometry;

import java.util.Objects;
import com.angellight.spacegame.math.InertiaTensor;

/** Uniform-density volume, centroid and inertia about that centroid. */
public record GeometryMassProperties(double volume, Point centerOfMass, InertiaTensor inertia) {
    public GeometryMassProperties {
        if (!(volume > 0) || !Double.isFinite(volume)) throw new IllegalArgumentException("Volume must be positive and finite");
        Objects.requireNonNull(centerOfMass, "centerOfMass");
        Objects.requireNonNull(inertia, "inertia");
    }
}
