package com.angellight.spacegame.physics;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import com.angellight.spacegame.ID;
import com.angellight.spacegame.Registry;
import com.angellight.spacegame.math.Angle2D;
import com.angellight.spacegame.math.Vec2;

/** Integrates each body's center-of-mass motion directly in its immediate parent's coordinates. */
public final class PhysicsSolver {
    private final Registry<PhysicalBody> bodies;
    private final Map<ID, MotionStart> motionStarts = new HashMap<>();
    private double preparedSeconds;
    private boolean forceStepPrepared;

    public PhysicsSolver(Registry<PhysicalBody> bodies) {
        this.bodies = Objects.requireNonNull(bodies, "bodies");
    }

    /** Integrates continuous forces and ordinary movement in one compatibility entry point. */
    public void update(double seconds) {
        integrateForces(seconds);
        integrateMotion(seconds);
    }

    /** Integrates force and torque into acceleration and velocity without changing pose. */
    public void integrateForces(double seconds) {
        if (!Double.isFinite(seconds) || seconds <= 0) {
            throw new IllegalArgumentException("Physics step must be positive and finite");
        }
        if (forceStepPrepared) {
            throw new IllegalStateException("Motion from the previous force step has not been integrated");
        }
        List<VelocityPrediction> predictions = new ArrayList<>();
        motionStarts.clear();
        for (PhysicalBody body : bodies) {
            VelocityPrediction prediction = predictVelocity(body, seconds);
            predictions.add(prediction);
            motionStarts.put(body.getID(), prediction.motionStart);
        }
        for (VelocityPrediction prediction : predictions) {
            applyVelocity(prediction);
        }
        preparedSeconds = seconds;
        forceStepPrepared = true;
    }

    /**
     * Advances pose from the current velocity, including impulses resolved since force integration.
     * The half-acceleration term preserves the existing constant-acceleration position scheme.
     */
    public void integrateMotion(double seconds) {
        if (!Double.isFinite(seconds) || seconds <= 0) {
            throw new IllegalArgumentException("Physics step must be positive and finite");
        }
        if (!forceStepPrepared || seconds != preparedSeconds) {
            throw new IllegalStateException("Motion integration must match a prepared force step");
        }
        List<MotionPrediction> predictions = new ArrayList<>();
        for (PhysicalBody body : bodies) {
            MotionStart start = motionStarts.get(body.getID());
            if (start == null) {
                throw new IllegalStateException("A physical body joined the registry after force integration");
            }
            predictions.add(predictMotion(body, start, seconds));
        }
        for (MotionPrediction prediction : predictions) {
            applyMotion(prediction);
        }
        for (PhysicalBody body : bodies) {
            body.clearForces();
        }
        motionStarts.clear();
        forceStepPrepared = false;
    }

    private static VelocityPrediction predictVelocity(PhysicalBody body, double seconds) {
        Vec2 force = body.getAccumulatedForce();
        Vec2 centerAcceleration = new Vec2(force.x / body.getMass(), force.y / body.getMass());
        double angularAcceleration = body.getAccumulatedTorque() / body.getMomentOfInertia();
        Vec2 centerPosition = body.getCenterOfMassPosition();
        Vec2 initialCenterVelocity = body.getCenterOfMassVelocity();
        Vec2 centerVelocity = new Vec2(initialCenterVelocity.x, initialCenterVelocity.y);
        Angle2D orientation = body.getOrientation();
        double initialAngularVelocity = body.getAngularVelocity();
        centerVelocity.x += centerAcceleration.x * seconds;
        centerVelocity.y += centerAcceleration.y * seconds;
        double angularVelocity = body.getAngularVelocity() + angularAcceleration * seconds;
        Vec2 centerOffset = rotate(orientation, body.getCenterOfMass());
        Vec2 originVelocity = new Vec2(centerVelocity.x + angularVelocity * centerOffset.y, centerVelocity.y - angularVelocity * centerOffset.x);
        Vec2 originAcceleration = originAcceleration(centerAcceleration, angularAcceleration, angularVelocity, centerOffset);
        MotionStart start = new MotionStart(centerPosition, orientation.getTheta(), initialCenterVelocity, centerAcceleration, initialAngularVelocity, angularAcceleration);
        return new VelocityPrediction(body, originVelocity, originAcceleration, angularVelocity, angularAcceleration, start);
    }

