package com.angellight.spacegame.physics;

import java.util.List;

import com.angellight.spacegame.ID;
import com.angellight.spacegame.Identification;
import com.angellight.spacegame.math.Quaternion;
import com.angellight.spacegame.math.Vec3;

/** Read-only pose and motion relative to an immediate parent frame. */
public interface ImmutableReferenceFrame extends Identification {
    FrameHierarchy getFrameHierarchy();
    default ID getParentID() { return getFrameHierarchy().parentID(); }
    default List<ID> getChildIDs() { return getFrameHierarchy().childIDs(); }
    default int getDepth() { return getFrameHierarchy().depth(); }

    Vec3 getPosition();
    Quaternion getOrientation();

    default Vec3 getVelocity() { return new Vec3(0, 0, 0); }
    default Vec3 getAcceleration() { return new Vec3(0, 0, 0); }

    /** Angular motion is expressed in parent axes. */
    default Vec3 getAngularVelocity() { return new Vec3(0, 0, 0); }
    default Vec3 getAngularAcceleration() { return new Vec3(0, 0, 0); }

    default void getPosition(Vec3 output) { output.set(getPosition()); }
    default void getOrientation(Quaternion output) { output.set(getOrientation()); }
    default void getVelocity(Vec3 output) { output.set(getVelocity()); }
    default void getAcceleration(Vec3 output) { output.set(getAcceleration()); }
    default void getAngularVelocity(Vec3 output) { output.set(getAngularVelocity()); }
    default void getAngularAcceleration(Vec3 output) { output.set(getAngularAcceleration()); }
}
