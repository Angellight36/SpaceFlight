package com.angellight.spacegame.geometry;

import com.angellight.spacegame.math.Angle2D;

/**
 * Immutable double-precision coordinate in a geometry's local frame.
 *
 * @param x finite x coordinate of the point in its local frame
 * @param y finite y coordinate of the point in its local frame
 */
public record Point(double x, double y) {
    public static final Point ORIGIN = new Point(0, 0);

    /**
     * Creates an immutable local coordinate pair.
     *
     * @param x finite x coordinate of the point in its local frame
     * @param y finite y coordinate of the point in its local frame
     * @throws IllegalArgumentException if either coordinate is nonfinite
     */
    public Point {
        if (!Double.isFinite(x) || !Double.isFinite(y)) {
            throw new IllegalArgumentException("Geometry coordinates must be finite");
        }
    }

    /**
     * Rotates this point around its local origin.
     *
     * @param heading rotation to apply relative to the enclosing local axes
     * @return new point rotated about the same local origin
     */
    public Point rotate(Angle2D heading) {
        return new Point(heading.getCos() * x - heading.getSin() * y, heading.getSin() * x + heading.getCos() * y);
    }

    /**
     * Returns the dot product with the supplied direction in the same local frame.
     *
     * @param nx x component of the projection direction in local axes
     * @param ny y component of the projection direction in local axes
     * @return the dot product with the supplied direction in the same local frame
     */
    public double project(double nx, double ny) {
        return x * nx + y * ny;
    }
}
