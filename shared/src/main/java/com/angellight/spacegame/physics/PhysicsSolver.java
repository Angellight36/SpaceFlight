package com.angellight.spacegame.physics;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import com.angellight.spacegame.Registry;
import com.angellight.spacegame.math.Angle2D;
import com.angellight.spacegame.math.Vec2;

/** Integrates each body's center-of-mass motion directly in its immediate parent's coordinates. */
public final class PhysicsSolver {
    private final Registry<PhysicalBody> bodies;

    public PhysicsSolver(Registry<PhysicalBody> bodies) {
        this.bodies = Objects.requireNonNull(bodies, "bodies");
    }

    /** Predicts all local states before committing any body, then clears accumulated loads. */
    public void update(double seconds) {
        if (!Double.isFinite(seconds) || seconds <= 0) {
            throw new IllegalArgumentException("Physics step must be positive and finite");
        }
        List<Prediction> predictions = new ArrayList<>();
        for (PhysicalBody body : bodies) {
            predictions.add(predict(body, seconds));
        }
        for (Prediction prediction : predictions) {
            apply(prediction);
        }
        for (PhysicalBody body : bodies) {
            body.clearForces();
        }
    }

    private static Prediction predict(PhysicalBody body, double seconds) {
        Vec2 initialCenterPosition = body.getCenterOfMassPosition();
        Vec2 initialCenterVelocity = body.getCenterOfMassVelocity();
        Vec2 force = body.getAccumulatedForce();
        Vec2 centerAcceleration = new Vec2(force.x / body.getMass(), force.y / body.getMass());
        double angularAcceleration = body.getAccumulatedTorque() / body.getMomentOfInertia();
        double initialAngularVelocity = body.getAngularVelocity();
        double angularVelocity = initialAngularVelocity + angularAcceleration * seconds;
        double heading = body.getOrientation().getTheta() + initialAngularVelocity * seconds + 0.5 * angularAcceleration * seconds * seconds;
        Angle2D orientation = new Angle2D(heading);
        Vec2 localCenter = body.getCenterOfMass();
        Vec2 centerOffset = rotate(orientation, localCenter);
        Vec2 centerPosition = new Vec2(initialCenterPosition.x + initialCenterVelocity.x * seconds + 0.5 * centerAcceleration.x * seconds * seconds,
                initialCenterPosition.y + initialCenterVelocity.y * seconds + 0.5 * centerAcceleration.y * seconds * seconds);
        Vec2 centerVelocity = new Vec2(initialCenterVelocity.x + centerAcceleration.x * seconds, initialCenterVelocity.y + centerAcceleration.y * seconds);
        Vec2 originPosition = new Vec2(centerPosition.x - centerOffset.x, centerPosition.y - centerOffset.y);
        Vec2 originVelocity = new Vec2(centerVelocity.x + angularVelocity * centerOffset.y, centerVelocity.y - angularVelocity * centerOffset.x);
        double angularVelocitySquared = angularVelocity * angularVelocity;
        Vec2 originAcceleration = new Vec2(centerAcceleration.x + angularAcceleration * centerOffset.y + angularVelocitySquared * centerOffset.x,
                centerAcceleration.y - angularAcceleration * centerOffset.x + angularVelocitySquared * centerOffset.y);
        return new Prediction(body, originPosition, orientation, originVelocity, originAcceleration, angularVelocity, angularAcceleration);
    }

    private static Vec2 rotate(Angle2D orientation, Vec2 vector) {
        return new Vec2(orientation.rotateX(vector.x, vector.y), orientation.rotateY(vector.x, vector.y));
    }

    private static void apply(Prediction prediction) {
        PhysicalBody body = prediction.body;
        body.setPosition(prediction.position);
        body.setOrientation(prediction.orientation);
        body.setVelocity(prediction.velocity);
        body.setAcceleration(prediction.acceleration);
        body.setAngularVelocity(prediction.angularVelocity);
        body.setAngularAcceleration(prediction.angularAcceleration);
    }

    private record Prediction(PhysicalBody body, Vec2 position, Angle2D orientation, Vec2 velocity, Vec2 acceleration, double angularVelocity, double angularAcceleration) { }
}
