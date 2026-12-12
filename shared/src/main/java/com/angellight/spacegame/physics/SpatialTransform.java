package com.angellight.spacegame.physics;

import com.angellight.spacegame.math.Angle2D;
import com.angellight.spacegame.math.Vec2;

/**
 * A rotation and translation from source coordinates to target coordinates at one instant.
 * The result can be applied repeatedly, then resolved again into the same caller-owned object.
 * Resolve again whenever either frame or its ancestors change state. Instances are mutable and thread-confined.
 */
public final class SpatialTransform extends TransformAccumulator<SpatialTransform> {
    final Vec2 translation = new Vec2(0, 0);
    final Angle2D rotation = new Angle2D();

    /** Writes the source origin in target coordinates. */
    public void getTranslation(Vec2 output) {
        write(output, translation.x, translation.y);
    }

    /** Writes the orientation of the source axes relative to the target axes. */
    public void getRotation(Angle2D output) {
        output.setHeading(rotation);
    }

    /** Applies rotation and translation. The input and output may be the same vector. */
    public void transformPosition(Vec2 point, Vec2 output) {
        double x = translation.x + rotation.rotateX(point.x, point.y);
        double y = translation.y + rotation.rotateY(point.x, point.y);
        write(output, x, y);
    }

    /** Applies rotation to a source direction. The input and output may be the same vector. */
    public void transformDirection(Vec2 direction, Vec2 output) {
        double x = rotation.rotateX(direction.x, direction.y);
        double y = rotation.rotateY(direction.x, direction.y);
        write(output, x, y);
    }

    /** Rotates a direction from target axes back into source axes. */
    public void inverseTransformDirection(Vec2 direction, Vec2 output) {
        double x = rotation.inverseRotateX(direction.x, direction.y);
        double y = rotation.inverseRotateY(direction.x, direction.y);
        write(output, x, y);
    }

    /** Writes the supplied orientation in target axes. The input and output may be the same angle. */
    public void transformOrientation(Angle2D orientation, Angle2D output) {
        output.setHeading(orientation);
        output.addHeading(rotation);
    }

    @Override
    SpatialTransform emptyTransform() {
        return new SpatialTransform();
    }

    @Override
    void setIdentity() {
        write(translation, 0, 0);
        rotation.setHeading(1, 0);
    }

    @Override
    void readLink(ImmutableReferenceFrame frame) {
        frame.getPosition(translation);
        frame.getOrientation(rotation);
    }

    @Override
    void prepend(SpatialTransform parent) {
        parent.transformPosition(translation, translation);
        rotation.addHeading(parent.rotation);
    }

    @Override
    void expressIn(SpatialTransform target) {
        // Subtract while both origins still use the common ancestor's axes.
        double dx = translation.x - target.translation.x;
        double dy = translation.y - target.translation.y;
        write(translation, target.rotation.inverseRotateX(dx, dy), target.rotation.inverseRotateY(dx, dy));
        rotation.addHeading(target.rotation.getCos(), -target.rotation.getSin());
    }

    static void write(Vec2 output, double x, double y) {
        if (!Double.isFinite(x) || !Double.isFinite(y)) {
            throw new IllegalArgumentException("Transformed coordinates must be finite");
        }
        output.x = x;
        output.y = y;
    }
}
