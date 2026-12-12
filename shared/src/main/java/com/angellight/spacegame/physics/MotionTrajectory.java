package com.angellight.spacegame.physics;

// TODO [DAMAGE-REWORK] Review this code when reworking damage and collision results.

import java.util.Objects;
import java.util.List;

import com.angellight.spacegame.IdentityRegistry;
import com.angellight.spacegame.math.Angle2D;
import com.angellight.spacegame.math.Vec2;

/**
 * Frozen center-of-mass and angular motion under loads prepared at capture time.
 * Translational values use root-frame axes and SI units.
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
     * Captures center-of-mass position and velocity plus acceleration from the current loads.
     * This does not consume forces or retain mutable vectors from the body.
     *
     * @param body physical body whose current state is read
     * @return frozen world-space trajectory driven by the captured force and torque
     */
    public static MotionTrajectory capture(PhysicalBody body, IdentityRegistry identities) {
        Objects.requireNonNull(body, "body");
        Objects.requireNonNull(identities, "identities");
        ReferenceFrameTransform.State frame = ReferenceFrameTransform.capture(body, identities);
        Angle2D orientation = new Angle2D(frame.orientation());
        Vec2 localOffset = body.getCenterOfMass();
        Vec2 offset = new Vec2(orientation.rotateX(localOffset.x, localOffset.y), orientation.rotateY(localOffset.x, localOffset.y));
        double angularVelocity = frame.angularVelocity();
        double velocityX = frame.velocity().x - angularVelocity * offset.y;
        double velocityY = frame.velocity().y + angularVelocity * offset.x;
        Vec2 force = body.getAccumulatedForce();
        List<ImmutableReferenceFrame> path = ReferenceFrameTransform.pathToRoot(body, identities);
        ImmutableReferenceFrame root = path.get(path.size() - 1);
        ImmutableReferenceFrame parent = body.getParentID() == null ? body : identities.require(body.getParentID(), ImmutableReferenceFrame.class);
        Vec2 worldForce = parent == body ? force : ReferenceFrameTransform.transformDirection(parent, root, force, identities);
        return new MotionTrajectory(frame.origin().x + offset.x, frame.origin().y + offset.y, velocityX, velocityY, worldForce.x / body.getMass(), worldForce.y / body.getMass(), frame.orientation(), angularVelocity, body.getAccumulatedTorque() / body.getMomentOfInertia());
    }

    /**
     * Samples the captured motion at a finite nonnegative elapsed time in seconds. The returned
     * heading is an unwrapped angle in radians; all positions and velocities are in universe axes.
     *
     * @param seconds finite nonnegative time in seconds after capture
     * @return extrapolated inertial position, velocity, acceleration, and angular state at that time
     * @throws IllegalArgumentException if the elapsed time is negative or nonfinite
     */
    public State at(double seconds) {
        if (!Double.isFinite(seconds) || seconds < 0) {
            throw new IllegalArgumentException("Elapsed time must be finite and nonnegative");
        }
        double halfTimeSquared = 0.5 * seconds * seconds;
        return new State(x + vx * seconds + ax * halfTimeSquared, y + vy * seconds + ay * halfTimeSquared, vx + ax * seconds, vy + ay * seconds, ax, ay, heading + angularVelocity * seconds + angularAcceleration * halfTimeSquared, angularVelocity + angularAcceleration * seconds, angularAcceleration);
    }

    /**
     * Inertial position, velocity, acceleration, heading, angular velocity and angular acceleration.
     *
     * @param x inertial x position in meters
     * @param y inertial y position in meters
     * @param velocityX inertial x velocity in m/s
     * @param velocityY inertial y velocity in m/s
     * @param accelerationX inertial x acceleration in m/s²
     * @param accelerationY inertial y acceleration in m/s²
     * @param heading orientation relative to universe axes, in radians
     * @param angularVelocity inertial angular velocity in rad/s
     * @param angularAcceleration inertial angular acceleration in rad/s²
     */
    public record State(double x, double y, double velocityX, double velocityY, double accelerationX, double accelerationY, double heading, double angularVelocity, double angularAcceleration) { }
}
