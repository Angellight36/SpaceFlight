package com.angellight.spacegame.snapshot;

import java.util.List;
import java.util.Objects;

import com.angellight.spacegame.geometry.Geometry;
import com.angellight.spacegame.geometry.Point;

/** Immutable local visual geometry and effects attached to the authoritative physics transform. */
public record VisualSnapshot(Geometry geometry, Point centerOfMass, int argb, double minimumPixels, boolean foreground, List<Emitter> emitters) implements SnapshotComponent {
    public VisualSnapshot {
        Objects.requireNonNull(geometry, "geometry");
        Objects.requireNonNull(centerOfMass, "centerOfMass");
        if (!Double.isFinite(minimumPixels) || minimumPixels < 0) {
            throw new IllegalArgumentException("Minimum visual size must be finite and nonnegative");
        }
        emitters = List.copyOf(emitters);
    }

    /** Mount and thrust direction in COM-relative local axes, with authoritative activation. */
    public record Emitter(Point mount, Point direction, double throttle) {
        public Emitter {
            Objects.requireNonNull(mount, "mount");
            Objects.requireNonNull(direction, "direction");
            double length = Math.hypot(direction.x(), direction.y());
            if (Math.abs(1 - length) > 1e-9) {
                throw new IllegalArgumentException("Emitter direction must be a unit vector");
            }
            if (!Double.isFinite(throttle) || throttle < 0 || throttle > 1) {
                throw new IllegalArgumentException("Emitter throttle must be between zero and one");
            }
        }
    }
}
