package com.angellight.spacegame.physics;

import com.angellight.spacegame.math.Angle2D;
import com.angellight.spacegame.math.Vec2;

/**
 * The pose and motion of the source frame relative to the target frame, expressed in target axes.
 * Position and motion inputs use source axes, with velocity and acceleration measured relative to the source frame.
 * Like a spatial transform, this caller-owned object describes a single instant and must be resolved again after changes.
 */
public final class KinematicTransform extends TransformAccumulator<KinematicTransform> {
    private final SpatialTransform spatial = new SpatialTransform();
    private final Vec2 velocity = new Vec2(0, 0);
    private final Vec2 acceleration = new Vec2(0, 0);
    private double angularVelocity;
    private double angularAcceleration;

    /** Writes the source origin in target coordinates. */
    public void getTranslation(Vec2 output) {
        spatial.getTranslation(output);
    }

    /** Writes the source axes' orientation relative to the target axes. */
    public void getRotation(Angle2D output) {
        spatial.getRotation(output);
    }

    /** Writes the source origin's velocity relative to the target frame. */
    public void getVelocity(Vec2 output) {
        SpatialTransform.write(output, velocity.x, velocity.y);
    }

    /** Writes the source origin's acceleration relative to the target frame. */
    public void getAcceleration(Vec2 output) {
        SpatialTransform.write(output, acceleration.x, acceleration.y);
    }

    /** {@return source angular velocity relative to the target, in radians per second} */
    public double getAngularVelocity() {
        return angularVelocity;
    }

    /** {@return source angular acceleration relative to the target, in radians per second squared} */
    public double getAngularAcceleration() {
        return angularAcceleration;
    }

    /** Applies the spatial transform to the point. The input and output may be the same vector. */
    public void transformPosition(Vec2 point, Vec2 output) {
        spatial.transformPosition(point, output);
    }

    /** Applies the rotation to the direction. The input and output may be the same vector. */
    public void transformDirection(Vec2 direction, Vec2 output) {
        spatial.transformDirection(direction, output);
    }

    /** Writes a direction in source axes from a direction expressed in target axes. */
    public void inverseTransformDirection(Vec2 direction, Vec2 output) {
        spatial.inverseTransformDirection(direction, output);
    }

    /** Writes the supplied orientation in target axes. The input and output may be the same angle. */
    public void transformOrientation(Angle2D orientation, Angle2D output) {
        spatial.transformOrientation(orientation, output);
    }

    /** Transforms velocity at the given source point, including the source frame's motion. */
    public void transformVelocity(Vec2 point, Vec2 localVelocity, Vec2 output) {
        Angle2D rotation = spatial.rotation;
        double px = rotation.rotateX(point.x, point.y);
        double py = rotation.rotateY(point.x, point.y);
        double vx = rotation.rotateX(localVelocity.x, localVelocity.y);
        double vy = rotation.rotateY(localVelocity.x, localVelocity.y);
        SpatialTransform.write(output, velocity.x + vx - angularVelocity * py, velocity.y + vy + angularVelocity * px);
    }

    /** Transforms acceleration at the given source point and velocity, including rotating frame terms. */
    public void transformAcceleration(Vec2 point, Vec2 localVelocity, Vec2 localAcceleration, Vec2 output) {
        Angle2D rotation = spatial.rotation;
        double px = rotation.rotateX(point.x, point.y);
        double py = rotation.rotateY(point.x, point.y);
        double vx = rotation.rotateX(localVelocity.x, localVelocity.y);
        double vy = rotation.rotateY(localVelocity.x, localVelocity.y);
        double ax = rotation.rotateX(localAcceleration.x, localAcceleration.y);
        double ay = rotation.rotateY(localAcceleration.x, localAcceleration.y);
        double omegaSquared = angularVelocity * angularVelocity;
        double x = acceleration.x + ax - 2 * angularVelocity * vy - angularAcceleration * py - omegaSquared * px;
        double y = acceleration.y + ay + 2 * angularVelocity * vx + angularAcceleration * px - omegaSquared * py;
        SpatialTransform.write(output, x, y);
    }

    public double transformAngularVelocity(double localAngularVelocity) {
        return angularVelocity + localAngularVelocity;
    }

    public double transformAngularAcceleration(double localAngularAcceleration) {
        return angularAcceleration + localAngularAcceleration;
    }

    @Override
    KinematicTransform emptyTransform() {
        return new KinematicTransform();
    }

    @Override
    void setIdentity() {
        spatial.setIdentity();
        SpatialTransform.write(velocity, 0, 0);
        SpatialTransform.write(acceleration, 0, 0);
        angularVelocity = 0;
        angularAcceleration = 0;
    }

    @Override
    void readLink(ImmutableReferenceFrame frame) {
        spatial.readLink(frame);
        frame.getVelocity(velocity);
        frame.getAcceleration(acceleration);
        angularVelocity = frame.getAngularVelocity();
        angularAcceleration = frame.getAngularAcceleration();
    }

    @Override
    void prepend(KinematicTransform parent) {
        parent.transformAcceleration(spatial.translation, velocity, acceleration, acceleration);
        parent.transformVelocity(spatial.translation, velocity, velocity);
        angularVelocity += parent.angularVelocity;
        angularAcceleration += parent.angularAcceleration;
        spatial.prepend(parent.spatial);
    }

    @Override
    void expressIn(KinematicTransform target) {
        spatial.expressIn(target.spatial);
        Vec2 position = spatial.translation;
        Angle2D rotation = target.spatial.rotation;
        double omega = target.angularVelocity;
        double alpha = target.angularAcceleration;
        double dvx = velocity.x - target.velocity.x;
        double dvy = velocity.y - target.velocity.y;
        double vx = rotation.inverseRotateX(dvx, dvy) + omega * position.y;
        double vy = rotation.inverseRotateY(dvx, dvy) - omega * position.x;
        double dax = acceleration.x - target.acceleration.x;
        double day = acceleration.y - target.acceleration.y;
        double ax = rotation.inverseRotateX(dax, day) + 2 * omega * vy + alpha * position.y + omega * omega * position.x;
        double ay = rotation.inverseRotateY(dax, day) - 2 * omega * vx - alpha * position.x + omega * omega * position.y;
        SpatialTransform.write(velocity, vx, vy);
        SpatialTransform.write(acceleration, ax, ay);
        angularVelocity -= omega;
        angularAcceleration -= alpha;
    }
}
