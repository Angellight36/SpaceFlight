package com.angellight.spacegame.client.render;

import java.util.Objects;
import com.angellight.engine.input.KeyboardKey;
import com.angellight.engine.input.KeyboardState;

/** Toggles prediction once per O press. */
public final class OrbitControls {
    private final OrbitOverlay overlay;
    private boolean wasDown;

    /**
     * Binds the orbit toggle to a specific orbit overlay.
     *
     * @param overlay orbit overlay whose visibility is controlled
     */
    public OrbitControls(OrbitOverlay overlay) {
        this.overlay = Objects.requireNonNull(overlay, "overlay");
    }

    /**
     * Applies the orbit visibility key without modifying the input state.
     *
     * @param keyboard current keyboard state sampled for the display toggle
     */
    public void update(KeyboardState keyboard) {
        boolean down = keyboard.isDown(KeyboardKey.O);
        if (down && !wasDown) {
            overlay.toggle();
        }
        wasDown = down;
    }
}
