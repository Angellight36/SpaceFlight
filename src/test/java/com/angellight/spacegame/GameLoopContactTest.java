package com.angellight.spacegame;

import com.angellight.spacegame.ui.UIRegistry;
import com.angellight.spacegame.world.SimulationEnvironment;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;

import org.junit.jupiter.api.Test;

import com.angellight.engine.input.KeyboardState;
import com.angellight.engine.input.MouseInput;
import com.angellight.spacegame.math.Vec2;
import com.angellight.spacegame.math.VectorMath;
import com.angellight.spacegame.physics.PhysicalBody;
import com.angellight.spacegame.physics.PhysicsRegistry;
import com.angellight.spacegame.render.RenderableRegistry;
import com.angellight.spacegame.ship.SpaceShip;
import com.angellight.spacegame.ship.SpaceShipControls;
import com.angellight.spacegame.ship.SpaceShipIntent;
import com.angellight.spacegame.ship.SpaceShipView;

/** Checks the real starter system's surface spawn, support under orbital motion, sliding, and liftoff. */
class GameLoopContactTest {

    @Test
    void playerSpawnsAtTheCombinedCollisionRadiusAndRestsOnTheOrbitingPlanet() {
        Scene scene = new Scene();
        Vec2 planetPosition = scene.planet.getPosition();
        Vec2 planetVelocity = scene.planet.getVelocity();
        scene.step();
        double radius = scene.planet.getCollider().getRadius() + scene.controls.ship.physicalBody.getCollider().getRadius();
        assertEquals(radius, scene.controls.spawnPosition.x - planetPosition.x, 1e-8);
        assertEquals(0, scene.controls.spawnPosition.y - planetPosition.y, 1e-8);
        assertVector(scene.controls.spawnVelocity, planetVelocity.x, planetVelocity.y, 1e-12);
        for (int step = 0; step < 480; step++) {
            scene.step();
            assertSupported(scene, radius);
        }
        assertTrue(Math.abs(scene.planet.getPosition().y - planetPosition.y) > 1000, "The planet must keep orbiting while the ship rests");
    }

    @Test
    void subLimitThrustHoldsButSufficientTangentialThrustSlidesAlongTheSurface() {
        for (double tangentialForce : new double[] { 0.05, 0.5 }) {
            Scene scene = new Scene();
            scene.step();
            scene.controls.force = new Vec2(0, tangentialForce);
            for (int step = 0; step < 240; step++) scene.step();
            Vec2 relativePosition = VectorMath.subtract(scene.controls.ship.physicalBody.getPosition(), scene.planet.getPosition());
            Vec2 relativeVelocity = VectorMath.subtract(scene.controls.ship.physicalBody.getVelocity(), scene.planet.getVelocity());
            if (tangentialForce == 0.05) {
                assertEquals(0, relativePosition.y, 1e-6);
                assertEquals(0, relativeVelocity.y, 1e-8);
            } else {
                assertTrue(relativePosition.y > 0.1);
                assertTrue(relativeVelocity.y > 0.2);
            }
            double radius = scene.planet.getCollider().getRadius() + scene.controls.ship.physicalBody.getCollider().getRadius();
            assertTrue(VectorMath.length(relativePosition) >= radius - 1e-6);
        }
    }

    @Test
    void theExistingMaximumCenteredThrustCanLiftThePlayerOffThePlanet() {
        Scene scene = new Scene();
        scene.step();
        scene.controls.force = new Vec2(0.5, 0);
        for (int step = 0; step < 240; step++) scene.step();
        Vec2 relativePosition = VectorMath.subtract(scene.controls.ship.physicalBody.getPosition(), scene.planet.getPosition());
        double radius = scene.planet.getCollider().getRadius() + scene.controls.ship.physicalBody.getCollider().getRadius();
        assertTrue(VectorMath.length(relativePosition) > radius + 0.05);
        assertTrue(scene.controls.ship.physicalBody.getVelocity().x - scene.planet.getVelocity().x > 0.1);
    }

    private static void assertSupported(Scene scene, double radius) {
        PhysicalBody player = scene.controls.ship.physicalBody;
        Vec2 relativePosition = VectorMath.subtract(player.getPosition(), scene.planet.getPosition());
        Vec2 relativeVelocity = VectorMath.subtract(player.getVelocity(), scene.planet.getVelocity());
        assertVector(relativePosition, radius, 0, 1e-6);
        assertVector(relativeVelocity, 0, 0, 1e-8);
    }

    private static void assertVector(Vec2 actual, double x, double y, double tolerance) {
        assertEquals(x, actual.x, tolerance);
        assertEquals(y, actual.y, tolerance);
    }

    private static final class Scene {
        private final PhysicsRegistry physics = new PhysicsRegistry(new IDGenerator());
        private final Controls controls = new Controls();
        private final GameLoop loop = new GameLoop(new GameStateProvider(GameInitializer.create(physics.getIdentification(), physics, SimulationEnvironment.SOLAR_SYSTEM)), 1, new RenderableRegistry(), new UIRegistry(), controls, GameLoop.PHYSICS_SUBSTEPS);
        private final PhysicalBody planet = findPlanet();
        private final KeyboardState keyboard = new KeyboardState();
        private final MouseInput mouse = new MouseInput(false, 0, 0, Set.of());

        private PhysicalBody findPlanet() {
            for (PhysicalBody body : physics.bodies) {
                if (body.getMass() == 1e21) return body;
            }
            throw new AssertionError("The starter planet must be registered");
        }

        private void step() {
            loop.step(1d / 240, keyboard, mouse);
        }
    }

    private static final class Controls implements SpaceShipControls {
        private SpaceShip ship;
        private Vec2 spawnPosition;
        private Vec2 spawnVelocity;
        private Vec2 force = new Vec2(0, 0);

        @Override
        public SpaceShipIntent collectIntent(KeyboardState keyboard, SpaceShipView currentShip) {
            if (ship == null) {
                ship = (SpaceShip) currentShip;
                spawnPosition = ship.physicalBody.getPosition();
                spawnVelocity = ship.physicalBody.getVelocity();
            }
            return new SpaceShipIntent(force, new Vec2(0, 0));
        }
    }
}
