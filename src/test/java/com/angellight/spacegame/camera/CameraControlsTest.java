package com.angellight.spacegame.camera;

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
import com.angellight.engine.render.transform.WorldScale;

import com.angellight.spacegame.render.RenderableRegistry;
import com.angellight.spacegame.world.BodyFactory;
import com.angellight.spacegame.world.CelestialBody;

/** Checks camera input edges, screen-consistent panning, and unchanged simulation forwarding. */
class CameraControlsTest {
    @Test
    void panUsesDisplayScaleAndOriginalStepWithoutChangingPhysicalState() {
        RenderableRegistry visuals = new RenderableRegistry();
        CelestialBody body = BodyFactory.planet().build();
        visuals.add(body.renderable, true);
        Camera camera = new Camera(visuals, new WorldScale(2));
        RecordingSimulation simulation = new RecordingSimulation();
        CameraControls controls = new CameraControls(camera, simulation);
        KeyboardState keyboard = new KeyboardState();
        keyboard.setDown(KeyboardKey.UP, true);
        keyboard.setDown(KeyboardKey.RIGHT, true);
        MouseInput mouse = new MouseInput(false, 0, 0, Set.of());
        controls.step(0.25, keyboard, mouse);
        double firstDistance = 100 / (2 * Math.sqrt(2));
        assertEquals(firstDistance, camera.getX(), 1e-9);
        assertEquals(firstDistance, camera.getY(), 1e-9);
        assertFalse(camera.isFollowing());
        camera.zoom(-1);
        controls.step(0.25, keyboard, mouse);
        assertEquals(firstDistance + 100 / (2.4 * Math.sqrt(2)), camera.getX(), 1e-9);
        assertEquals(0, body.physicalBody.getPosition().x);
        assertEquals(0, body.physicalBody.getPosition().y);
        assertEquals(2, simulation.steps);
        assertEquals(0.25, simulation.seconds);
        assertSame(keyboard, simulation.keyboard);
        assertSame(mouse, simulation.mouse);
        assertSame(simulation.condition, controls.getRunCondition());
    }

    @Test
    void heldToggleAndTargetKeysActOncePerPressWithoutConsumingMouseButtons() {
        RenderableRegistry visuals = new RenderableRegistry();
        CelestialBody first = BodyFactory.planet().build();
        CelestialBody second = BodyFactory.moon().position(1000, 0).build();
        visuals.add(first.renderable, true);
        visuals.add(second.renderable);
        Camera camera = new Camera(visuals, new WorldScale(2));
        CameraControls controls = new CameraControls(camera, new RecordingSimulation());
        KeyboardState keyboard = new KeyboardState();
        MouseInput empty = new MouseInput(false, 0, 0, Set.of());
        keyboard.setDown(KeyboardKey.SPACE, true);
        controls.step(0.01, keyboard, empty);
        controls.step(0.01, keyboard, empty);
        assertFalse(camera.isFollowing());
        keyboard.setDown(KeyboardKey.SPACE, false);
        controls.step(0.01, keyboard, empty);
        keyboard.setDown(KeyboardKey.SPACE, true);
        controls.step(0.01, keyboard, empty);
        assertTrue(camera.isFollowing());
        keyboard.setDown(KeyboardKey.SPACE, false);
        MouseInput next = new MouseInput(true, 0, 0, Set.of(MouseButton.PRIMARY, MouseButton.SECONDARY));
        controls.step(0.01, keyboard, next);
        assertSame(first.renderable, camera.getFollowTarget());
        keyboard.setDown(KeyboardKey.D, true);
        controls.step(0.01, keyboard, next);
        controls.step(0.01, keyboard, next);
        assertSame(second.renderable, camera.getFollowTarget());
        keyboard.setDown(KeyboardKey.D, false);
        controls.step(0.01, keyboard, empty);
        keyboard.setDown(KeyboardKey.A, true);
        controls.step(0.01, keyboard, new MouseInput(true, 0, 0, Set.of(MouseButton.SECONDARY), 0.5));
        assertSame(first.renderable, camera.getFollowTarget());
        assertEquals(2 * Math.pow(1.2, -0.5), camera.getWorldScale().getPixelsPerWorldUnit(), 1e-12);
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
