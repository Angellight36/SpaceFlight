package com.angellight.spacegame.geometry;

import com.angellight.spacegame.math.Angle2D;

/** Immutable double-precision coordinate in a geometry's local frame. */
public record Point(double x, double y) {
    public static final Point ORIGIN = new Point(0, 0);

    public Point {
        if (!Double.isFinite(x) || !Double.isFinite(y)) {
            throw new IllegalArgumentException("Geometry coordinates must be finite");
        }
    }

    /** Rotates this point around its local origin. */
    public Point rotate(Angle2D heading) {
        return new Point(heading.getCos() * x - heading.getSin() * y, heading.getSin() * x + heading.getCos() * y);
    }

    /** Returns the dot product with the supplied direction in the same local frame. */
    public double project(double nx, double ny) {
        return x * nx + y * ny;
    }
}
