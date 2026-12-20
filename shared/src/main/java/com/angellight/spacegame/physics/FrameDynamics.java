package com.angellight.spacegame.physics;

import com.angellight.spacegame.IdentityRegistry;
import com.angellight.spacegame.math.Quaternion;
import com.angellight.spacegame.math.Vec3;
import com.angellight.spacegame.math.VectorMath;

/** Inertial derivatives of a frame, including loads prepared for physical ancestors. */
final class FrameDynamics {
    private FrameDynamics() { }

    static Motion motion(ImmutableReferenceFrame frame, IdentityRegistry identities) {
        if (frame == null || frame.getParentID() == null) return new Motion(new Quaternion(), new Vec3(0, 0, 0), new Vec3(0, 0, 0), new Vec3(0, 0, 0));
        Motion parent = motion(ReferenceFrameTransform.parentOf(frame, identities), identities);
        Quaternion orientation = new Quaternion();
        Quaternion.multiply(parent.orientation, frame.getOrientation(), orientation);
        Vec3 localOmega = parent.orientation.rotate(frame.getAngularVelocity());
        Vec3 omega = VectorMath.add(parent.omega, localOmega);
        Vec3 alpha;
        Vec3 acceleration;
        if (frame instanceof PhysicalBody body) {
            Vec3 bodyOmega = orientation.inverseRotate(omega);
            Vec3 momentum = new Vec3(0, 0, 0);
            body.getInertiaTensor().multiply(bodyOmega, momentum);
            Vec3 localTorque = orientation.inverseRotate(parent.orientation.rotate(body.getAccumulatedTorque()));
            Vec3 localAlpha = new Vec3(0, 0, 0);
            body.getInertiaTensor().solve(VectorMath.subtract(localTorque, VectorMath.cross(bodyOmega, momentum)), localAlpha);
            alpha = orientation.rotate(localAlpha);
            Vec3 offset = orientation.rotate(body.getCenterOfMass());
            Vec3 centerAcceleration = VectorMath.scale(parent.orientation.rotate(body.getAccumulatedForce()), 1 / body.getMass());
            acceleration = VectorMath.subtract(centerAcceleration, VectorMath.add(VectorMath.cross(alpha, offset), VectorMath.cross(omega, VectorMath.cross(omega, offset))));
        } else {
            alpha = VectorMath.add(parent.alpha, VectorMath.add(parent.orientation.rotate(frame.getAngularAcceleration()), VectorMath.cross(parent.omega, localOmega)));
            Vec3 p = parent.orientation.rotate(frame.getPosition());
            Vec3 v = parent.orientation.rotate(frame.getVelocity());
            acceleration = VectorMath.add(parent.acceleration, parent.orientation.rotate(frame.getAcceleration()));
            acceleration = VectorMath.add(acceleration, VectorMath.scale(VectorMath.cross(parent.omega, v), 2));
            acceleration = VectorMath.add(acceleration, VectorMath.add(VectorMath.cross(parent.alpha, p), VectorMath.cross(parent.omega, VectorMath.cross(parent.omega, p))));
        }
        return new Motion(orientation, acceleration, omega, alpha);
    }

    record Motion(Quaternion orientation, Vec3 acceleration, Vec3 omega, Vec3 alpha) { }
}
