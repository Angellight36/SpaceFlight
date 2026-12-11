package com.angellight.spacegame;

import com.angellight.spacegame.client.ui.UIRegistry;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;

import org.junit.jupiter.api.Test;

import com.angellight.engine.SimulationLoop;
import com.angellight.engine.input.KeyboardKey;
import com.angellight.engine.input.KeyboardState;
import com.angellight.engine.input.MouseButton;
import com.angellight.engine.input.MouseInput;
import com.angellight.spacegame.math.Vec2;
import com.angellight.spacegame.client.render.RenderableRegistry;
import com.angellight.spacegame.client.input.PlayerControls;
import com.angellight.spacegame.client.input.SpaceShipControls;
import com.angellight.spacegame.ship.SpaceShipIntent;
import com.angellight.spacegame.ship.SpaceShipView;
import com.angellight.spacegame.client.ui.InteractiveUIComponent;
import com.angellight.spacegame.client.ui.Button;
import com.angellight.spacegame.client.ui.MousePosition;
import com.angellight.spacegame.world.SimulationEnvironment;

class GameLoopControlsTest {
    @Test
    void engineStepAppliesPresentationInputBeforePlayerIntentAndPublishesAfterSimulation() {
        GameState state = GameInitializer.create(SimulationEnvironment.EMPTY_SPACE);
        ObservingControls controls = new ObservingControls();
        GameLoop loop = new GameLoop(new GameStateProvider(state), 1, new RenderableRegistry(), new UIRegistry(), controls, 10);
        controls.loop = loop;
        assertSame(loop.getPlayer().renderable, loop.getCamera().getFollowTarget());

        KeyboardState keyboard = new KeyboardState();
        keyboard.setDown(KeyboardKey.W, true);
        keyboard.setDown(KeyboardKey.O, true);
        keyboard.setDown(KeyboardKey.RIGHT, true);
        MouseInput mouse = new MouseInput(false, 0, 0, Set.of(), -1);
        controls.keyboard = keyboard;

        SimulationLoop engineLoop = loop;
        engineLoop.step(0.25, keyboard, mouse);

        assertEquals(2, controls.phase);
        assertEquals(0.5, state.getSimulationSeconds());
        assertEquals(0.5, loop.getPlayer().physicalBody.getVelocityRef().x, 1e-12);
        assertEquals(1, loop.getPlayerSnapshot().context().update());
        assertEquals(0.5, loop.getPlayerSnapshot().context().simulationSeconds());
        assertEquals(2, loop.getPlayerSnapshot().context().timeAcceleration());
        assertEquals(loop.getPlayer().physicalBody.getPositionRef().x, loop.getPlayerSnapshot().physics().position().x());
    }

    @Test
    void pausedTickStillUpdatesPresentationControlsWithoutAdvancingPhysics() {
        GameState state = GameInitializer.create(SimulationEnvironment.EMPTY_SPACE);
        GameLoop loop = new GameLoop(new GameStateProvider(state), 1, new RenderableRegistry(), new UIRegistry(), new PausedControls(), 10);
        KeyboardState keyboard = new KeyboardState();
        keyboard.setDown(KeyboardKey.W, true);
        keyboard.setDown(KeyboardKey.O, true);
        keyboard.setDown(KeyboardKey.RIGHT, true);
        MouseInput mouse = new MouseInput(false, 0, 0, Set.of());

        loop.step(0.5, keyboard, mouse);
        loop.step(0.5, keyboard, mouse);

        assertFalse(loop.getGrid().isVisible());
        assertFalse(loop.getOrbitOverlay().isVisible());
        assertEquals(400d / 64, loop.getCamera().getX(), 1e-12);
        assertEquals(0, state.getSimulationSeconds());
        assertEquals(0, loop.getPlayer().physicalBody.getPositionRef().x);
        assertEquals(2, loop.getPlayerSnapshot().context().update());
        assertEquals(0, loop.getPlayerSnapshot().context().simulationSeconds());
    }

