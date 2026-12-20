package com.angellight.spacegame.snapshot;

import com.angellight.spacegame.math.Vec3;

/** Immutable vector in the units and frame selected by the publisher. */
public record SnapshotVector(double x, double y, double z) {
    public static final SnapshotVector ZERO = new SnapshotVector(0, 0, 0);

    public static SnapshotVector copyOf(Vec3 vector) { return new SnapshotVector(vector.x, vector.y, vector.z); }
    public Vec3 vector() { return new Vec3(x, y, z); }
    public double length() { return Math.hypot(Math.hypot(x, y), z); }
    public boolean isFinite() { return Double.isFinite(x) && Double.isFinite(y) && Double.isFinite(z); }
    public SnapshotVector subtract(SnapshotVector other) { return new SnapshotVector(x - other.x, y - other.y, z - other.z); }
    public SnapshotVector cross(SnapshotVector other) { return new SnapshotVector(y * other.z - z * other.y, z * other.x - x * other.z, x * other.y - y * other.x); }
    public SnapshotVector scale(double factor) { return new SnapshotVector(x * factor, y * factor, z * factor); }
    public double dot(SnapshotVector other) { return x * other.x + y * other.y + z * other.z; }
}
