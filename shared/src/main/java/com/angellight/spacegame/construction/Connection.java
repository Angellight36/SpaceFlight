package com.angellight.spacegame.construction;

import com.angellight.spacegame.ID;
import com.angellight.spacegame.Identification;
import com.angellight.spacegame.math.Vec3;

/** Describes one rigid positional attachment between construction components without constraining relative orientation. */
public interface Connection extends Identification {
    /** Maximum accepted attachment-point separation when a connection becomes physically active, in meters. */
    double ACTIVATION_TOLERANCE_METERS = 1e-8;

    ID getFirstComponentID();

    ID getSecondComponentID();

    /** {@return attachment position in the first component's local coordinates} */
    Vec3 getFirstAttachmentPoint();

    /** {@return attachment position in the second component's local coordinates} */
    Vec3 getSecondAttachmentPoint();

    /** {@return maximum force metadata for future structural failure calculations, in newtons} */
    double getMaximumForce();
}
