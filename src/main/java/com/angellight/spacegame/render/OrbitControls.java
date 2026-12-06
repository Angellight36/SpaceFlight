package com.angellight.spacegame.render;

import java.util.Objects;
import com.angellight.engine.input.KeyboardKey;
import com.angellight.engine.input.KeyboardState;

/** Toggles prediction once per O press. */
public final class OrbitControls {
    private final OrbitOverlay overlay;
    private boolean wasDown;

    public OrbitControls(OrbitOverlay overlay) {
        this.overlay = Objects.requireNonNull(overlay, "overlay");
    }

    /** Applies the orbit visibility key without modifying the input state. */
    public void update(KeyboardState keyboard) {
        boolean down = keyboard.isDown(KeyboardKey.O);
        if (down && !wasDown) {
            overlay.toggle();
        }
        wasDown = down;
    }
}
