package com.angellight.spacegame.geometry;

import com.angellight.spacegame.math.InertiaTensor;
import com.angellight.spacegame.math.Vec3;

/** Axis-aligned solid box centered at the local origin. Place it using a compound part. */
public record Box(double halfX, double halfY, double halfZ) implements Geometry {
    public Box {
        if (!(halfX > 0) || !(halfY > 0) || !(halfZ > 0) || !Double.isFinite(halfX) || !Double.isFinite(halfY) || !Double.isFinite(halfZ)) {
            throw new IllegalArgumentException("Box half extents must be positive and finite");
        }
    }

    @Override public double boundingRadius() { return Math.hypot(Math.hypot(halfX, halfY), halfZ); }
    @Override public double support(Vec3 direction) { return halfX * Math.abs(direction.x) + halfY * Math.abs(direction.y) + halfZ * Math.abs(direction.z); }
    @Override public boolean contains(Vec3 point) { return Math.abs(point.x) <= halfX && Math.abs(point.y) <= halfY && Math.abs(point.z) <= halfZ; }

    @Override public GeometryMassProperties massProperties(double mass) {
        Geometry.requireMass(mass);
        double factor = mass / 3;
        InertiaTensor inertia = InertiaTensor.diagonal(factor * (halfY * halfY + halfZ * halfZ), factor * (halfX * halfX + halfZ * halfZ), factor * (halfX * halfX + halfY * halfY));
        return new GeometryMassProperties(8 * halfX * halfY * halfZ, Point.ORIGIN, inertia);
    }
}
