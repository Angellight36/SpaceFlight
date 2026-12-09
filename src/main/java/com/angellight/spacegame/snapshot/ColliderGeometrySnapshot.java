package com.angellight.spacegame.snapshot;

import java.util.Objects;

import com.angellight.spacegame.geometry.CompoundGeometry;
import com.angellight.spacegame.geometry.Geometry;
import com.angellight.spacegame.geometry.Point;

/**
 * Local true geometry for collision overlays when the collider is not a centered circle.
 *
 * @param geometry convex collision shape in body-local coordinates
 * @param centerOfMass offset of the center of mass in the collider's local geometry
 */
public record ColliderGeometrySnapshot(Geometry geometry, Point centerOfMass) implements SnapshotComponent {
    /**
     * Captures local collider geometry and mass offset for shape-based observations.
     *
     * @param geometry convex collision shape in body-local coordinates
     * @param centerOfMass offset of the center of mass in the collider's local geometry
     * @throws IllegalArgumentException if the supplied geometry is compound
     */
    public ColliderGeometrySnapshot {
        Objects.requireNonNull(geometry, "geometry");
        Objects.requireNonNull(centerOfMass, "centerOfMass");
        if (geometry instanceof CompoundGeometry) {
            throw new IllegalArgumentException("Collision snapshots require a single convex proxy");
        }
    }
}
