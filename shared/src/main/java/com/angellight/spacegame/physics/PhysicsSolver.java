package com.angellight.spacegame.physics;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import com.angellight.spacegame.ID;
import com.angellight.spacegame.IdentityRegistry;
import com.angellight.spacegame.Registry;
import com.angellight.spacegame.math.Angle2D;
import com.angellight.spacegame.math.Vec2;

/** Integrates each body's center-of-mass motion directly in its immediate parent's coordinates. */
public final class PhysicsSolver {
    private final Registry<PhysicalBody> bodies;
    private final IdentityRegistry identities;
    private final Map<ID, MotionStart> motionStarts = new HashMap<>();
    private final Map<ID, InertialVelocity> expectedVelocities = new HashMap<>();
    private final Map<ID, InertialVelocity> preparedVelocities = new HashMap<>();
    private final Map<ID, RelativeStart> relativeStarts = new HashMap<>();
    private double preparedSeconds;
    private boolean forceStepPrepared;

    public PhysicsSolver(Registry<PhysicalBody> bodies, IdentityRegistry identities) {
        this.bodies = Objects.requireNonNull(bodies, "bodies");
        this.identities = Objects.requireNonNull(identities, "identities");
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
        expectedVelocities.clear();
        preparedVelocities.clear();
        relativeStarts.clear();
        for (PhysicalBody body : bodies) {
            ImmutableReferenceFrame parent = ReferenceFrameTransform.parentOf(body, identities);
            if (parent != null && parent.getParentID() != null) {
                InertialVelocity initial = inertialVelocity(body);
                Vec2 force = FrameDynamics.rootOrientation(parent, identities).rotate(body.getAccumulatedForce());
                expectedVelocities.put(body.getID(), new InertialVelocity(body,
                        new Vec2(initial.linear.x + force.x / body.getMass() * seconds, initial.linear.y + force.y / body.getMass() * seconds),
                        initial.angular + body.getAccumulatedTorque() / body.getMomentOfInertia() * seconds));
            }
            PhysicalBody ancestor = physicalAncestor(parent);
            if (ancestor != null) {
                Vec2 radius = relative(body, ancestor, false);
                Vec2 velocity = relative(body, ancestor, true);
                Vec2 first = ConstraintGeometry.acceleration(body, body.getCenterOfMass(), ancestor, identities);
                Vec2 second = ConstraintGeometry.acceleration(ancestor, ancestor.getCenterOfMass(), ancestor, identities);
                Vec2 acceleration = FrameDynamics.rootOrientation(ancestor, identities).rotate(new Vec2(first.x - second.x, first.y - second.y));
                relativeStarts.put(body.getID(), new RelativeStart(ancestor, radius, velocity, acceleration, new Vec2(0, 0)));
            }
            VelocityPrediction prediction = predictVelocity(body, seconds);
            predictions.add(prediction);
            motionStarts.put(body.getID(), prediction.motionStart);
        }
        for (VelocityPrediction prediction : predictions) {
            applyVelocity(prediction);
        }
        for (PhysicalBody body : bodies) {
            if (expectedVelocities.containsKey(body.getID())) preparedVelocities.put(body.getID(), inertialVelocity(body));
            RelativeStart start = relativeStarts.get(body.getID());
            if (start != null) relativeStarts.put(body.getID(), new RelativeStart(start.ancestor, start.radius, start.velocity, start.acceleration, relative(body, start.ancestor, true)));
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
        List<InertialVelocity> velocities = new ArrayList<>();
        List<PositionTarget> positions = new ArrayList<>();
        for (PhysicalBody body : bodies) {
            MotionStart start = motionStarts.get(body.getID());
            if (start == null) {
                throw new IllegalStateException("A physical body joined the registry after force integration");
            }
            predictions.add(predictMotion(body, start, seconds));
            RelativeStart relative = relativeStarts.get(body.getID());
            if (relative != null) {
                Vec2 actual = relative(body, relative.ancestor, true);
                Vec2 target = new Vec2(relative.radius.x + (relative.velocity.x + actual.x - relative.preparedVelocity.x) * seconds + 0.5 * relative.acceleration.x * seconds * seconds,
                        relative.radius.y + (relative.velocity.y + actual.y - relative.preparedVelocity.y) * seconds + 0.5 * relative.acceleration.y * seconds * seconds);
                int index = positions.size();
                while (index > 0 && positions.get(index - 1).body.getDepth() > body.getDepth()) index--;
                positions.add(index, new PositionTarget(body, relative.ancestor, target));
            }
            ImmutableReferenceFrame parent = ReferenceFrameTransform.parentOf(body, identities);
            if (parent != null && parent.getParentID() != null) {
                InertialVelocity actual = inertialVelocity(body);
                InertialVelocity expected = expectedVelocities.get(body.getID());
                InertialVelocity prepared = preparedVelocities.get(body.getID());
                InertialVelocity velocity = new InertialVelocity(body,
                        new Vec2(expected.linear.x + (actual.linear.x - prepared.linear.x), expected.linear.y + (actual.linear.y - prepared.linear.y)),
                        expected.angular + (actual.angular - prepared.angular));
                int index = velocities.size();
                while (index > 0 && velocities.get(index - 1).body.getDepth() > body.getDepth()) index--;
                velocities.add(index, velocity);
            }
        }
        for (MotionPrediction prediction : predictions) {
            applyMotion(prediction);
        }
        for (PositionTarget target : positions) {
            PhysicalBody body = target.body;
            Vec2 current = relative(body, target.ancestor, false);
            ImmutableReferenceFrame parent = ReferenceFrameTransform.parentOf(body, identities);
            Vec2 delta = FrameDynamics.rootOrientation(parent, identities).inverseRotate(new Vec2(target.radius.x - current.x, target.radius.y - current.y));
            Vec2 position = body.getPosition();
            position.x += delta.x;
            position.y += delta.y;
            body.setPosition(position);
        }
        // Reconcile finite-step rotating coordinates with the inertial velocity integrated above.
        // Parents are updated first so their motion is counted exactly once by each child.
        for (InertialVelocity target : velocities) {
            PhysicalBody body = target.body;
            InertialVelocity current = inertialVelocity(body);
            ImmutableReferenceFrame parent = ReferenceFrameTransform.parentOf(body, identities);
            Vec2 delta = FrameDynamics.rootOrientation(parent, identities).inverseRotate(new Vec2(target.linear.x - current.linear.x, target.linear.y - current.linear.y));
            Vec2 centerVelocity = body.getCenterOfMassVelocity();
            centerVelocity.x += delta.x;
            centerVelocity.y += delta.y;
            double omega = body.getAngularVelocity() + target.angular - current.angular;
            Vec2 offset = body.getOrientation().rotate(body.getCenterOfMass());
            body.setAngularVelocity(omega);
            body.setVelocity(new Vec2(centerVelocity.x + omega * offset.y, centerVelocity.y - omega * offset.x));
        }
        for (PhysicalBody body : bodies) {
            body.clearForces();
        }
        motionStarts.clear();
        expectedVelocities.clear();
        preparedVelocities.clear();
        relativeStarts.clear();
        forceStepPrepared = false;
    }

    private VelocityPrediction predictVelocity(PhysicalBody body, double seconds) {
        Vec2 force = body.getAccumulatedForce();
        Vec2 centerAcceleration = new Vec2(force.x / body.getMass(), force.y / body.getMass());
        double angularAcceleration = body.getAccumulatedTorque() / body.getMomentOfInertia();
        Vec2 centerPosition = body.getCenterOfMassPosition();
        Vec2 initialCenterVelocity = body.getCenterOfMassVelocity();
        ImmutableReferenceFrame parent = ReferenceFrameTransform.parentOf(body, identities);
        if (parent != null && parent.getParentID() != null) {
            FrameDynamics.Motion motion = FrameDynamics.motion(parent, identities);
            Vec2 carrierAcceleration = motion.orientation().inverseRotate(motion.acceleration());
            double omega = motion.omega();
            double alpha = motion.alpha();
            centerAcceleration.x += -carrierAcceleration.x + 2 * omega * initialCenterVelocity.y + alpha * centerPosition.y + omega * omega * centerPosition.x;
            centerAcceleration.y += -carrierAcceleration.y - 2 * omega * initialCenterVelocity.x - alpha * centerPosition.x + omega * omega * centerPosition.y;
            angularAcceleration -= alpha;
        }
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

    private InertialVelocity inertialVelocity(PhysicalBody body) {
        KinematicTransform transform = new KinematicTransform();
        ReferenceFrameTransform.resolveKinematicToRoot(body, identities, transform);
        Vec2 velocity = new Vec2(0, 0);
        transform.transformVelocity(body.getCenterOfMass(), new Vec2(0, 0), velocity);
        return new InertialVelocity(body, velocity, transform.getAngularVelocity());
    }

    private PhysicalBody physicalAncestor(ImmutableReferenceFrame frame) {
        while (frame != null) {
            if (frame instanceof PhysicalBody body) return body;
            frame = ReferenceFrameTransform.parentOf(frame, identities);
        }
        return null;
    }

    private Vec2 relative(PhysicalBody body, PhysicalBody ancestor, boolean velocity) {
        Vec2 result = ConstraintGeometry.difference(body, body.getCenterOfMass(), ancestor, ancestor.getCenterOfMass(), ancestor, identities, velocity);
        return FrameDynamics.rootOrientation(ancestor, identities).rotate(result);
    }

    private record VelocityPrediction(PhysicalBody body, Vec2 velocity, Vec2 acceleration, double angularVelocity, double angularAcceleration, MotionStart motionStart) { }

    private record MotionPrediction(PhysicalBody body, Vec2 centerPosition, Angle2D orientation, Vec2 centerVelocity, Vec2 centerAcceleration, double angularVelocity, double angularAcceleration) { }

    private record MotionStart(Vec2 centerPosition, double heading, Vec2 centerVelocity, Vec2 centerAcceleration, double angularVelocity, double angularAcceleration) { }

    private record InertialVelocity(PhysicalBody body, Vec2 linear, double angular) { }

    private record RelativeStart(PhysicalBody ancestor, Vec2 radius, Vec2 velocity, Vec2 acceleration, Vec2 preparedVelocity) { }

    private record PositionTarget(PhysicalBody body, PhysicalBody ancestor, Vec2 radius) { }
}
