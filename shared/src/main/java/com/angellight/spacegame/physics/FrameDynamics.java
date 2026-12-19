package com.angellight.spacegame.physics;

import com.angellight.spacegame.IdentityRegistry;
import com.angellight.spacegame.math.Angle2D;
import com.angellight.spacegame.math.Vec2;

/** Resolves instantaneous inertial derivatives without composing large translations. */
final class FrameDynamics {
    private FrameDynamics() { }

    static Angle2D rootOrientation(ImmutableReferenceFrame frame, IdentityRegistry identities) {
        Angle2D result = new Angle2D(0);
        while (frame != null && frame.getParentID() != null) {
            result.addHeading(frame.getOrientation());
            frame = ReferenceFrameTransform.parentOf(frame, identities);
        }
        return result;
    }

    static double rootAngularVelocity(ImmutableReferenceFrame frame, IdentityRegistry identities) {
        double result = 0;
        while (frame != null && frame.getParentID() != null) {
            result += frame.getAngularVelocity();
            frame = ReferenceFrameTransform.parentOf(frame, identities);
        }
        return result;
    }

    static Motion motion(ImmutableReferenceFrame frame, IdentityRegistry identities) {
        if (frame == null || frame.getParentID() == null) return new Motion(new Angle2D(0), new Vec2(0, 0), 0, 0);
        Motion parent = motion(ReferenceFrameTransform.parentOf(frame, identities), identities);
        Angle2D orientation = new Angle2D(parent.orientation.getCos(), parent.orientation.getSin());
        orientation.addHeading(frame.getOrientation());
        double omega = parent.omega + frame.getAngularVelocity();
        double alpha;
        Vec2 acceleration;
        if (frame instanceof PhysicalBody body) {
            alpha = body.getAccumulatedTorque() / body.getMomentOfInertia();
            Vec2 force = parent.orientation.rotate(body.getAccumulatedForce());
            Vec2 offset = orientation.rotate(body.getCenterOfMass());
            acceleration = new Vec2(force.x / body.getMass() + alpha * offset.y + omega * omega * offset.x,
                    force.y / body.getMass() - alpha * offset.x + omega * omega * offset.y);
        } else {
            alpha = parent.alpha + frame.getAngularAcceleration();
            Vec2 position = parent.orientation.rotate(frame.getPosition());
            Vec2 velocity = parent.orientation.rotate(frame.getVelocity());
            Vec2 local = parent.orientation.rotate(frame.getAcceleration());
            acceleration = new Vec2(parent.acceleration.x + local.x - 2 * parent.omega * velocity.y - parent.alpha * position.y - parent.omega * parent.omega * position.x,
                    parent.acceleration.y + local.y + 2 * parent.omega * velocity.x + parent.alpha * position.x - parent.omega * parent.omega * position.y);
        }
        return new Motion(orientation, acceleration, omega, alpha);
    }

    record Motion(Angle2D orientation, Vec2 acceleration, double omega, double alpha) { }
}
