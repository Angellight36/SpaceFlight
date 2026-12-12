package com.angellight.spacegame.physics;

import com.angellight.spacegame.ID;
import com.angellight.spacegame.Identification;
import com.angellight.spacegame.math.Angle2D;
import com.angellight.spacegame.math.Vec2;

/** Read-only origin state expressed relative to an immediate parent frame. */
public interface ImmutableReferenceFrame extends Identification {
    /** {@return the immediate parent's ID, or null when this frame is a root} */
    ID getParentID();

    /** {@return a fresh position snapshot in parent axes and meters} */
    Vec2 getPosition();

    /** {@return an independent orientation snapshot relative to the parent axes} */
    Angle2D getOrientation();

    /** {@return velocity relative to the parent, in m/s} */
    default Vec2 getVelocity() {
        return new Vec2(0, 0);
    }

    /** {@return acceleration relative to the parent, in m/s²} */
    default Vec2 getAcceleration() {
        return new Vec2(0, 0);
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
