package com.angellight.spacegame.snapshot;

import com.angellight.spacegame.math.Vec2;

/**
 * Immutable double-precision vector value; never retains a live simulation vector.
 *
 * @param x x component in the coordinate system and units chosen by the caller
 * @param y y component in the same coordinate system and units as x
 */
public record SnapshotVector(double x, double y) {
    public static final SnapshotVector ZERO = new SnapshotVector(0, 0);

    /**
     * Copies a mutable vector's current components into an independent immutable value.
     *
     * @param vector mutable source vector whose current components are copied
     * @return immutable copy of the source vector
     */
    public static SnapshotVector copyOf(Vec2 vector) {
        return new SnapshotVector(vector.x, vector.y);
    }

    /** {@return the Euclidean magnitude of the vector} */
    public double length() {
        return Math.hypot(x, y);
    }

    /**
     * Returns whether both components are finite.
     *
     * @return {@code true} if both components are finite doubles
     */
    public boolean isFinite() {
        return Double.isFinite(x) && Double.isFinite(y);
    }
}
