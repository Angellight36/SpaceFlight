package com.angellight.spacegame.ship;

import java.util.Objects;
import com.angellight.spacegame.geometry.Point;
import com.angellight.spacegame.math.Vec2;
import com.angellight.spacegame.physics.PhysicalBody;

/** A fixed local mount with a unit thrust direction and a bounded throttle. */
public final class Thruster {
    private final Point mount;
    private final Point direction;
    private final double maximumThrust;
    private double throttle;

    /**
     * Creates a fixed local mount and normalizes its direction; maximum thrust is in newtons.
     *
     * @param mount position of the thruster relative to the hull's center of mass, in local meters
     * @param direction finite nonzero thrust direction in local ship axes, normalized during construction
     * @param maximumThrust nonnegative finite rated thrust in newtons
     * @throws IllegalArgumentException if direction has zero or nonfinite magnitude, or rated thrust is negative
     *     or nonfinite
     */
    public Thruster(Point mount, Point direction, double maximumThrust) {
        this.mount = Objects.requireNonNull(mount, "mount");
        Objects.requireNonNull(direction, "direction");
        double length = Math.hypot(direction.x(), direction.y());
        if (!Double.isFinite(length) || length == 0) {
            throw new IllegalArgumentException("Thrust direction must be finite and nonzero");
        }
        if (!Double.isFinite(maximumThrust) || maximumThrust < 0) {
            throw new IllegalArgumentException("Maximum thrust must be finite and nonnegative");
        }
        this.direction = new Point(direction.x() / length, direction.y() / length);
        this.maximumThrust = maximumThrust;
    }

    /** {@return the fixed local mounting offset from the center of mass, in meters} */
    public Point mount() { return mount; }
    /** {@return the normalized thrust direction in local ship axes} */
    public Point direction() { return direction; }
    /** {@return this thruster's force limit in newtons} */
    public double maximumThrust() { return maximumThrust; }
    /** {@return the current commanded fraction of maximum thrust, from zero to one} */
    public double throttle() { return throttle; }

    /**
     * Selects a fraction of the rated force without changing the mount or direction.
     *
     * @param throttle finite commanded fraction of rated force from zero to one
     * @throws IllegalArgumentException if throttle is outside the finite range from zero to one
     */
    public void setThrottle(double throttle) {
        if (!Double.isFinite(throttle) || throttle < 0 || throttle > 1) {
            throw new IllegalArgumentException("Throttle must be between zero and one");
        }
        this.throttle = throttle;
    }

    /** Adds the rotated force at the rotated mount, measured from the body's center of mass. */
    Vec2 apply(PhysicalBody body) {
        if (throttle == 0) {
            return new Vec2(0, 0);
        }
        double magnitude = throttle * maximumThrust;
        var heading = body.getHeading();
        Vec2 force = heading.rotate(new Vec2(direction.x() * magnitude, direction.y() * magnitude));
        body.addForce(force, heading.rotate(new Vec2(mount.x(), mount.y())));
        return force;
    }
}
