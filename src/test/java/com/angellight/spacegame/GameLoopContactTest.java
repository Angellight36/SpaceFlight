package com.angellight.spacegame;

// TODO [DAMAGE-REWORK] Review this code when reworking damage and collision results.

import com.angellight.spacegame.client.ui.UIRegistry;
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
import com.angellight.spacegame.client.render.RenderableRegistry;
import com.angellight.spacegame.ship.SpaceShip;
import com.angellight.spacegame.client.input.SpaceShipControls;
import com.angellight.spacegame.ship.SpaceShipIntent;
import com.angellight.spacegame.ship.SpaceShipView;

/** Checks the real starter system's surface spawn, support under orbital motion, sliding, and liftoff. */
class GameLoopContactTest {

    @Test
    void playerSpawnsAtTheCombinedCollisionRadiusAndRestsOnTheOrbitingPlanet() {
        Scene scene = new Scene();
        Vec2 planetPosition = scene.planet.getPosition();
        Vec2 planetVelocity = scene.planet.getVelocity();
        double planetAngularVelocity = scene.planet.getAngularVelocity();
        scene.step();
        double radius = scene.planet.getCollider().getRadius() + scene.controls.ship.physicalBody.getCollider().getGeometry().support(-1, 0);
        Vec2 spawnOffset = VectorMath.subtract(scene.controls.spawnPosition, planetPosition);
        assertEquals(radius, VectorMath.length(spawnOffset), 1e-8);
        Vec2 surfaceVelocity = new Vec2(planetVelocity.x - planetAngularVelocity * spawnOffset.y, planetVelocity.y + planetAngularVelocity * spawnOffset.x);
        assertVector(scene.controls.spawnVelocity, surfaceVelocity.x, surfaceVelocity.y, 1e-12);
        assertEquals(planetAngularVelocity, scene.controls.spawnAngularVelocity, 1e-12);
        for (int step = 0; step < 480; step++) {
            scene.step();
            assertSupported(scene, radius);
        }
        assertTrue(Math.abs(scene.planet.getPosition().y - planetPosition.y) > 1000, "The planet must keep orbiting while the ship rests");
    }

    @Test
    void theExistingMaximumCenteredThrustCanLiftThePlayerOffThePlanet() {
        Scene scene = new Scene();
        scene.step();
        scene.controls.force = new Vec2(0.5, 0);
        for (int step = 0; step < 240; step++) scene.step();
        Vec2 relativePosition = VectorMath.subtract(scene.controls.ship.physicalBody.getPosition(), scene.planet.getPosition());
        double radius = scene.planet.getCollider().getRadius() + scene.controls.ship.physicalBody.getCollider().getGeometry().support(-1, 0);
        assertTrue(VectorMath.length(relativePosition) > radius + 0.05);
        Vec2 finalNormal = VectorMath.normalize(relativePosition);
        Vec2 relativeVelocity = scene.planet.getCoordinateFrame().getVel(scene.controls.ship.physicalBody);
        assertTrue(VectorMath.dot(relativeVelocity, finalNormal) > 0.1);
    }

    private static void assertSupported(Scene scene, double radius) {
        PhysicalBody player = scene.controls.ship.physicalBody;
        Vec2 relativePosition = VectorMath.subtract(player.getPosition(), scene.planet.getPosition());
        Vec2 relativeVelocity = scene.planet.getCoordinateFrame().getVel(player);
        // The spring compresses and briefly moves while the load settles.
        assertEquals(radius, VectorMath.length(relativePosition), 1e-4);
        assertVector(relativeVelocity, 0, 0, 0.01);
    }

    private static void assertVector(Vec2 actual, double x, double y, double tolerance) {
        assertEquals(x, actual.x, tolerance);
        assertEquals(y, actual.y, tolerance);
    }

    private static final class Scene {
        private final PhysicsRegistry physics = new PhysicsRegistry(new IDGenerator());
        private final Controls controls = new Controls();
        private final GameLoop loop = new GameLoop(new GameStateProvider(com.angellight.spacegame.TestWorlds.create(physics.getIdentification(), physics, SimulationEnvironment.SOLAR_SYSTEM)), 1, new RenderableRegistry(), new UIRegistry(), controls, GameLoop.PHYSICS_SUBSTEPS);
        private final PhysicalBody planet = findPlanet();
        private final KeyboardState keyboard = new KeyboardState();
        private final MouseInput mouse = new MouseInput(false, 0, 0, Set.of());

        private PhysicalBody findPlanet() {
            for (PhysicalBody body : physics.bodies) {
                if (body.getMass() == 1e21) {
                    return body;
                }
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
        private double spawnAngularVelocity;
        private Vec2 force = new Vec2(0, 0);

        @Override
        public SpaceShipIntent collectIntent(KeyboardState keyboard, SpaceShipView currentShip) {
            if (ship == null) {
                ship = (SpaceShip) currentShip;
                spawnPosition = ship.physicalBody.getPosition();
                spawnVelocity = ship.physicalBody.getVelocity();
                spawnAngularVelocity = ship.physicalBody.getAngularVelocity();
            }
            return new SpaceShipIntent(force.x / SpaceShip.MAX_THRUST_NEWTONS, 0);
        }
    }
}
