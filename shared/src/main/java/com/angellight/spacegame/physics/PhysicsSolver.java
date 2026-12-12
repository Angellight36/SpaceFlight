package com.angellight.spacegame.physics;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import com.angellight.spacegame.ID;
import com.angellight.spacegame.IdentityRegistry;
import com.angellight.spacegame.Registry;
import com.angellight.spacegame.math.Angle2D;
import com.angellight.spacegame.math.Vec2;

/** Integrates all body center-of-mass trajectories before committing local frame states. */
public final class PhysicsSolver {
    private final Registry<PhysicalBody> bodies;
    private final IdentityRegistry identities;

    public PhysicsSolver(Registry<PhysicalBody> bodies, IdentityRegistry identities) {
        this.bodies = Objects.requireNonNull(bodies, "bodies");
        this.identities = Objects.requireNonNull(identities, "identities");
    }

    /** Predicts the complete step, commits every local state, then clears accumulated loads. */
    public void update(double seconds) {
        if (!Double.isFinite(seconds) || seconds <= 0) {
            throw new IllegalArgumentException("Physics step must be positive and finite");
        }
        List<BodyPrediction> predictions = capturePredictions(seconds);
        IdentityRegistry predictedIdentities = createPredictedFrames(predictions);
        sortByDepth(predictions, predictedIdentities);
        Map<PhysicalBody, ReferenceFrameTransform.State> localStates = new IdentityHashMap<>();
        for (BodyPrediction prediction : predictions) {
            PredictedFrame frame = prediction.frame;
            ReferenceFrameTransform.State local = ReferenceFrameTransform.fromRoot(frame, prediction.worldState, predictedIdentities);
            frame.setState(local);
            localStates.put(prediction.body, local);
        }
        for (BodyPrediction prediction : predictions) {
            apply(prediction.body, localStates.get(prediction.body));
        }
        for (PhysicalBody body : bodies) {
            body.clearForces();
        }
    }

    private List<BodyPrediction> capturePredictions(double seconds) {
        List<BodyPrediction> predictions = new ArrayList<>();
        ID rootID = null;
        for (PhysicalBody body : bodies) {
            if (body.getParentID() == null) {
                throw new IllegalStateException("A physical body must be parented to the universe before integration");
            }
            List<ImmutableReferenceFrame> path = ReferenceFrameTransform.pathToRoot(body, identities);
            ImmutableReferenceFrame bodyRoot = path.get(path.size() - 1);
            if (rootID == null) {
                rootID = bodyRoot.getID();
            } else if (!rootID.equals(bodyRoot.getID())) {
                throw new IllegalArgumentException("Physical bodies belong to disconnected reference-frame roots");
            }
            MotionTrajectory.State centerOfMass = MotionTrajectory.capture(body, identities).at(seconds);
            Vec2 localCenter = body.getCenterOfMass();
            Angle2D orientation = new Angle2D(centerOfMass.heading());
            Vec2 offset = rotate(orientation, localCenter);
            double omega = centerOfMass.angularVelocity();
            double alpha = centerOfMass.angularAcceleration();
            Vec2 origin = new Vec2(centerOfMass.x() - offset.x, centerOfMass.y() - offset.y);
            Vec2 originVelocity = new Vec2(centerOfMass.velocityX() + omega * offset.y, centerOfMass.velocityY() - omega * offset.x);
            Vec2 originAcceleration = new Vec2(centerOfMass.accelerationX() + alpha * offset.y + omega * omega * offset.x,
                    centerOfMass.accelerationY() - alpha * offset.x + omega * omega * offset.y);
            ReferenceFrameTransform.State worldState = new ReferenceFrameTransform.State(origin, originVelocity, originAcceleration, centerOfMass.heading(), omega, alpha);
            predictions.add(new BodyPrediction(body, new PredictedFrame(body.getID(), body.getParentID()), worldState));
        }
        return predictions;
    }

