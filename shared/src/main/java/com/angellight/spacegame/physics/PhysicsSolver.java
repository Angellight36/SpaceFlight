package com.angellight.spacegame.physics;

import java.util.ArrayList;
import java.util.Objects;
import com.angellight.spacegame.IdentityRegistry;
import com.angellight.spacegame.math.Quaternion;
import com.angellight.spacegame.math.Vec3;
import com.angellight.spacegame.math.VectorMath;

/** Integrates celestial rigid bodies in their immediate parent frames. Construction uses Jolt. */
public final class PhysicsSolver {
    private final Iterable<? extends PhysicalBody> bodies;
    private final IdentityRegistry identities;
    private final ArrayList<Step> steps = new ArrayList<>();
    private double preparedSeconds;

    public PhysicsSolver(Iterable<? extends PhysicalBody> bodies, IdentityRegistry identities) {
        this.bodies = Objects.requireNonNull(bodies);
        this.identities = Objects.requireNonNull(identities);
    }

    public void update(double seconds) {
        integrateForces(seconds);
        integrateMotion(seconds);
    }

    /** Prepares accelerations and velocities before any parent pose is advanced. */
    public void integrateForces(double seconds) {
        if (!(seconds > 0) || !Double.isFinite(seconds)) throw new IllegalArgumentException("Step must be positive and finite");
        if (preparedSeconds != 0) throw new IllegalStateException("Previous step is still prepared");
        for (PhysicalBody body : bodies) {
            ImmutableReferenceFrame parent = ReferenceFrameTransform.parentOf(body, identities);
            FrameDynamics.Motion carrier = FrameDynamics.motion(parent, identities);
            Quaternion inverse = new Quaternion();
            carrier.orientation().inverse(inverse);
            Vec3 parentAcceleration = inverse.rotate(carrier.acceleration());
            Vec3 parentOmega = inverse.rotate(carrier.omega());
            Vec3 parentAlpha = inverse.rotate(carrier.alpha());
            Vec3 center = body.getCenterOfMassPosition();
            Vec3 velocity = body.getCenterOfMassVelocity();
            Vec3 acceleration = VectorMath.scale(body.getAccumulatedForce(), 1 / body.getMass());
            acceleration = VectorMath.subtract(acceleration, parentAcceleration);
            acceleration = VectorMath.subtract(acceleration, VectorMath.scale(VectorMath.cross(parentOmega, velocity), 2));
            acceleration = VectorMath.subtract(acceleration, VectorMath.add(VectorMath.cross(parentAlpha, center), VectorMath.cross(parentOmega, VectorMath.cross(parentOmega, center))));
            Quaternion orientation = body.getOrientation();
            Vec3 omega = body.getAngularVelocity();
            Vec3 absoluteOmega = VectorMath.add(parentOmega, omega);
            Vec3 bodyOmega = orientation.inverseRotate(absoluteOmega);
            Vec3 momentum = new Vec3(0, 0, 0);
            body.getInertiaTensor().multiply(bodyOmega, momentum);
            Vec3 torque = orientation.inverseRotate(body.getAccumulatedTorque());
            Vec3 bodyAlpha = new Vec3(0, 0, 0);
            body.getInertiaTensor().solve(VectorMath.subtract(torque, VectorMath.cross(bodyOmega, momentum)), bodyAlpha);
            Vec3 alpha = VectorMath.subtract(VectorMath.subtract(orientation.rotate(bodyAlpha), parentAlpha), VectorMath.cross(parentOmega, omega));
            steps.add(new Step(body, center, velocity, acceleration, orientation, omega, alpha));
        }
        for (Step step : steps) {
            Vec3 nextOmega = VectorMath.add(step.omega, VectorMath.scale(step.alpha, seconds));
            Vec3 nextVelocity = VectorMath.add(step.velocity, VectorMath.scale(step.acceleration, seconds));
            Vec3 offset = step.orientation.rotate(step.body.getCenterOfMass());
            step.body.setAngularVelocity(nextOmega);
            step.body.setAngularAcceleration(step.alpha);
            step.body.setVelocity(VectorMath.subtract(nextVelocity, VectorMath.cross(nextOmega, offset)));
            step.body.setAcceleration(VectorMath.subtract(step.acceleration, VectorMath.add(VectorMath.cross(step.alpha, offset), VectorMath.cross(nextOmega, VectorMath.cross(nextOmega, offset)))));
        }
        preparedSeconds = seconds;
    }

    /** Advances the prepared poses, including any velocity changes made after force integration. */
    public void integrateMotion(double seconds) {
        if (seconds != preparedSeconds || seconds == 0) throw new IllegalStateException("Motion must match a prepared force step");
        for (Step step : steps) {
            PhysicalBody body = step.body;
            Vec3 predictedVelocity = VectorMath.add(step.velocity, VectorMath.scale(step.acceleration, seconds));
            Vec3 correction = VectorMath.subtract(body.getCenterOfMassVelocity(), predictedVelocity);
            Vec3 center = VectorMath.add(step.center, VectorMath.scale(step.velocity, seconds));
            center = VectorMath.add(center, VectorMath.scale(step.acceleration, 0.5 * seconds * seconds));
            center = VectorMath.add(center, VectorMath.scale(correction, seconds));
            Vec3 rotationVector = VectorMath.add(VectorMath.scale(step.omega, seconds), VectorMath.scale(step.alpha, 0.5 * seconds * seconds));
            Vec3 expectedOmega = VectorMath.add(step.omega, VectorMath.scale(step.alpha, seconds));
            rotationVector = VectorMath.add(rotationVector, VectorMath.scale(VectorMath.subtract(body.getAngularVelocity(), expectedOmega), seconds));
            Quaternion delta = new Quaternion();
            Quaternion.fromRotationVector(rotationVector, delta);
            Quaternion orientation = new Quaternion();
            Quaternion.multiply(delta, step.orientation, orientation);
            Vec3 offset = orientation.rotate(body.getCenterOfMass());
            Vec3 centerVelocity = body.getCenterOfMassVelocity();
            Vec3 omega = body.getAngularVelocity();
            body.setPosition(VectorMath.subtract(center, offset));
            body.setOrientation(orientation);
            body.setVelocity(VectorMath.subtract(centerVelocity, VectorMath.cross(omega, offset)));
            body.setAcceleration(VectorMath.subtract(step.acceleration, VectorMath.add(VectorMath.cross(step.alpha, offset), VectorMath.cross(omega, VectorMath.cross(omega, offset)))));
            body.clearForces();
        }
        steps.clear();
        preparedSeconds = 0;
    }

    private record Step(PhysicalBody body, Vec3 center, Vec3 velocity, Vec3 acceleration, Quaternion orientation, Vec3 omega, Vec3 alpha) { }
}
