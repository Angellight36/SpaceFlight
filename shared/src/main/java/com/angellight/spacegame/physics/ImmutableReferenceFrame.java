package com.angellight.spacegame.physics;

import java.util.List;

import com.angellight.spacegame.ID;
import com.angellight.spacegame.Identification;
import com.angellight.spacegame.math.Angle2D;
import com.angellight.spacegame.math.Vec2;

/** Read-only origin state expressed relative to an immediate parent frame. */
public interface ImmutableReferenceFrame extends Identification {
    /** Supplies this frame's topology storage for the frame lifecycle operations. */
    FrameHierarchy getFrameHierarchy();

    /** {@return the immediate parent's ID, or null when this frame is a root} */
    default ID getParentID() {
        return getFrameHierarchy().parentID();
    }

    /**
     * Returns child IDs in a read-only list. An empty list returned before the first child is added
     * stays empty. Read again after editing the hierarchy.
     */
    default List<ID> getChildIDs() {
        return getFrameHierarchy().childIDs();
    }

    /** {@return the number of parent links to the root, which has depth zero} */
    default int getDepth() {
        return getFrameHierarchy().depth();
    }

    /** {@return a fresh position snapshot in parent axes and meters} */
    Vec2 getPosition();

    /** Writes the origin position in parent axes into caller-owned storage. */
    default void getPosition(Vec2 output) {
        Vec2 value = getPosition();
        output.x = value.x;
        output.y = value.y;
    }

    /** {@return an independent orientation snapshot relative to the parent axes} */
    Angle2D getOrientation();

    /** Writes the parent-relative orientation into caller-owned storage. */
    default void getOrientation(Angle2D output) {
        output.setHeading(getOrientation());
    }

    /** {@return velocity relative to the parent, in m/s} */
    default Vec2 getVelocity() {
        return new Vec2(0, 0);
    }

    /** Writes velocity relative to the parent into caller-owned storage. */
    default void getVelocity(Vec2 output) {
        Vec2 value = getVelocity();
        output.x = value.x;
        output.y = value.y;
    }

    /** {@return acceleration relative to the parent, in m/s²} */
    default Vec2 getAcceleration() {
        return new Vec2(0, 0);
    }

    /** Writes acceleration relative to the parent into caller-owned storage. */
    default void getAcceleration(Vec2 output) {
        Vec2 value = getAcceleration();
        output.x = value.x;
        output.y = value.y;
    }

    /** {@return angular velocity relative to the parent, in rad/s} */
    default double getAngularVelocity() {
        return 0;
    }

    /** {@return angular acceleration relative to the parent, in rad/s²} */
    default double getAngularAcceleration() {
        return 0;
    }
}
