package com.angellight.spacegame.physics;

import com.angellight.spacegame.IDGenerator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import com.angellight.spacegame.math.Vec2;
import com.angellight.spacegame.math.VectorMath;

/** Exercises sustained gravity-supported contact on stationary, moving, and accelerating circular surfaces. */
class SurfaceContactTest {
    private static final IDGenerator TEST_IDS = new IDGenerator();

    @Test
    void gravitySupportsRestingContactForThousandsOfStepsWithoutPenetrationBounceOrDrift() {
        for (Vec2 velocity : new Vec2[] { new Vec2(0, 0), new Vec2(1234.5, -987.25) }) {
            Surface scene = new Surface(9.81, velocity);
            for (int step = 0; step < 10_000; step++) {
                scene.step(1d / 240);
                assertEquals(101, scene.ship.getPosition().x - scene.planet.getPosition().x, 1e-7);
                assertEquals(0, scene.ship.getPosition().y - scene.planet.getPosition().y, 1e-7);
                assertEquals(0, scene.ship.getVelocity().x - scene.planet.getVelocity().x, 1e-10);
                assertEquals(0, scene.ship.getVelocity().y - scene.planet.getVelocity().y, 1e-10);
            }
            assertEquals(velocity.x, scene.ship.getVelocity().x, 1e-9);
            assertEquals(velocity.y, scene.ship.getVelocity().y, 1e-9);
        }
    }

    @Test
    void staticFrictionCarriesTheShipWithAnAcceleratingPlanet() {
        Surface scene = new Surface(0.25, new Vec2(1234.5, -987.25));
        for (int step = 0; step < 1200; step++) {
            scene.planet.addForce(0, scene.planet.getMass() * 0.1);
            scene.step(1d / 240);
        }
        assertEquals(101, scene.ship.getPosition().x - scene.planet.getPosition().x, 1e-7);
        assertEquals(0, scene.ship.getPosition().y - scene.planet.getPosition().y, 1e-7);
        assertEquals(scene.planet.getVelocity().y, scene.ship.getVelocity().y, 1e-10);
        assertEquals(-987.25 + 0.5, scene.ship.getVelocity().y, 1e-8);
    }

    @Test
    void outwardThrustBelowWeightStaysSupportedButGreaterThrustLiftsOff() {
        for (double force : new double[] { 0.1, 0.5 }) {
            Surface scene = new Surface(0.25, new Vec2(1000, -900));
            for (int step = 0; step < 240; step++) {
                scene.ship.addForce(force, 0);
                scene.step(1d / 240);
            }
            double separation = VectorMath.distance(scene.planet.getPosition(), scene.ship.getPosition());
            double relativeSpeed = scene.ship.getVelocity().x - scene.planet.getVelocity().x;
            if (force < 0.25) {
                assertEquals(101, separation, 1e-7);
                assertEquals(0, relativeSpeed, 1e-10);
            } else {
                assertTrue(separation > 101.1);
                assertTrue(relativeSpeed > 0.2);
            }
        }
    }

    private static final class Surface {
        private final PhysicsRegistry physics = new PhysicsRegistry(TEST_IDS);
        private final GravitySolver gravity = new GravitySolver(physics);
        private final CollisionSolver collisions = new CollisionSolver(physics);
        private final PhysicalBody planet;
        private final PhysicalBody ship = new PhysicalBody(TEST_IDS, 1);

        private Surface(double surfaceGravity, Vec2 velocity) {
            planet = new PhysicalBody(TEST_IDS, surfaceGravity * 101 * 101 / Constants.GravitationalConstant);
            planet.setCollider(new CircleCollider(100));
            planet.setPosition(1e8, -1e8);
            planet.setVelocity(velocity);
            ship.setCollider(new CircleCollider(1));
            ship.setPosition(1e8 + 101, -1e8);
            ship.setVelocity(velocity);
            physics.bodies.add(planet);
            physics.bodies.add(ship);
        }

        private void step(double seconds) {
            gravity.updateForces();
            physics.updateVelocities(seconds);
            collisions.resolve();
            physics.updatePositions(seconds);
            collisions.resolve();
        }
    }
}
