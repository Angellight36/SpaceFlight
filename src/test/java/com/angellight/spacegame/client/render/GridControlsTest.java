package com.angellight.spacegame.client.render;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;


import org.junit.jupiter.api.Test;

import com.angellight.engine.input.KeyboardKey;
import com.angellight.engine.input.KeyboardState;

/** Checks one grid visibility toggle per key press. */
class GridControlsTest {
    @Test
    void heldWTogglesOncePerPress() {
        WorldGrid grid = new WorldGrid();
        GridControls controls = new GridControls(grid);
        KeyboardState keyboard = new KeyboardState();
        assertTrue(grid.isVisible());
        keyboard.setDown(KeyboardKey.W, true);
        controls.update(keyboard);
        controls.update(keyboard);
        assertFalse(grid.isVisible());
        keyboard.setDown(KeyboardKey.W, false);
        controls.update(keyboard);
        keyboard.setDown(KeyboardKey.W, true);
        controls.update(keyboard);
        assertTrue(grid.isVisible());
        assertTrue(keyboard.isDown(KeyboardKey.W));
    }

}
