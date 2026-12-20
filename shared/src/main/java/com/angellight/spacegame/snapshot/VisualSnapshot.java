package com.angellight.spacegame.snapshot;

import java.util.List;
import java.util.Objects;

import com.angellight.spacegame.geometry.Geometry;
import com.angellight.spacegame.geometry.Point;

/**
 * Immutable local visual geometry and effects attached to the authoritative physics transform.
 *
 * @param geometry render geometry in body-local coordinates
 * @param centerOfMass center of mass in the visual geometry's local coordinates
 * @param argb packed alpha, red, green and blue color for the visual shape
 * @param minimumPixels nonnegative minimum screen-space size hint in pixels
 * @param foreground whether to draw the entity in the foreground pass
 * @param emitters copied list of active or idle propulsion emitters for visual effects
 */
public record VisualSnapshot(Geometry geometry, Point centerOfMass, int argb, double minimumPixels, boolean foreground, List<Emitter> emitters, List<Point> connections) implements SnapshotComponent {
    /**
     * Captures immutable shape and rendering parameters for one entity.
     *
     * @param geometry render geometry in body-local coordinates
     * @param centerOfMass center of mass in the visual geometry's local coordinates
     * @param argb packed alpha, red, green and blue color for the visual shape
     * @param minimumPixels nonnegative minimum screen-space size hint in pixels
     * @param foreground whether to draw the entity in the foreground pass
     * @param emitters copied list of active or idle propulsion emitters for visual effects
     * @throws IllegalArgumentException if minimum screen size is negative or nonfinite
     */
    public VisualSnapshot {
        Objects.requireNonNull(geometry, "geometry");
        Objects.requireNonNull(centerOfMass, "centerOfMass");
        if (!Double.isFinite(minimumPixels) || minimumPixels < 0) {
            throw new IllegalArgumentException("Minimum visual size must be finite and nonnegative");
        }
        emitters = List.copyOf(emitters);
        connections = List.copyOf(connections);
    }

    /**
     * Mount and thrust direction in COM-relative local axes, with authoritative activation.
     *
     * @param mount emitter position in the ship's local shape coordinates
     * @param direction unit thrust direction in local coordinates, opposite the drawn plume
     * @param throttle plume intensity fraction from zero to one
     */
    public record Emitter(Point mount, Point direction, double throttle) {
        /**
         * Captures one emitter without retaining live thruster state.
         *
         * @param mount emitter position in the ship's local shape coordinates
         * @param direction unit thrust direction in local coordinates, opposite the drawn plume
         * @param throttle plume intensity fraction from zero to one
         * @throws IllegalArgumentException if the direction is not a unit vector or the throttle is outside the
         *     finite range from zero to one
         */
        public Emitter {
            Objects.requireNonNull(mount, "mount");
            Objects.requireNonNull(direction, "direction");
            double length = Math.hypot(Math.hypot(direction.x(), direction.y()), direction.z());
            if (Math.abs(1 - length) > 1e-9) {
                throw new IllegalArgumentException("Emitter direction must be a unit vector");
            }
            if (!Double.isFinite(throttle) || throttle < 0 || throttle > 1) {
                throw new IllegalArgumentException("Emitter throttle must be between zero and one");
            }
        }
    }
}
