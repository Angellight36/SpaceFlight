package com.angellight.spacegame.combat;

import com.angellight.spacegame.client.input.WeaponControls;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import com.angellight.engine.input.KeyboardKey;
import com.angellight.engine.input.KeyboardState;

class WeaponControlsTest {
    @Test
    void fireBindingProducesOneRequestPerPressAndClearsOnRelease() {
        WeaponControls controls = new WeaponControls();
        KeyboardState keyboard = new KeyboardState();
        assertFalse(controls.collectFireRequest(keyboard));
        keyboard.setDown(KeyboardKey.F, true);
        assertTrue(controls.collectFireRequest(keyboard));
        assertFalse(controls.collectFireRequest(keyboard));
        keyboard.setDown(KeyboardKey.F, false);
        assertFalse(controls.collectFireRequest(keyboard));
        keyboard.setDown(KeyboardKey.F, true);
        assertTrue(controls.collectFireRequest(keyboard));
    }
}
