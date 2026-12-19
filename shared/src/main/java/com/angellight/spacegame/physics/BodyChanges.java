package com.angellight.spacegame.physics;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.angellight.spacegame.ID;
import com.angellight.spacegame.IdentityRegistry;
import com.angellight.spacegame.Registry;
import com.angellight.spacegame.math.Angle2D;
import com.angellight.spacegame.math.Vec2;

/** Applies independent body corrections while removing motion inherited from corrected ancestors. */
final class BodyChanges {
    private BodyChanges() { }

    record Change(PhysicalBody body, Vec2 linear, double angular) { }

    static void apply(Registry<PhysicalBody> bodies, IdentityRegistry identities, ImmutableReferenceFrame axes, List<Change> changes, boolean pose) {
        Angle2D axesOrientation = FrameDynamics.rootOrientation(axes, identities);
        Map<ID, Change> targets = new HashMap<>();
        for (Change change : changes) {
            targets.put(change.body.getID(), new Change(change.body, axesOrientation.rotate(change.linear), change.angular));
        }
        List<Snapshot> snapshots = new ArrayList<>();
        for (PhysicalBody body : bodies) {
            ImmutableReferenceFrame parent = ReferenceFrameTransform.parentOf(body, identities);
            PhysicalBody ancestor = null;
            boolean affected = targets.containsKey(body.getID());
            while (parent != null) {
                if (parent instanceof PhysicalBody physical && targets.containsKey(physical.getID())) affected = true;
                parent = ReferenceFrameTransform.parentOf(parent, identities);
            }
            if (!affected) continue;
            parent = ReferenceFrameTransform.parentOf(body, identities);
            while (parent != null) {
                if (parent instanceof PhysicalBody physical && bodies.contains(physical)) {
                    for (ImmutableReferenceFrame candidate = physical; candidate != null; candidate = ReferenceFrameTransform.parentOf(candidate, identities)) {
                        if (targets.containsKey(candidate.getID())) {
                            ancestor = physical;
                            break;
                        }
                    }
                    if (ancestor != null) break;
                }
                parent = ReferenceFrameTransform.parentOf(parent, identities);
            }
            Vec2 radius = new Vec2(0, 0);
            Vec2 relativeVelocity = new Vec2(0, 0);
            double ancestorOmega = 0;
            if (ancestor != null) {
                SpatialTransform spatial = ReferenceFrameTransform.resolveSpatial(body, ancestor, identities);
                spatial.transformPosition(body.getCenterOfMass(), radius);
                Vec2 center = ancestor.getCenterOfMass();
                radius.x -= center.x;
                radius.y -= center.y;
                KinematicTransform motion = ReferenceFrameTransform.resolveKinematic(body, ancestor, identities);
                motion.transformVelocity(body.getCenterOfMass(), new Vec2(0, 0), relativeVelocity);
                Angle2D orientation = FrameDynamics.rootOrientation(ancestor, identities);
                radius = orientation.rotate(radius);
                relativeVelocity = orientation.rotate(relativeVelocity);
                ancestorOmega = FrameDynamics.rootAngularVelocity(ancestor, identities);
            }
            Snapshot snapshot = new Snapshot(body, ancestor, radius, relativeVelocity, ancestorOmega, FrameDynamics.rootAngularVelocity(body, identities));
            int index = snapshots.size();
            while (index > 0 && snapshots.get(index - 1).body.getDepth() > body.getDepth()) index--;
            snapshots.add(index, snapshot);
        }
        for (Snapshot snapshot : snapshots) {
            PhysicalBody body = snapshot.body;
            Change target = targets.get(body.getID());
            Change inherited = snapshot.ancestor == null ? null : targets.get(snapshot.ancestor.getID());
            Vec2 own = target == null ? new Vec2(0, 0) : target.linear;
            Vec2 carrier = inherited == null ? new Vec2(0, 0) : inherited.linear;
            double ownAngular = target == null ? 0 : target.angular;
            double carrierAngular = inherited == null ? 0 : inherited.angular;
            Vec2 centerVelocity = body.getCenterOfMassVelocity();
            Vec2 centerAcceleration = body.getCenterOfMassAcceleration();
            double angularAcceleration = body.getAngularAcceleration();
            if (pose) {
                double sine = Math.sin(carrierAngular);
                double halfSine = Math.sin(carrierAngular / 2);
                double cosineMinusOne = -2 * halfSine * halfSine;
                Vec2 delta = new Vec2(own.x - carrier.x - cosineMinusOne * snapshot.radius.x + sine * snapshot.radius.y,
                        own.y - carrier.y - sine * snapshot.radius.x - cosineMinusOne * snapshot.radius.y);
                changePose(body, FrameDynamics.rootOrientation(ReferenceFrameTransform.parentOf(body, identities), identities).inverseRotate(delta), ownAngular - carrierAngular);
                Vec2 offset = body.getOrientation().rotate(body.getCenterOfMass());
                double omega = body.getAngularVelocity();
                body.setAcceleration(new Vec2(centerAcceleration.x + angularAcceleration * offset.y + omega * omega * offset.x,
                        centerAcceleration.y - angularAcceleration * offset.x + omega * omega * offset.y));
            }
            double angularDelta = pose ? 0 : ownAngular;
            double desiredOmega = snapshot.omega + angularDelta;
            double currentOmega = FrameDynamics.rootAngularVelocity(body, identities);
            setCenterVelocity(body, centerVelocity, body.getAngularVelocity() + desiredOmega - currentOmega);
            if (snapshot.ancestor == null) {
                if (!pose) {
                    Vec2 local = FrameDynamics.rootOrientation(ReferenceFrameTransform.parentOf(body, identities), identities).inverseRotate(own);
                    centerVelocity.x += local.x;
                    centerVelocity.y += local.y;
                    setCenterVelocity(body, centerVelocity, body.getAngularVelocity());
                }
                continue;
            }
            double parentDeltaOmega = pose ? 0 : carrierAngular;
            Vec2 newRadius = new Vec2(snapshot.radius.x + (pose ? own.x - carrier.x : 0), snapshot.radius.y + (pose ? own.y - carrier.y : 0));
            Vec2 desired = new Vec2(snapshot.relativeVelocity.x - snapshot.ancestorOmega * snapshot.radius.y + (pose ? 0 : own.x - carrier.x)
                    + (snapshot.ancestorOmega + parentDeltaOmega) * newRadius.y,
                    snapshot.relativeVelocity.y + snapshot.ancestorOmega * snapshot.radius.x + (pose ? 0 : own.y - carrier.y)
                    - (snapshot.ancestorOmega + parentDeltaOmega) * newRadius.x);
            KinematicTransform motion = ReferenceFrameTransform.resolveKinematic(body, snapshot.ancestor, identities);
            Vec2 current = new Vec2(0, 0);
            motion.transformVelocity(body.getCenterOfMass(), new Vec2(0, 0), current);
            current = FrameDynamics.rootOrientation(snapshot.ancestor, identities).rotate(current);
            Vec2 delta = new Vec2(desired.x - current.x, desired.y - current.y);
            Vec2 local = FrameDynamics.rootOrientation(ReferenceFrameTransform.parentOf(body, identities), identities).inverseRotate(delta);
            centerVelocity = body.getCenterOfMassVelocity();
            centerVelocity.x += local.x;
            centerVelocity.y += local.y;
            setCenterVelocity(body, centerVelocity, body.getAngularVelocity());
        }
    }

    private static void changePose(PhysicalBody body, Vec2 delta, double angle) {
        Vec2 center = body.getCenterOfMassPosition();
        center.x += delta.x;
        center.y += delta.y;
        Angle2D orientation = body.getOrientation();
        orientation.addAngle(angle);
        Vec2 offset = orientation.rotate(body.getCenterOfMass());
        body.setPosition(new Vec2(center.x - offset.x, center.y - offset.y));
        body.setOrientation(orientation);
    }

    private static void setCenterVelocity(PhysicalBody body, Vec2 velocity, double angular) {
        Vec2 offset = body.getOrientation().rotate(body.getCenterOfMass());
        body.setAngularVelocity(angular);
        body.setVelocity(new Vec2(velocity.x + angular * offset.y, velocity.y - angular * offset.x));
    }

    private record Snapshot(PhysicalBody body, PhysicalBody ancestor, Vec2 radius, Vec2 relativeVelocity, double ancestorOmega, double omega) { }
}
