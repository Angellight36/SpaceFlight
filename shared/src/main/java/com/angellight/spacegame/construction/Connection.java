package com.angellight.spacegame.construction;

import com.angellight.spacegame.ID;
import com.angellight.spacegame.Identification;
import com.angellight.spacegame.math.Vec2;

/**
 * Describes one point attachment between two construction components. One point permits relative rotation;
 * two distinct compatible points between rigid bodies can prevent it in 2D. These constraints are descriptive
 * only and are not enforced by simulation yet.
 */
public interface Connection extends Identification {
    ID getFirstComponentID();

    ID getSecondComponentID();

    /** {@return attachment position in the first component's local coordinates} */
    Vec2 getFirstAttachmentPoint();

    /** {@return attachment position in the second component's local coordinates} */
    Vec2 getSecondAttachmentPoint();

    /** {@return maximum force the connection is specified to carry, in newtons} */
    double getMaximumForce();

    /** {@return connection stiffness in newtons per meter} */
    double getStiffness();
}
