package com.angellight.spacegame.ship;

import com.angellight.spacegame.client.input.SpaceShipControls;
import com.angellight.spacegame.GameStateProvider;
import com.angellight.spacegame.client.ui.UIRegistry;
import com.angellight.spacegame.IDGenerator;

import com.angellight.spacegame.world.SimulationEnvironment;

import com.angellight.spacegame.GameInitializer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.Set;

import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;

import com.angellight.engine.input.KeyboardState;
import com.angellight.engine.input.MouseInput;
import com.angellight.engine.render.transform.WorldScale;
import com.angellight.engine.window.backend.swing.WorldView;
import com.angellight.spacegame.GameLoop;
import com.angellight.spacegame.client.camera.Camera;
import com.angellight.spacegame.math.Vec2;
import com.angellight.spacegame.math.Angle2D;
import com.angellight.spacegame.physics.PhysicalBody;
import com.angellight.spacegame.physics.PhysicsRegistry;
import com.angellight.spacegame.client.render.Frame;
import com.angellight.spacegame.client.render.RenderableRegistry;

/** Protects force-driven movement, substep input handling, and the visible prototype marker. */
class SpaceShipTest {
    private static final IDGenerator TEST_IDS = new IDGenerator();

    @Test
    void thrustAcceleratesThroughPhysicsAndReleaseLeavesTheShipCoasting() {
        PhysicsRegistry physics = new PhysicsRegistry(TEST_IDS);
        SpaceShip ship = new SpaceShip(physics.getIdentification(), physics, new RenderableRegistry()).spawn();
        ship.physicalBody.setVelocity(1, -2);
        ship.updateForces(new SpaceShipIntent(0.8, 0));
        physics.update(0.5);
        assertVector(ship.physicalBody.getVelocity(), 3, -2);
        assertVector(ship.physicalBody.getPosition(), 1, -1);
        ship.updateForces(SpaceShipIntent.NONE);
        physics.update(0.5);
        assertVector(ship.physicalBody.getVelocity(), 3, -2);
        assertVector(ship.physicalBody.getPosition(), 2.5, -2);
        assertVector(ship.physicalBody.getAccumulatedForce(), 0, 0);
    }

    @Test
    void gameLoopSamplesIntentOnceAndAppliesHeldForceThroughoutSubstepsAtNormalTime() {
        PhysicsRegistry physics = new PhysicsRegistry(new IDGenerator());
        HeldControls controls = new HeldControls(physics);
        GameLoop loop = new GameLoop(new GameStateProvider(com.angellight.spacegame.TestWorlds.create(physics.getIdentification(), physics, SimulationEnvironment.EMPTY_SPACE)), 1, new RenderableRegistry(), new UIRegistry(), controls, GameLoop.PHYSICS_SUBSTEPS);
        KeyboardState keyboard = new KeyboardState();
        MouseInput mouse = new MouseInput(false, 0, 0, Set.of());
        loop.step(0.5, keyboard, mouse);
        controls.thrusting = false;
        Vec2 beforeCoasting = controls.ship.getPositionView();
        loop.step(0.5, keyboard, mouse);
        Vec2 afterCoasting = controls.ship.getPositionView();
        assertEquals(1, afterCoasting.x - beforeCoasting.x, 1e-5);
        assertEquals(0, afterCoasting.y - beforeCoasting.y, 1e-10);
        loop.step(0.5, keyboard, mouse);
        Vec2 later = controls.ship.getPositionView();
        assertEquals(1, later.x - afterCoasting.x, 1e-5);
        assertEquals(0, later.y - afterCoasting.y, 1e-10);
        assertEquals(3, controls.samples);
    }

