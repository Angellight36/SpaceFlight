package com.angellight.spacegame.client.input;

import com.angellight.spacegame.ship.SpaceShipIntent;
import com.angellight.spacegame.ship.SpaceShipView;

import com.angellight.engine.input.KeyboardState;

/** Translates device input into ship intent without updating the world. */
public interface SpaceShipControls {
    /**
     * Combines keyboard input and any previously routed mouse interaction into one intent.
     *
     * @param keyboard held-key state sampled for the current client update
     * @param currentShip read-only position and orientation of the assigned ship
     * @return requested forward power and steering, or {@link SpaceShipIntent#NONE} for idle controls
     */
    SpaceShipIntent collectIntent(KeyboardState keyboard, SpaceShipView currentShip);

    /**
     * Lets the controls choose a simulation-time multiplier. The default keeps normal time.
     *
     * @param keyboard held-key state sampled for time-rate controls
     * @return finite, nonnegative ratio of simulation time to wall-clock time, with zero requesting a pause
     */
    default float collectTimeAcceleration(KeyboardState keyboard) {
        return 1;
    }
    
}
