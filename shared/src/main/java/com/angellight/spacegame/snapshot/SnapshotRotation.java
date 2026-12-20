package com.angellight.spacegame.snapshot;

import com.angellight.spacegame.math.Quaternion;

/** Immutable unit orientation from local axes into world axes. */
public record SnapshotRotation(double x, double y, double z, double w) {
    public SnapshotRotation {
        Quaternion rotation = new Quaternion(x, y, z, w);
        x = rotation.x(); y = rotation.y(); z = rotation.z(); w = rotation.w();
    }

    public static SnapshotRotation copyOf(Quaternion rotation) { return new SnapshotRotation(rotation.x(), rotation.y(), rotation.z(), rotation.w()); }
    public Quaternion quaternion() { return new Quaternion(x, y, z, w); }
    public SnapshotVector inverseRotate(SnapshotVector vector) { return SnapshotVector.copyOf(quaternion().inverseRotate(vector.vector())); }
}
