package com.angellight.spacegame.math;

/**
 * Mutable double vector data; VectorMath supplies arithmetic and owners
 * determine SI units.
 */
public final class Vec2 {
    public double x;
    public double y;

    /**
     * Creates a vector with finite components; callers can subsequently edit its
     * fields.
     */
    public Vec2(double x, double y) {
        if (!Double.isFinite(x)) {
            throw new IllegalArgumentException("x must be finite.");
        }
        if (!Double.isFinite(y)) {
            throw new IllegalArgumentException("y must be finite.");
        }
        this.x = x;
        this.y = y;
    }

    /**
     * Creates a vector with finite components from an exsting vectors components; callers can subsequently edit its
     * fields.
     */
    public Vec2(Vec2 vec2) {
        this.x = vec2.x;
        this.y = vec2.y;
    }

    @Override
    public String toString() {
        return getClass().getName() + "@" + Integer.toHexString(hashCode()) + ":::" + "(" + x + ", " + y + ")";
    }
}
