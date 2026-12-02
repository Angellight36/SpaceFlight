package com.angellight.spacegame.render;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;

import org.junit.jupiter.api.Test;

import com.angellight.engine.AlwaysRun;
import com.angellight.engine.RunCondition;
import com.angellight.engine.SimulationLoop;
import com.angellight.engine.input.KeyboardKey;
import com.angellight.engine.input.KeyboardState;
import com.angellight.engine.input.MouseButton;
import com.angellight.engine.input.MouseInput;

/** Checks one toggle per press and unchanged forwarding through the presentation wrapper. */
class GridControlsTest {
    @Test
    void heldWTogglesOnceAndKeepsSimulationInputAndRunConditionUnchanged() {
        WorldGrid grid = new WorldGrid();
        RecordingSimulation simulation = new RecordingSimulation();
        GridControls controls = new GridControls(grid, simulation);
        KeyboardState keyboard = new KeyboardState();
        MouseInput mouse = new MouseInput(true, 1e12, -1e12, Set.of(MouseButton.PRIMARY), -0.5);
        assertTrue(grid.isVisible());
        keyboard.setDown(KeyboardKey.W, true);
        controls.step(0.25, keyboard, mouse);
        controls.step(0.25, keyboard, mouse);
        assertFalse(grid.isVisible());
        keyboard.setDown(KeyboardKey.W, false);
        controls.step(0.25, keyboard, mouse);
        keyboard.setDown(KeyboardKey.W, true);
        controls.step(0.25, keyboard, mouse);
        assertTrue(grid.isVisible());
        assertEquals(4, simulation.steps);
        assertEquals(0.25, simulation.seconds);
        assertSame(keyboard, simulation.keyboard);
        assertSame(mouse, simulation.mouse);
        assertTrue(keyboard.isDown(KeyboardKey.W));
        assertSame(simulation.condition, controls.getRunCondition());
    }

    private static final class RecordingSimulation implements SimulationLoop {
        private final RunCondition condition = new AlwaysRun();
        private int steps;
        private double seconds;
        private KeyboardState keyboard;
        private MouseInput mouse;

        @Override
        public void step(double secondsPerStep, KeyboardState keyboard, MouseInput mouse) {
            steps++;
            seconds = secondsPerStep;
            this.keyboard = keyboard;
            this.mouse = mouse;
        }

        @Override
        public RunCondition getRunCondition() { return condition; }
    }
}
