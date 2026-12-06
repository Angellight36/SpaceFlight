package com.angellight.spacegame.snapshot;

import java.util.Objects;

import com.angellight.spacegame.geometry.CompoundGeometry;
import com.angellight.spacegame.geometry.Geometry;
import com.angellight.spacegame.geometry.Point;

/** Local true geometry for collision overlays when the collider is not a centered circle. */
public record ColliderGeometrySnapshot(Geometry geometry, Point centerOfMass) implements SnapshotComponent {
    public ColliderGeometrySnapshot {
        Objects.requireNonNull(geometry, "geometry");
        Objects.requireNonNull(centerOfMass, "centerOfMass");
        if (geometry instanceof CompoundGeometry) {
            throw new IllegalArgumentException("Collision snapshots require a single convex proxy");
        }
    }
}