    @Test
    void routedPanelAndThrustDragsKeepTheirOwnersAndKeyboardControlsStillRun() {
        GameState state = GameInitializer.create(SimulationEnvironment.EMPTY_SPACE);
        UIRegistry ui = new UIRegistry();
        PlayerControls controls = new PlayerControls();
        GameLoop loop = new GameLoop(new GameStateProvider(state), 1, new RenderableRegistry(), ui, controls, 10);
        TestPanel panel = new TestPanel();
        ui.register(panel);
        KeyboardState keyboard = new KeyboardState();
        keyboard.setDown(KeyboardKey.W, true);
        keyboard.setDown(KeyboardKey.O, true);
        keyboard.setDown(KeyboardKey.RIGHT, true);
        keyboard.setDown(KeyboardKey.OPEN_BRACKET, true);

        loop.step(0.1, keyboard, pointer(300, -1, MouseButton.PRIMARY));
        loop.step(0.1, keyboard, pointer(100, 0, MouseButton.PRIMARY));
        assertEquals(1, panel.presses);
        assertEquals(-1, panel.wheel);
        assertEquals(100, panel.lastDragX);
        assertEquals(0, loop.getPlayerThrust().x);
        assertEquals(64, loop.getCamera().getWorldScale().getPixelsPerWorldUnit());
        assertEquals(80d / 64, loop.getCamera().getX(), 1e-12);
        assertEquals(2, loop.getTimeAcceleration());
        assertFalse(loop.getGrid().isVisible());
        assertFalse(loop.getOrbitOverlay().isVisible());

        loop.step(0.1, keyboard, pointer(100, 0));
        assertEquals(1, panel.releases);
        loop.step(0.1, keyboard, pointer(100, -1, MouseButton.PRIMARY));
        loop.step(0.1, keyboard, pointer(300, 0, MouseButton.PRIMARY));
        assertEquals(64 * 1.2, loop.getCamera().getWorldScale().getPixelsPerWorldUnit(), 1e-12);
        assertEquals(PlayerControls.MAX_THRUST_NEWTONS, loop.getPlayerThrust().x);
        assertEquals(1, panel.presses);
        double velocity = loop.getPlayer().physicalBody.getVelocity().x;
        assertTrue(velocity > 0);

        ui.unregister(controls);
        ui.register(controls);
        loop.step(0.1, keyboard, pointer(300, 0, MouseButton.PRIMARY));
        assertEquals(0, loop.getPlayerThrust().x);
        assertEquals(velocity, loop.getPlayer().physicalBody.getVelocity().x);
        assertEquals(1, panel.presses);
        loop.step(0.1, keyboard, pointer(300, 0));
        loop.step(0.1, keyboard, pointer(100, 0, MouseButton.PRIMARY));
        loop.step(0.1, keyboard, pointer(200, 0, MouseButton.PRIMARY));
        assertEquals(PlayerControls.MAX_THRUST_NEWTONS / 2, loop.getPlayerThrust().x);
        loop.step(0.1, keyboard, pointer(200, 0));
        assertEquals(0, loop.getPlayerThrust().x);
    }

    @Test
    void buttonKeepsItsPreviousStateAcrossPressHoldReleaseAndRepress() {
        GameState state = GameInitializer.create(SimulationEnvironment.EMPTY_SPACE);
        UIRegistry ui = new UIRegistry();
        GameLoop loop = new GameLoop(new GameStateProvider(state), 1, new RenderableRegistry(), ui, new PausedControls(), 1);
        Button button = new Button(20, 30, 40, 20, true);
        ui.register(button);
        KeyboardState keyboard = new KeyboardState();
        MouseInput down = new MouseInput(true, 0, 0, 40, 40, Set.of(MouseButton.PRIMARY));
        MouseInput up = new MouseInput(true, 0, 0, 40, 40, Set.of());
        assertFalse(button.buttonIsActive());
        assertFalse(button.buttonWasActive());

        loop.step(0.1, keyboard, down);
        assertTrue(button.buttonIsActive() && !button.buttonWasActive());
        assertFalse(button.buttonWasActive());

        loop.step(0.1, keyboard, down);
        assertTrue(button.buttonIsActive());
        assertTrue(button.buttonWasActive());

        loop.step(0.1, keyboard, up);
        assertFalse(button.buttonIsActive());
        assertTrue(button.buttonWasActive());
        assertTrue(button.buttonWasActive());

        loop.step(0.1, keyboard, down);
        assertTrue(button.buttonIsActive() && !button.buttonWasActive());
    }

    private static MouseInput pointer(double x, double wheel, MouseButton... buttons) {
        return new MouseInput(true, 0, 0, x, 100, Set.of(buttons), wheel);
    }

    private static final class TestPanel implements InteractiveUIComponent {
        private int presses;
        private int releases;
        private double lastDragX;
        private double wheel;

        @Override public boolean hitScreen(double x, double y) { return x >= 250; }
        @Override public boolean acceptsWheel() { return true; }
        @Override public void mousePressed(MouseButton button, MousePosition position) { presses++; }
        @Override public void mouseDragged(MouseButton button, MousePosition position) { lastDragX = position.screenX(); }
        @Override public void mouseReleased(MouseButton button) { releases++; }
        @Override public void mouseScrolled(MousePosition position, double rotation) { wheel += rotation; }
    }

    private static final class ObservingControls implements SpaceShipControls {
        private GameLoop loop;
        private KeyboardState keyboard;
        private int phase;

        @Override
        public SpaceShipIntent collectIntent(KeyboardState keyboard, SpaceShipView ship) {
            assertEquals(0, phase++);
            assertSame(this.keyboard, keyboard);
            assertFalse(loop.getGrid().isVisible());
            assertFalse(loop.getOrbitOverlay().isVisible());
            assertFalse(loop.getCamera().isFollowing());
            assertEquals(64 * 1.2, loop.getCamera().getWorldScale().getPixelsPerWorldUnit(), 1e-12);
            assertEquals(100 / (64 * 1.2), loop.getCamera().getX(), 1e-12);
            assertEquals(0, loop.getState().getSimulationSeconds());
            assertEquals(0, loop.getPlayerSnapshot().context().update());
            return new SpaceShipIntent(0.2, 0);
        }

        @Override
        public float collectTimeAcceleration(KeyboardState keyboard) {
            assertEquals(1, phase++);
            assertSame(this.keyboard, keyboard);
            assertEquals(0, loop.getState().getSimulationSeconds());
            assertTrue(keyboard.isDown(KeyboardKey.W));
            return 2;
        }
    }

    private static final class PausedControls implements SpaceShipControls {
        @Override
        public SpaceShipIntent collectIntent(KeyboardState keyboard, SpaceShipView ship) {
            return SpaceShipIntent.NONE;
        }

        @Override
        public float collectTimeAcceleration(KeyboardState keyboard) {
            return 0;
        }
    }
}
