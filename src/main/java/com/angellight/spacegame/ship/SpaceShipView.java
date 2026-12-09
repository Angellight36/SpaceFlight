package com.angellight.spacegame.ship;

import com.angellight.spacegame.math.Angle2D;
import com.angellight.spacegame.math.Vec2;

/** Supplies ship state to controls without exposing mutable physical components. */
public interface SpaceShipView {
    /** {@return an independent snapshot of the current orientation} */
    Angle2D getHeading();
    /** {@return an independent snapshot of the current world position in meters} */
    Vec2 getPositionView();
}
