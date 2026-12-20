package com.angellight.spacegame.geometry;

import com.angellight.spacegame.math.InertiaTensor;
import com.angellight.spacegame.math.Vec3;

/** Solid sphere centered at the local origin. */
public record Sphere(double radius) implements Geometry {
    public Sphere {
        if (!(radius > 0) || !Double.isFinite(radius)) throw new IllegalArgumentException("Radius must be positive and finite");
    }

    @Override public double boundingRadius() { return radius; }
    @Override public double support(Vec3 direction) { return radius * direction.length(); }
    @Override public boolean contains(Vec3 point) { return point.length() <= radius; }

    @Override public GeometryMassProperties massProperties(double mass) {
        Geometry.requireMass(mass);
        double moment = 0.4 * mass * radius * radius;
        return new GeometryMassProperties(4 * Math.PI * radius * radius * radius / 3, Point.ORIGIN, InertiaTensor.diagonal(moment, moment, moment));
    }
}
