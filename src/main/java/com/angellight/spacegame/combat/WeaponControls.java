package com.angellight.spacegame.combat;

import com.angellight.engine.input.KeyboardKey;
import com.angellight.engine.input.KeyboardState;

/** Converts the configured fire key's press edge into one weapon request. */
public final class WeaponControls {
    private boolean fireWasDown;

    /** Returns true only on the transition from released to held. */
    public boolean collectFireRequest(KeyboardState keyboard) {
        boolean down = keyboard.isDown(KeyboardKey.F);
        boolean pressed = down && !fireWasDown;
        fireWasDown = down;
        return pressed;
    }
}
