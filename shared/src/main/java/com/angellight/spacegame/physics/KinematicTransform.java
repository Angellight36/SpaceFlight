package com.angellight.spacegame.physics;

import com.angellight.spacegame.math.Quaternion;
import com.angellight.spacegame.math.Vec3;

/** Pose and first two derivatives of the source frame relative to the target, in target axes. */
public final class KinematicTransform extends TransformAccumulator<KinematicTransform> {
    private final SpatialTransform spatial = new SpatialTransform();
    private final Vec3 velocity = new Vec3(0, 0, 0);
    private final Vec3 acceleration = new Vec3(0, 0, 0);
    private final Vec3 omega = new Vec3(0, 0, 0);
    private final Vec3 alpha = new Vec3(0, 0, 0);
    private final Vec3 p = new Vec3(0, 0, 0);
    private final Vec3 v = new Vec3(0, 0, 0);
    private final Vec3 a = new Vec3(0, 0, 0);
    private final Vec3 cross = new Vec3(0, 0, 0);
    private final Vec3 temp = new Vec3(0, 0, 0);

    public void getTranslation(Vec3 output) { spatial.getTranslation(output); }
    public void getRotation(Quaternion output) { spatial.getRotation(output); }
    public void getVelocity(Vec3 output) { output.set(velocity); }
    public void getAcceleration(Vec3 output) { output.set(acceleration); }
    public void getAngularVelocity(Vec3 output) { output.set(omega); }
    public void getAngularAcceleration(Vec3 output) { output.set(alpha); }
    public Vec3 getAngularVelocity() { return new Vec3(omega); }
    public Vec3 getAngularAcceleration() { return new Vec3(alpha); }
    public void transformPosition(Vec3 point, Vec3 output) { spatial.transformPosition(point, output); }
    public void transformDirection(Vec3 direction, Vec3 output) { spatial.transformDirection(direction, output); }
    public void inverseTransformDirection(Vec3 direction, Vec3 output) { spatial.inverseTransformDirection(direction, output); }
    public void transformOrientation(Quaternion orientation, Quaternion output) { spatial.transformOrientation(orientation, output); }

    /** Includes the velocity of the rotating source frame at the supplied point. */
    public void transformVelocity(Vec3 point, Vec3 localVelocity, Vec3 output) {
        spatial.transformDirection(point, p);
        spatial.transformDirection(localVelocity, v);
        Vec3.cross(omega, p, cross);
        output.set(velocity.x + v.x + cross.x, velocity.y + v.y + cross.y, velocity.z + v.z + cross.z);
    }

    /** Includes Coriolis, centrifugal and angular-acceleration terms. */
    public void transformAcceleration(Vec3 point, Vec3 localVelocity, Vec3 localAcceleration, Vec3 output) {
        spatial.transformDirection(point, p);
        spatial.transformDirection(localVelocity, v);
        spatial.transformDirection(localAcceleration, a);
        Vec3.cross(omega, v, cross);
        Vec3.cross(alpha, p, temp);
        a.set(a.x + 2 * cross.x + temp.x, a.y + 2 * cross.y + temp.y, a.z + 2 * cross.z + temp.z);
        Vec3.cross(omega, p, cross);
        Vec3.cross(omega, cross, temp);
        output.set(acceleration.x + a.x + temp.x, acceleration.y + a.y + temp.y, acceleration.z + a.z + temp.z);
    }

    public Vec3 transformAngularVelocity(Vec3 local) {
        Vec3 result = new Vec3(0, 0, 0);
        transformAngularVelocity(local, result);
        return result;
    }

    /** Transforms angular velocity into target axes. */
    public void transformAngularVelocity(Vec3 local, Vec3 output) {
        spatial.transformDirection(local, output);
        output.set(output.x + omega.x, output.y + omega.y, output.z + omega.z);
    }

    public Vec3 transformAngularAcceleration(Vec3 localOmega, Vec3 localAlpha) {
        Vec3 result = new Vec3(0, 0, 0);
        transformAngularAcceleration(localOmega, localAlpha, result);
        return result;
    }

    /** Includes the change of angular axes in a rotating frame. */
    public void transformAngularAcceleration(Vec3 localOmega, Vec3 localAlpha, Vec3 output) {
        spatial.transformDirection(localOmega, p);
        Vec3.cross(omega, p, cross);
        spatial.transformDirection(localAlpha, output);
        output.set(output.x + alpha.x + cross.x, output.y + alpha.y + cross.y, output.z + alpha.z + cross.z);
    }

    @Override KinematicTransform emptyTransform() { return new KinematicTransform(); }

    @Override void setIdentity() {
        spatial.setIdentity();
        velocity.set(0, 0, 0);
        acceleration.set(0, 0, 0);
        omega.set(0, 0, 0);
        alpha.set(0, 0, 0);
    }

    @Override void readLink(ImmutableReferenceFrame frame) {
        spatial.readLink(frame);
        frame.getVelocity(velocity);
        frame.getAcceleration(acceleration);
        frame.getAngularVelocity(omega);
        frame.getAngularAcceleration(alpha);
    }

    @Override void prepend(KinematicTransform parent) {
        parent.transformAcceleration(spatial.translation, velocity, acceleration, acceleration);
        parent.transformVelocity(spatial.translation, velocity, velocity);
        parent.transformAngularAcceleration(omega, alpha, alpha);
        parent.transformAngularVelocity(omega, omega);
        spatial.prepend(parent.spatial);
    }

    @Override void expressIn(KinematicTransform target) {
        spatial.expressIn(target.spatial);
        Vec3 position = spatial.translation;
        Quaternion rotation = target.spatial.rotation;
        velocity.set(velocity.x - target.velocity.x, velocity.y - target.velocity.y, velocity.z - target.velocity.z);
        rotation.inverseRotate(velocity, velocity);
        Vec3 targetOmega = p;
        Vec3 targetAlpha = a;
        rotation.inverseRotate(target.omega, targetOmega);
        rotation.inverseRotate(target.alpha, targetAlpha);
        Vec3.cross(targetOmega, position, cross);
        velocity.set(velocity.x - cross.x, velocity.y - cross.y, velocity.z - cross.z);
        acceleration.set(acceleration.x - target.acceleration.x, acceleration.y - target.acceleration.y, acceleration.z - target.acceleration.z);
        rotation.inverseRotate(acceleration, acceleration);
        Vec3.cross(targetOmega, velocity, cross);
        Vec3.cross(targetAlpha, position, temp);
        acceleration.set(acceleration.x - 2 * cross.x - temp.x, acceleration.y - 2 * cross.y - temp.y, acceleration.z - 2 * cross.z - temp.z);
        Vec3.cross(targetOmega, position, cross);
        Vec3.cross(targetOmega, cross, temp);
        acceleration.set(acceleration.x - temp.x, acceleration.y - temp.y, acceleration.z - temp.z);
        omega.set(omega.x - target.omega.x, omega.y - target.omega.y, omega.z - target.omega.z);
        rotation.inverseRotate(omega, omega);
        alpha.set(alpha.x - target.alpha.x, alpha.y - target.alpha.y, alpha.z - target.alpha.z);
        rotation.inverseRotate(alpha, alpha);
        Vec3.cross(targetOmega, omega, cross);
        alpha.set(alpha.x - cross.x, alpha.y - cross.y, alpha.z - cross.z);
    }
}
