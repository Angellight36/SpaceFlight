package com.angellight.spacegame.construction;

import com.angellight.spacegame.IDGenerator;
import com.angellight.spacegame.geometry.Geometry;
import com.angellight.spacegame.math.Vec3;
import com.angellight.spacegame.math.InertiaTensor;

/** A physical component that applies a signed force in its own local axes. */
public final class ForceComponent extends PhysicalComponent {
    private Vec3 applicationPoint;
    private Vec3 direction;
    private final Vec3 force = new Vec3(0, 0, 0);
    private double maximumForce;
    private double throttle;
    private ThrottleBinding binding;

    ForceComponent(IDGenerator identification, Geometry geometry, double mass, Vec3 centerOfMass, InertiaTensor momentOfInertia, Vec3 applicationPoint, Vec3 direction, double maximumForce) {
        this(identification, geometry, mass, centerOfMass, momentOfInertia, applicationPoint, direction, maximumForce, identification.nextID());
    }

    ForceComponent(IDGenerator identification, Geometry geometry, double mass, Vec3 centerOfMass, InertiaTensor momentOfInertia, Vec3 applicationPoint, Vec3 direction, double maximumForce, long restoredID) {
        super(identification, geometry, mass, centerOfMass, momentOfInertia, restoredID);
        setApplicationPoint(applicationPoint);
        setDirection(direction);
        setMaximumForce(maximumForce);
    }

    public Vec3 getApplicationPoint() { return new Vec3(applicationPoint); }

    public void setApplicationPoint(Vec3 point) {
        requireFinite(point);
        applicationPoint = new Vec3(point);
    }

    public Vec3 getDirection() { return new Vec3(direction); }

    /** Normalizes a finite, nonzero direction in body-local axes. */
    public void setDirection(Vec3 value) {
        requireFinite(value);
        double scale = Math.max(Math.abs(value.x), Math.max(Math.abs(value.y), Math.abs(value.z)));
        if (scale == 0) throw new IllegalArgumentException("Force direction cannot be zero");
        double x = value.x / scale;
        double y = value.y / scale;
        double z = value.z / scale;
        double length = Math.hypot(Math.hypot(x, y), z);
        direction = new Vec3(x / length, y / length, z / length);
    }

    public double getMaximumForce() { return maximumForce; }

    public void setMaximumForce(double force) {
        if (!Double.isFinite(force) || force < 0) throw new IllegalArgumentException("Maximum force must be finite and nonnegative");
        maximumForce = force;
    }

    public ThrottleBinding getBinding() { return binding; }

    /** Changes persistent input assignment and releases the old input. */
    public void setBinding(ThrottleBinding value) { binding = value; throttle = 0; }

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
        force.z = direction.z * magnitude;
        applyForce(force, applicationPoint);
    }

    private static void requireFinite(Vec3 value) {
        if (value == null || !Double.isFinite(value.x) || !Double.isFinite(value.y) || !Double.isFinite(value.z)) throw new IllegalArgumentException("Local vector must be finite");
    }
}