    private static MotionPrediction predictMotion(PhysicalBody body, MotionStart start, double seconds) {
        Vec2 centerPosition = start.centerPosition;
        centerPosition.x += start.centerVelocity.x * seconds + 0.5 * start.centerAcceleration.x * seconds * seconds;
        centerPosition.y += start.centerVelocity.y * seconds + 0.5 * start.centerAcceleration.y * seconds * seconds;
        Vec2 forceIntegratedVelocity = new Vec2(start.centerVelocity.x + start.centerAcceleration.x * seconds, start.centerVelocity.y + start.centerAcceleration.y * seconds);
        Vec2 centerVelocity = body.getCenterOfMassVelocity();
        centerPosition.x += (centerVelocity.x - forceIntegratedVelocity.x) * seconds;
        centerPosition.y += (centerVelocity.y - forceIntegratedVelocity.y) * seconds;
        double angularAcceleration = body.getAngularAcceleration();
        double angularVelocity = body.getAngularVelocity();
        double forceIntegratedAngularVelocity = start.angularVelocity + angularAcceleration * seconds;
        double angularImpulseDelta = angularVelocity - forceIntegratedAngularVelocity;
        double heading = start.heading + start.angularVelocity * seconds + 0.5 * angularAcceleration * seconds * seconds + angularImpulseDelta * seconds;
        Angle2D orientation = new Angle2D(heading);
        return new MotionPrediction(body, centerPosition, orientation, centerVelocity, start.centerAcceleration, angularVelocity, angularAcceleration);
    }

    private static void applyVelocity(VelocityPrediction prediction) {
        PhysicalBody body = prediction.body;
        body.setVelocity(prediction.velocity);
        body.setAcceleration(prediction.acceleration);
        body.setAngularVelocity(prediction.angularVelocity);
        body.setAngularAcceleration(prediction.angularAcceleration);
    }

    private static void applyMotion(MotionPrediction prediction) {
        PhysicalBody body = prediction.body;
        Vec2 centerOffset = rotate(prediction.orientation, body.getCenterOfMass());
        Vec2 originPosition = new Vec2(prediction.centerPosition.x - centerOffset.x, prediction.centerPosition.y - centerOffset.y);
        Vec2 originVelocity = new Vec2(prediction.centerVelocity.x + prediction.angularVelocity * centerOffset.y, prediction.centerVelocity.y - prediction.angularVelocity * centerOffset.x);
        Vec2 originAcceleration = originAcceleration(prediction.centerAcceleration, prediction.angularAcceleration, prediction.angularVelocity, centerOffset);
        body.setPosition(originPosition);
        body.setOrientation(prediction.orientation);
        body.setVelocity(originVelocity);
        body.setAcceleration(originAcceleration);
    }

    private static Vec2 originAcceleration(Vec2 centerAcceleration, double angularAcceleration, double angularVelocity, Vec2 centerOffset) {
        double angularVelocitySquared = angularVelocity * angularVelocity;
        return new Vec2(centerAcceleration.x + angularAcceleration * centerOffset.y + angularVelocitySquared * centerOffset.x, centerAcceleration.y - angularAcceleration * centerOffset.x + angularVelocitySquared * centerOffset.y);
    }

    private static Vec2 rotate(Angle2D orientation, Vec2 vector) {
        return new Vec2(orientation.rotateX(vector.x, vector.y), orientation.rotateY(vector.x, vector.y));
    }

    private record VelocityPrediction(PhysicalBody body, Vec2 velocity, Vec2 acceleration, double angularVelocity, double angularAcceleration, MotionStart motionStart) { }

    private record MotionPrediction(PhysicalBody body, Vec2 centerPosition, Angle2D orientation, Vec2 centerVelocity, Vec2 centerAcceleration, double angularVelocity, double angularAcceleration) { }

    private record MotionStart(Vec2 centerPosition, double heading, Vec2 centerVelocity, Vec2 centerAcceleration, double angularVelocity, double angularAcceleration) { }
}