    private IdentityRegistry createPredictedFrames(List<BodyPrediction> predictions) {
        IdentityRegistry predicted = new IdentityRegistry();
        if (predictions.isEmpty()) {
            return predicted;
        }
        List<ImmutableReferenceFrame> path = ReferenceFrameTransform.pathToRoot(predictions.get(0).body, identities);
        ImmutableReferenceFrame root = path.get(path.size() - 1);
        predicted.register(root);
        for (BodyPrediction prediction : predictions) {
            predicted.register(prediction.frame);
        }
        return predicted;
    }

    private static void sortByDepth(List<BodyPrediction> predictions, IdentityRegistry identities) {
        for (int index = 1; index < predictions.size(); index++) {
            BodyPrediction value = predictions.get(index);
            int depth = ReferenceFrameTransform.pathToRoot(value.frame, identities).size();
            int insertion = index;
            while (insertion > 0 && ReferenceFrameTransform.pathToRoot(predictions.get(insertion - 1).frame, identities).size() > depth) {
                predictions.set(insertion, predictions.get(insertion - 1));
                insertion--;
            }
            predictions.set(insertion, value);
        }
    }

    private static Vec2 rotate(Angle2D angle, Vec2 vector) {
        return new Vec2(angle.rotateX(vector.x, vector.y), angle.rotateY(vector.x, vector.y));
    }

    private static void apply(PhysicalBody body, ReferenceFrameTransform.State state) {
        body.setPosition(state.origin());
        body.setOrientation(new Angle2D(state.orientation()));
        body.setVelocity(state.velocity());
        body.setAcceleration(state.acceleration());
        body.setAngularVelocity(state.angularVelocity());
        body.setAngularAcceleration(state.angularAcceleration());
    }

    private record BodyPrediction(PhysicalBody body, PredictedFrame frame, ReferenceFrameTransform.State worldState) { }

    private static final class PredictedFrame implements ReferenceFrame {
        private final ID id;
        private ID parentID;
        private Vec2 position = new Vec2(0, 0);
        private Vec2 velocity = new Vec2(0, 0);
        private Vec2 acceleration = new Vec2(0, 0);
        private Angle2D orientation = new Angle2D(0);
        private double angularVelocity;
        private double angularAcceleration;
        private PredictedFrame(ID id, ID parentID) {
            this.id = id;
            this.parentID = parentID;
        }

        private void setState(ReferenceFrameTransform.State state) {
            setPosition(state.origin());
            setOrientation(new Angle2D(state.orientation()));
            setVelocity(state.velocity());
            setAcceleration(state.acceleration());
            setAngularVelocity(state.angularVelocity());
            setAngularAcceleration(state.angularAcceleration());
        }

        @Override public ID getID() { return id; }
        @Override public ID getParentID() { return parentID; }
        @Override public Vec2 getPosition() { return new Vec2(position.x, position.y); }
        @Override public Angle2D getOrientation() { return new Angle2D(orientation.getCos(), orientation.getSin()); }
        @Override public Vec2 getVelocity() { return new Vec2(velocity.x, velocity.y); }
        @Override public Vec2 getAcceleration() { return new Vec2(acceleration.x, acceleration.y); }
        @Override public double getAngularVelocity() { return angularVelocity; }
        @Override public double getAngularAcceleration() { return angularAcceleration; }
        @Override public void setPosition(Vec2 position) { this.position = new Vec2(position.x, position.y); }
        @Override public void setOrientation(Angle2D orientation) { this.orientation = new Angle2D(orientation.getCos(), orientation.getSin()); }
        @Override public void setVelocity(Vec2 velocity) { this.velocity = new Vec2(velocity.x, velocity.y); }
        @Override public void setAcceleration(Vec2 acceleration) { this.acceleration = new Vec2(acceleration.x, acceleration.y); }
        @Override public void setAngularVelocity(double velocity) { angularVelocity = velocity; }
        @Override public void setAngularAcceleration(double acceleration) { angularAcceleration = acceleration; }
        @Override public void setParentIDRaw(ID parentID) { this.parentID = parentID; }
    }
}
