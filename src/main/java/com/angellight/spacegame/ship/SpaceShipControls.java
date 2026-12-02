package com.angellight.spacegame.ship;

import com.angellight.engine.input.KeyboardState;
import com.angellight.engine.input.MouseInput;

/** Translates device input into ship intent without updating the world. */
public interface SpaceShipControls {
    /** Returns this step's requested actions without retaining the live keyboard state. */
    SpaceShipIntent collectIntent(KeyboardState keyboard, MouseInput mouse, SpaceShipView currentShip);

    /** Returns a nonnegative simulation-time multiplier; 0 pauses physics and 1 preserves normal time. */
    default float collectTimeAcceleration(KeyboardState keyboard) {
        return 1;
    }
    
}
