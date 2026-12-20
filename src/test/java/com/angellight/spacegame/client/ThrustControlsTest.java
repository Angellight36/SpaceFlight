package com.angellight.spacegame.client;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;

import org.junit.jupiter.api.Test;

import com.angellight.engine.input.KeyboardKey;
import com.angellight.engine.input.KeyboardState;
import com.angellight.spacegame.client.input.ThrustControls;

class ThrustControlsTest {
    @Test
    void keysCombineTranslationAndBalancedRotationPairs() {
        ThrustControls controls = new ThrustControls();
        KeyboardState keys = new KeyboardState();
        keys.setDown(KeyboardKey.D, true);
        keys.setDown(KeyboardKey.S, true);
        keys.setDown(KeyboardKey.E, true);
        keys.setDown(KeyboardKey.I, true);
        keys.setDown(KeyboardKey.L, true);
        keys.setDown(KeyboardKey.U, true);
        assertArrayEquals(new double[] {1,-1,1,1,-1,-1,1,1,-1}, controls.read(keys));
        keys.setDown(KeyboardKey.CONTROL, true);
        assertArrayEquals(new double[9], controls.read(keys));
    }
}
