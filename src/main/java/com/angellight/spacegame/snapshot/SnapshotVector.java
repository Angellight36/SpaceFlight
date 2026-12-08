package com.angellight.spacegame.snapshot;

import com.angellight.spacegame.math.Vec2;

/** Immutable double-precision vector value; never retains a live simulation vector. */
public record SnapshotVector(double x, double y) {
    public static final SnapshotVector ZERO = new SnapshotVector(0, 0);

    /** Copies a mutable vector's current components into an independent immutable value. */
    public static SnapshotVector copyOf(Vec2 vector) {
        return new SnapshotVector(vector.x, vector.y);
    }

    /** Returns the Euclidean magnitude of the vector. */
    public double length() {
        return Math.hypot(x, y);
    }

    /** Returns whether both components are finite. */
    public boolean isFinite() {
        return Double.isFinite(x) && Double.isFinite(y);
    }
}
