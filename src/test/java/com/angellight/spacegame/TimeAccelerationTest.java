package com.angellight.spacegame;

import com.angellight.spacegame.client.ui.UIRegistry;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.fail;
import java.util.Set;
import org.junit.jupiter.api.Test;
import com.angellight.engine.input.KeyboardKey;
import com.angellight.engine.input.KeyboardState;
import com.angellight.engine.input.MouseInput;
import com.angellight.spacegame.client.camera.Camera;
import com.angellight.spacegame.math.Vec2;
import com.angellight.spacegame.client.render.RenderableRegistry;
import com.angellight.spacegame.client.input.SpaceShipControls;
import com.angellight.spacegame.ship.SpaceShipIntent;
import com.angellight.spacegame.ship.SpaceShipView;
import com.angellight.spacegame.client.input.PlayerControls;
import com.angellight.spacegame.world.SimulationEnvironment;

/** Protects scaled simulation time, real-time camera input, safe pause/resume and validation of custom control rates. */
class TimeAccelerationTest {
    private static final MouseInput NO_MOUSE = new MouseInput(false, 0, 0, Set.of());

    @Test
    void realBracketControlsPauseAndResumeWithoutRepeatingWhileHeld() {
        GameLoop loop = new GameLoop(new GameStateProvider(GameInitializer.create(SimulationEnvironment.EMPTY_SPACE)), 1, new RenderableRegistry(), new UIRegistry(), new PlayerControls(), GameLoop.PHYSICS_SUBSTEPS);
        loop.getPlayer().physicalBody.setVelocity(1, 0);
        KeyboardState keyboard = new KeyboardState();
        keyboard.setDown(KeyboardKey.CLOSE_BRACKET, true);
        loop.step(1, keyboard, NO_MOUSE);
        assertEquals(0, loop.getTimeAcceleration());
        assertEquals(0, loop.getPlayer().physicalBody.getPosition().x);
        keyboard.setDown(KeyboardKey.CLOSE_BRACKET, false);
        loop.step(1, keyboard, NO_MOUSE);
        assertEquals(0, loop.getPlayer().physicalBody.getPosition().x);
        keyboard.setDown(KeyboardKey.OPEN_BRACKET, true);
        loop.step(0.5, keyboard, NO_MOUSE);
        loop.step(0.5, keyboard, NO_MOUSE);
        assertEquals(1, loop.getTimeAcceleration());
        assertEquals(1, loop.getPlayer().physicalBody.getPosition().x, 1e-10);
    }

    @Test
    void doubledRateScalesLinearAndAngularMotionWhileCameraUsesRealTime() {
        RateControls normalControls = new RateControls(1);
        RateControls fastControls = new RateControls(2);
        RenderableRegistry visuals = new RenderableRegistry();
        GameLoop normal = loop(normalControls, new RenderableRegistry());
        GameLoop fast = loop(fastControls, visuals);
        normal.step(0.5, new KeyboardState(), NO_MOUSE);
        KeyboardState keyboard = new KeyboardState();
        keyboard.setDown(KeyboardKey.RIGHT, true);
        Camera camera = fast.getCamera();
        fast.step(0.25, keyboard, NO_MOUSE);
        assertEquals(normal.getPlayer().physicalBody.getPosition().y, fast.getPlayer().physicalBody.getPosition().y);
        assertEquals(normal.getPlayer().physicalBody.getVelocity().y, fast.getPlayer().physicalBody.getVelocity().y);
        assertEquals(normal.getPlayer().physicalBody.getAngularVelocity(), fast.getPlayer().physicalBody.getAngularVelocity());
        assertEquals(normal.getPlayer().physicalBody.getHeadingRef().getTheta(), fast.getPlayer().physicalBody.getHeadingRef().getTheta());
        assertEquals(400 * 0.25 / 64, camera.getX());
        assertEquals(1, fastControls.intentSamples);
        assertEquals(1, fastControls.timeSamples);
        assertEquals(2, fast.getTimeAcceleration());
    }

    @Test
    void pausedPhysicsRetainsMomentumAndCanResumeThroughFreshControlSamples() {
        RateControls controls = new RateControls(0);
        GameLoop loop = loop(controls, new RenderableRegistry());
        var body = loop.getPlayer().physicalBody;
        body.setVelocity(2, -1);
        body.setAngularVelocity(0.25);
        loop.step(1, new KeyboardState(), NO_MOUSE);
        assertEquals(0, body.getPosition().x);
        assertEquals(0, body.getPosition().y);
        assertEquals(2, body.getVelocity().x);
        assertEquals(-1, body.getVelocity().y);
        assertEquals(0.25, body.getAngularVelocity());
        assertEquals(0, body.getHeadingRef().getTheta());
        assertEquals(0, body.getAccumulatedForce().y);
        controls.rate = 1;
        loop.step(1, new KeyboardState(), NO_MOUSE);
        org.junit.jupiter.api.Assertions.assertTrue(body.getPosition().x > 2);
        org.junit.jupiter.api.Assertions.assertTrue(body.getVelocity().y > -1);
        org.junit.jupiter.api.Assertions.assertTrue(body.getHeading().getTheta() > 0);
        assertEquals(2, controls.timeSamples);
        assertEquals(1, loop.getTimeAcceleration());
    }

    @Test
    void invalidCustomRatesAreRejectedBeforePhysicsStateIsChanged() {
        for (float rate : new float[] {-1, Float.NaN, Float.POSITIVE_INFINITY}) {
            GameLoop loop = loop(new RateControls(rate), new RenderableRegistry());
            try {
                loop.step(1, new KeyboardState(), NO_MOUSE);
                fail("Invalid simulation time must be rejected");
            } catch (IllegalArgumentException expected) {
                assertEquals(0, loop.getPlayer().physicalBody.getVelocity().y);
                assertEquals(0, loop.getPlayer().physicalBody.getAccumulatedForce().y);
            }
        }
    }

    private static GameLoop loop(RateControls controls, RenderableRegistry visuals) {
        return new GameLoop(new GameStateProvider(GameInitializer.create(SimulationEnvironment.EMPTY_SPACE)), 1, visuals, new UIRegistry(), controls, GameLoop.PHYSICS_SUBSTEPS);
    }

    private static final class RateControls implements SpaceShipControls {
        private float rate;
        private int intentSamples;
        private int timeSamples;
        private RateControls(float rate) { this.rate = rate; }
        @Override
        public SpaceShipIntent collectIntent(KeyboardState keyboard, SpaceShipView ship) {
            intentSamples++;
            return new SpaceShipIntent(0.1, 0.5);
        }
        @Override
        public float collectTimeAcceleration(KeyboardState keyboard) {
            timeSamples++;
            return rate;
        }
    }
}
