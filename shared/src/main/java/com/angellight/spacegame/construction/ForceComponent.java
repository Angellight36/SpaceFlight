package com.angellight.spacegame.construction;

import com.angellight.spacegame.IDGenerator;
import com.angellight.spacegame.geometry.Geometry;
import com.angellight.spacegame.math.Vec2;

/** A physical component that applies a signed force in its own local axes. */
public final class ForceComponent extends PhysicalComponent {
    private Vec2 applicationPoint;
    private Vec2 direction;
    private final Vec2 force = new Vec2(0, 0);
    private double maximumForce;
    private double throttle;

    ForceComponent(IDGenerator identification, Geometry geometry, double mass, Vec2 centerOfMass, double momentOfInertia, Vec2 applicationPoint, Vec2 direction, double maximumForce) {
        super(identification, geometry, mass, centerOfMass, momentOfInertia);
        setApplicationPoint(applicationPoint);
        setDirection(direction);
        setMaximumForce(maximumForce);
    }

    public Vec2 getApplicationPoint() { return new Vec2(applicationPoint); }

    public void setApplicationPoint(Vec2 point) {
        requireFinite(point);
        applicationPoint = new Vec2(point);
    }

    public Vec2 getDirection() { return new Vec2(direction); }

    /** Normalizes a finite, nonzero direction in body-local axes. */
    public void setDirection(Vec2 value) {
        requireFinite(value);
        double scale = Math.max(Math.abs(value.x), Math.abs(value.y));
        if (scale == 0) throw new IllegalArgumentException("Force direction cannot be zero");
        double x = value.x / scale;
        double y = value.y / scale;
        double length = Math.hypot(x, y);
        direction = new Vec2(x / length, y / length);
    }

    public double getMaximumForce() { return maximumForce; }

    public void setMaximumForce(double force) {
        if (!Double.isFinite(force) || force < 0) throw new IllegalArgumentException("Maximum force must be finite and nonnegative");
        maximumForce = force;
    }

    public double getThrottle() { return throttle; }

    /** Sets signed throttle in the inclusive range [-1, 1]. */
    public void setThrottle(double throttle) {
        if (!Double.isFinite(throttle) || throttle < -1 || throttle > 1) throw new IllegalArgumentException("Throttle must be between -1 and 1");
        this.throttle = throttle;
    }

    /** Adds the configured local force and torque to the physical body's accumulators. */
    public void generateForce() {
        if (throttle == 0) return;
        double magnitude = maximumForce * throttle;
        // applyForce accepts both the direction and application point in body-local coordinates.
        force.x = direction.x * magnitude;
        force.y = direction.y * magnitude;
        applyForce(force, applicationPoint);
    }

    private static void requireFinite(Vec2 value) {
        if (value == null || !Double.isFinite(value.x) || !Double.isFinite(value.y)) throw new IllegalArgumentException("Local vector must be finite");
    }
}
