package com.angellight.spacegame.ship;

import com.angellight.spacegame.math.Quaternion;
import com.angellight.spacegame.math.Vec3;

/** Supplies ship state to controls without exposing mutable physical components. */
public interface SpaceShipView {
    /** {@return an independent snapshot of the current orientation} */
    Quaternion getOrientation();
    /** {@return an independent snapshot of the current world position in meters} */
    Vec3 getPositionView();
}
