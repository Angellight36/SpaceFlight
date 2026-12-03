package com.angellight.spacegame.ship;

import com.angellight.engine.input.KeyboardState;

/** Translates device input into ship intent without updating the world. */
public interface SpaceShipControls {
    /**
     * Combines keyboard input and any previously routed mouse interaction into one intent.
     *
     * @param keyboard live held-key state for this step
     * @param currentShip view of the ship being controlled
     * @return requested intent for this step, possibly {@link SpaceShipIntent#NONE}
     */
    SpaceShipIntent collectIntent(KeyboardState keyboard, SpaceShipView currentShip);

    /**
     * Lets the controls choose a simulation-time multiplier. The default keeps normal time.
     *
     * @param keyboard live held-key state for this step
     * @return a finite, nonnegative multiplier, where zero pauses and one runs at normal time
     */
    default float collectTimeAcceleration(KeyboardState keyboard) {
        return 1;
    }
    
}
