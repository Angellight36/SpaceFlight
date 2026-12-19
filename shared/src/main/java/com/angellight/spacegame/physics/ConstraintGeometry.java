package com.angellight.spacegame.physics;

import com.angellight.spacegame.IdentityRegistry;
import com.angellight.spacegame.math.Angle2D;
import com.angellight.spacegame.math.Vec2;

/** Measures constraint errors on the nearest branches before rotating them into solver axes. */
final class ConstraintGeometry {
    private ConstraintGeometry() { }

    static Vec2 difference(PhysicalBody first, Vec2 firstPoint, PhysicalBody second, Vec2 secondPoint, ImmutableReferenceFrame axes, IdentityRegistry identities, boolean velocity) {
        Vec2 point = ReferenceFrameTransform.transformPosition(first, second, firstPoint, identities);
        Vec2 difference = new Vec2(point.x - secondPoint.x, point.y - secondPoint.y);
        if (velocity) {
            KinematicTransform transform = ReferenceFrameTransform.resolveKinematic(first, second, identities);
            Vec2 differenceVelocity = new Vec2(0, 0);
            transform.transformVelocity(firstPoint, new Vec2(0, 0), differenceVelocity);
            double omega = FrameDynamics.rootAngularVelocity(second, identities);
            difference = new Vec2(differenceVelocity.x - omega * difference.y, differenceVelocity.y + omega * difference.x);
        }
        return ReferenceFrameTransform.transformDirection(second, axes, difference, identities);
    }

    static Vec2 acceleration(PhysicalBody body, Vec2 point, ImmutableReferenceFrame axes, IdentityRegistry identities) {
        ImmutableReferenceFrame parent = ReferenceFrameTransform.parentOf(body, identities);
        Vec2 force = body.getAccumulatedForce();
        Angle2D parentOrientation = FrameDynamics.rootOrientation(parent, identities);
        Vec2 rootForce = parentOrientation.rotate(force);
        Angle2D orientation = FrameDynamics.rootOrientation(body, identities);
        Vec2 center = body.getCenterOfMass();
        Vec2 lever = orientation.rotate(new Vec2(point.x - center.x, point.y - center.y));
        double omega = FrameDynamics.rootAngularVelocity(body, identities);
        double alpha = body.getAccumulatedTorque() / body.getMomentOfInertia();
        Vec2 root = new Vec2(rootForce.x / body.getMass() - alpha * lever.y - omega * omega * lever.x,
                rootForce.y / body.getMass() + alpha * lever.x - omega * omega * lever.y);
        return FrameDynamics.rootOrientation(axes, identities).inverseRotate(root);
    }
}
