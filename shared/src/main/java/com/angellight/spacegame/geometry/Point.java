package com.angellight.spacegame.geometry;

import com.angellight.spacegame.math.Vec3;

/** Immutable local coordinate in meters. */
public record Point(double x, double y, double z) {
    public static final Point ORIGIN = new Point(0, 0, 0);

    public Point {
        if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)) throw new IllegalArgumentException("Point coordinates must be finite");
    }

    public Vec3 vector() { return new Vec3(x, y, z); }
}
