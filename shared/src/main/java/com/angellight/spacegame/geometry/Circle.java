package com.angellight.spacegame.geometry;

/**
 * An exact disk centered on its local origin.
 *
 * @param radius positive finite radius in local meters
 */
public record Circle(double radius) implements Geometry {
    /**
     * Creates a circle centered at the local origin.
     *
     * @param radius positive finite radius in local meters
     * @throws IllegalArgumentException if the radius is nonpositive or nonfinite
     */
    public Circle {
        if (!(radius > 0) || !Double.isFinite(radius)) {
            throw new IllegalArgumentException("Circle radius must be positive and finite");
        }
    }

    @Override public double boundingRadius() { return radius; }

    @Override public double support(double nx, double ny) { return radius * Math.hypot(nx, ny); }

    @Override public boolean contains(double x, double y) { return Math.hypot(x, y) <= radius; }

    @Override public GeometryMassProperties massProperties(double mass) {
        GeometryMassProperties.validateMass(mass);
        return new GeometryMassProperties(Math.PI * radius * radius, Point.ORIGIN, mass * radius * radius * 0.5);
    }
}