    @Test
    void pdSteeringAllocatesBoundedDifferentialThrusterForces() {
        SpaceShip ship = new SpaceShip(TEST_IDS, new PhysicsRegistry(TEST_IDS), new RenderableRegistry());
        ship.physicalBody.clearForces();
        ship.updateForces(new SpaceShipIntent(0.5, Math.PI / 2));
        assertTrue(ship.physicalBody.getAccumulatedTorque() > 0);
        assertTrue(Math.abs(ship.physicalBody.getAccumulatedTorque()) <= 0.7 + 1e-12);
        assertTrue(Math.hypot(ship.physicalBody.getAccumulatedForce().x, ship.physicalBody.getAccumulatedForce().y) <= SpaceShip.MAX_THRUST_NEWTONS);
        assertTrue(Math.hypot(ship.physicalBody.getAccumulatedForce().x, ship.physicalBody.getAccumulatedForce().y) <= 2.5 + 1e-12);
        for (Thruster thruster : ship.getThrusters()) assertTrue(thruster.throttle() >= 0 && thruster.throttle() <= 1);
        assertTrue(ship.getThrusters().get(1).throttle() > ship.getThrusters().get(0).throttle());
    }

    @Test
    void releasedIntentClearsMountedThrustWithoutStabilizingOrChangingMomentum() {
        SpaceShip ship = new SpaceShip(TEST_IDS, new PhysicsRegistry(TEST_IDS), new RenderableRegistry());
        ship.physicalBody.setAngularVelocity(0.75);
        ship.updateForces(new SpaceShipIntent(0.6, Math.PI / 3));
        ship.physicalBody.clearForces();
        ship.updateForces(SpaceShipIntent.NONE);
        assertVector(ship.getThrust(), 0, 0);
        assertEquals(0, ship.physicalBody.getAccumulatedTorque());
        assertEquals(0, ship.physicalBody.getAccumulatedForce().x);
        assertEquals(0, ship.physicalBody.getAccumulatedForce().y);
        assertEquals(0.75, ship.physicalBody.getAngularVelocity());
        for (Thruster thruster : ship.getThrusters()) assertEquals(0, thruster.throttle());
    }

    @Test
    void starterShipIsVisibleAtOrbitalZoom() throws Exception {
        SwingUtilities.invokeAndWait(new MarkerCase());
    }

    private static void assertVector(Vec2 actual, double x, double y) {
        assertEquals(x, actual.x, 1e-12);
        assertEquals(y, actual.y, 1e-12);
    }

    private static final class HeldControls implements SpaceShipControls {
        private final PhysicsRegistry physics;
        private boolean thrusting = true;
        private int samples;
        private SpaceShipView ship;

        private HeldControls(PhysicsRegistry physics) {
            this.physics = physics;
        }

        @Override
        public SpaceShipIntent collectIntent(KeyboardState keyboard, SpaceShipView currentShip) {
            if (ship == null) {
                // Isolate the thrust/substep test from the world's gravitational acceleration.
                PhysicalBody playerBody = ((SpaceShip) currentShip).physicalBody;
                playerBody.setVelocity(0, 0);
                for (int i = physics.bodies.size() - 1; i >= 0; i--) {
                    PhysicalBody body = physics.bodies.get(i);
                    if (body != playerBody) {
                        physics.bodies.remove(body);
                    }
                }
            }
            ship = currentShip;
            samples++;
            return thrusting ? new SpaceShipIntent(0.8, 0) : SpaceShipIntent.NONE;
        }
    }

    private static final class MarkerCase implements Runnable {
        @Override
        public void run() {
            RenderableRegistry visuals = new RenderableRegistry();
            new SpaceShip(TEST_IDS, new PhysicsRegistry(TEST_IDS), visuals).spawn();
            Camera camera = new Camera(visuals, new WorldScale(4e-6));
            WorldView view = new WorldView(new Frame(visuals, new UIRegistry(), camera));
            view.setSize(800, 600);
            BufferedImage image = new BufferedImage(800, 600, BufferedImage.TYPE_INT_RGB);
            Graphics2D graphics = image.createGraphics();
            try {
                view.paint(graphics);
            } finally {
                graphics.dispose();
            }
            assertEquals(Color.WHITE.getRGB(), image.getRGB(400, 300));
            assertEquals(Color.ORANGE.getRGB(), image.getRGB(397, 297));
            assertEquals(Color.BLACK.getRGB(), image.getRGB(394, 294));
        }
    }
}
