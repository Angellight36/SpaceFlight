package com.angellight.spacegame.physics;

import com.angellight.spacegame.math.Quaternion;
import com.angellight.spacegame.math.Vec3;

/** Instantaneous source-to-target pose. Resolve again after either frame changes. */
public final class SpatialTransform extends TransformAccumulator<SpatialTransform> {
    final Vec3 translation = new Vec3(0, 0, 0);
    final Quaternion rotation = new Quaternion();
    private final Quaternion inverse = new Quaternion();

    public void getTranslation(Vec3 output) { output.set(translation); }
    public void getRotation(Quaternion output) { output.set(rotation); }

    /** Applies the pose; input and output may share storage. */
    public void transformPosition(Vec3 point, Vec3 output) {
        rotation.rotate(point, output);
        output.set(output.x + translation.x, output.y + translation.y, output.z + translation.z);
    }

    public void transformDirection(Vec3 direction, Vec3 output) { rotation.rotate(direction, output); }
    public void inverseTransformDirection(Vec3 direction, Vec3 output) { rotation.inverseRotate(direction, output); }

    public void transformOrientation(Quaternion orientation, Quaternion output) {
        Quaternion.multiply(rotation, orientation, output);
    }

    @Override SpatialTransform emptyTransform() { return new SpatialTransform(); }

    @Override void setIdentity() {
        translation.set(0, 0, 0);
        rotation.set(0, 0, 0, 1);
    }

    @Override void readLink(ImmutableReferenceFrame frame) {
        frame.getPosition(translation);
        frame.getOrientation(rotation);
    }

    @Override void prepend(SpatialTransform parent) {
        parent.transformPosition(translation, translation);
        Quaternion.multiply(parent.rotation, rotation, rotation);
    }

    @Override void expressIn(SpatialTransform target) {
        translation.set(translation.x - target.translation.x, translation.y - target.translation.y, translation.z - target.translation.z);
        target.rotation.inverseRotate(translation, translation);
        target.rotation.inverse(inverse);
        Quaternion.multiply(inverse, rotation, rotation);
    }
}
