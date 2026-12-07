package com.angellight.spacegame.physics;

import java.util.Objects;
import com.angellight.spacegame.math.Vec2;

/**
 * A frozen inertial trajectory under the force and torque prepared at capture time.
 * Values are in SI units and universe axes. Capture again after a force or velocity change.
 */
public final class MotionTrajectory {
    private final double x, y, vx, vy, ax, ay, heading, angularVelocity, angularAcceleration;

    private MotionTrajectory(double x, double y, double vx, double vy, double ax, double ay, double heading, double angularVelocity, double angularAcceleration) {
        this.x = x;
        this.y = y;
        this.vx = vx;
        this.vy = vy;
        this.ax = ax;
        this.ay = ay;
        this.heading = heading;
        this.angularVelocity = angularVelocity;
        this.angularAcceleration = angularAcceleration;
    }

    /**
     * Captures world position and velocity plus acceleration from the current accumulated loads.
     * This does not consume forces or retain mutable vectors from the body.
     */
    public static MotionTrajectory capture(PhysicalBody body) {
        Objects.requireNonNull(body, "body");
        Vec2 position = body.getPosition();
        Vec2 velocity = body.getVelocity();
        Vec2 force = body.getAccumulatedForceRef();
        return new MotionTrajectory(position.x, position.y, velocity.x, velocity.y, force.x / body.getMass(), force.y / body.getMass(), body.getHeading().getTheta(), body.getAngularVelocity(), body.getAccumulatedTorque() / body.getMomentOfInertia());
    }

    /**
     * Samples the captured motion at a finite nonnegative elapsed time in seconds. The returned
     * heading is an unwrapped angle in radians; all positions and velocities are in universe axes.
     */
    public State at(double seconds) {
        if (!Double.isFinite(seconds) || seconds < 0) {
            throw new IllegalArgumentException("Elapsed time must be finite and nonnegative");
        }
        double halfTimeSquared = 0.5 * seconds * seconds;
        return new State(x + vx * seconds + ax * halfTimeSquared, y + vy * seconds + ay * halfTimeSquared, vx + ax * seconds, vy + ay * seconds, ax, ay, heading + angularVelocity * seconds + angularAcceleration * halfTimeSquared, angularVelocity + angularAcceleration * seconds, angularAcceleration);
    }

    /** Inertial position, velocity, acceleration, heading, angular velocity and angular acceleration. */
    public record State(double x, double y, double velocityX, double velocityY, double accelerationX, double accelerationY, double heading, double angularVelocity, double angularAcceleration) { }
}
