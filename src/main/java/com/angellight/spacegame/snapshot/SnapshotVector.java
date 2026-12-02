package com.angellight.spacegame.snapshot;

import com.angellight.spacegame.math.Vec2;

/** Immutable double-precision vector value; never retains a live simulation vector. */
public record SnapshotVector(double x, double y) {
    public static final SnapshotVector ZERO = new SnapshotVector(0, 0);

    public static SnapshotVector copyOf(Vec2 vector) {
        return new SnapshotVector(vector.x, vector.y);
    }

    public double length() {
        return Math.hypot(x, y);
    }

    public boolean isFinite() {
        return Double.isFinite(x) && Double.isFinite(y);
    }
}
