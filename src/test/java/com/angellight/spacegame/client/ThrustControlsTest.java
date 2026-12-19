package com.angellight.spacegame.client;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

import com.angellight.engine.input.KeyboardKey;
import com.angellight.engine.input.KeyboardState;
import com.angellight.spacegame.client.input.ThrustControls;

class ThrustControlsTest {
    @Test
    void keysCombineWithoutReverseThrust() {
        ThrustControls controls = new ThrustControls();
        KeyboardState keys = new KeyboardState();
        assertEquals(new ThrustControls.Settings(0, 0), controls.read(keys));
        keys.setDown(KeyboardKey.A, true);
        assertEquals(new ThrustControls.Settings(0, 1), controls.read(keys));
        keys.setDown(KeyboardKey.A, false);
        keys.setDown(KeyboardKey.D, true);
        assertEquals(new ThrustControls.Settings(1, 0), controls.read(keys));
        keys.setDown(KeyboardKey.W, true);
        assertEquals(new ThrustControls.Settings(1, 1), controls.read(keys));
        keys.setDown(KeyboardKey.SHIFT, true);
        assertEquals(new ThrustControls.Settings(0, 0), controls.read(keys));
    }
}
