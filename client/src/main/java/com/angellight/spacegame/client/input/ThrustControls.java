package com.angellight.spacegame.client.input;

import com.angellight.engine.input.KeyboardKey;
import com.angellight.engine.input.KeyboardState;

/** Maps held flight keys to independent, nonnegative thruster settings. */
public final class ThrustControls {
    public Settings read(KeyboardState keyboard) {
        boolean enabled = !keyboard.isDown(KeyboardKey.SHIFT) && !keyboard.isDown(KeyboardKey.CONTROL);
        boolean forward = enabled && keyboard.isDown(KeyboardKey.W);
        return new Settings(forward || enabled && keyboard.isDown(KeyboardKey.D) ? 1 : 0, forward || enabled && keyboard.isDown(KeyboardKey.A) ? 1 : 0);
    }

    /** Requested left and right throttle fractions. */
    public record Settings(double left, double right) { }
}
