package com.angellight.spacegame.geometry;

/** An exact disk centered on its local origin. */
public record Circle(double radius) implements Geometry {
    public Circle {
        if (!(radius > 0) || !Double.isFinite(radius)) {
            throw new IllegalArgumentException("Circle radius must be positive and finite");
        }
    }

    @Override public double boundingRadius() { return radius; }

    @Override public double support(double nx, double ny) { return radius * Math.hypot(nx, ny); }

    @Override public boolean contains(double x, double y) { return Math.hypot(x, y) <= radius; }

    @Override public MassProperties massProperties(double mass) {
        MassProperties.validateMass(mass);
        return new MassProperties(Math.PI * radius * radius, Point.ORIGIN, mass * radius * radius * 0.5);
    }
}
