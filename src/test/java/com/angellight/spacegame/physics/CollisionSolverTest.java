package com.angellight.spacegame.physics;

import com.angellight.spacegame.IDGenerator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import org.junit.jupiter.api.Test;

import com.angellight.spacegame.math.Vec2;
import com.angellight.spacegame.math.VectorMath;

/** Protects circle detection, inertial impulses, independent depenetration, and Coulomb friction. */
class CollisionSolverTest {
    private static final IDGenerator TEST_IDS = new IDGenerator();

    @Test
    void liveRadiiAndOptionalCollidersControlWhichRegisteredBodiesContact() {
        Fixture scene = new Fixture();
        PhysicalBody first = scene.body(2, 1, 0, 0, 1, 0);
        PhysicalBody second = scene.body(3, 1, 3, 0, -1, 0);
        scene.collisions.resolve();
        assertVector(first.getVelocity(), 1, 0);
        assertVector(second.getVelocity(), -1, 0);
        second.setPosition(1.5, 1.5);
        scene.collisions.resolve();
        assertVector(first.getVelocity(), 1, 0);
        assertVector(second.getVelocity(), -1, 0);
        second.setPosition(3, 0);
        second.getCollider().setRadius(2);
        scene.collisions.resolve();
        assertVector(first.getVelocity(), -0.2, 0);
        assertVector(second.getVelocity(), -0.2, 0);
        second.setCollider(null);
        first.setVelocity(1, 0);
        second.setVelocity(-1, 0);
        scene.collisions.resolve();
        assertVector(first.getVelocity(), 1, 0);
        assertVector(second.getVelocity(), -1, 0);
        second.setCollider(new CircleCollider(2));
        scene.physics.bodies.remove(second);
        scene.collisions.resolve();
        assertVector(first.getVelocity(), 1, 0);
    }

    @Test
    void obliqueNormalAndFrictionImpulsesConserveMomentumUsingOnlyInertialMass() {
        Fixture scene = new Fixture();
        PhysicalBody first = new CollisionOnlyBody(2);
        first.setCollider(new CircleCollider(1));
        first.setVelocity(7, 1);
        scene.physics.bodies.add(first);
        PhysicalBody second = scene.body(3, 1, 1.2, 1.6, 0, 0);
        Vec2 momentum = momentum(first, second);
        double energy = energy(first, second);
        scene.collisions.resolve();
        assertVector(first.getVelocity(), 4.24, -0.68);
        assertVector(second.getVelocity(), 1.84, 1.12);
        assertVector(momentum(first, second), momentum.x, momentum.y);
        assertTrue(energy(first, second) < energy);
        Vec2 relative = VectorMath.subtract(second.getVelocity(), first.getVelocity());
        assertEquals(0, relative.x * 0.6 + relative.y * 0.8, 1e-12);
    }

    @Test
    void overlapCorrectionPreservesVelocityAndTheInertialCenterOfMass() {
        Fixture scene = new Fixture();
        PhysicalBody first = scene.body(1, 1, 0, 0, 2, -3);
        PhysicalBody second = scene.body(3, 1, 1, 0, 2, -3);
        scene.collisions.resolve();
        assertVector(first.getPosition(), -0.75, 0);
        assertVector(second.getPosition(), 1.25, 0);
        assertEquals(0.75, (first.getPosition().x + 3 * second.getPosition().x) / 4);
        assertVector(first.getVelocity(), 2, -3);
        assertVector(second.getVelocity(), 2, -3);
    }

    @Test
    void coincidentCentersSeparateDeterministicallyWithoutCreatingMotion() {
        Fixture scene = new Fixture();
        PhysicalBody first = scene.body(2, 1, 0, 0, 0, 0);
        PhysicalBody second = scene.body(3, 1, 0, 0, 0, 0);
        scene.collisions.resolve();
        assertEquals(2, VectorMath.distance(first.getPosition(), second.getPosition()), 1e-12);
        assertVector(first.getVelocity(), 0, 0);
        assertVector(second.getVelocity(), 0, 0);
        assertEquals(0, 2 * first.getPosition().x + 3 * second.getPosition().x, 1e-12);
    }

    @Test
    void separatingContactDoesNotAttractBodiesOrApplyUnloadedFriction() {
        Fixture scene = new Fixture();
        PhysicalBody first = scene.body(1, 1, 0, 0, -1, 2);
        PhysicalBody second = scene.body(1, 1, 2, 0, 1, -3);
        scene.collisions.resolve();
        assertVector(first.getVelocity(), -1, 2);
        assertVector(second.getVelocity(), 1, -3);
    }

    @Test
    void newOverlapsAfterMovementResolveWithoutBounce() {
        Fixture scene = new Fixture();
        PhysicalBody first = scene.body(1, 1, -2, 0, 3, 0);
        PhysicalBody second = scene.body(1, 1, 2, 0, -3, 0);
        scene.step(0.5);
        assertVector(first.getPosition(), -1, 0);
        assertVector(second.getPosition(), 1, 0);
        assertVector(first.getVelocity(), 0, 0);
        assertVector(second.getVelocity(), 0, 0);
    }

    @Test
    void staticFrictionHoldsAgainstSubLimitThrustWithoutTangentialPositionDrift() {
        Fixture scene = new Fixture();
        PhysicalBody planet = scene.body(100, 10, 0, 0, 3, -4);
        PhysicalBody ship = scene.body(1, 1, 11, 0, 3, -4);
        for (int step = 0; step < 1000; step++) {
            planet.addForce(10, 0);
            ship.addForce(-10, 5);
            scene.step(0.001);
        }
        assertVector(VectorMath.subtract(ship.getPosition(), planet.getPosition()), 11, 0);
        assertVector(VectorMath.subtract(ship.getVelocity(), planet.getVelocity()), 0, 0);
        assertEquals(-4 + 5d / 101, ship.getVelocity().y, 1e-11);
        assertEquals(303, momentum(planet, ship).x, 1e-10);
        assertEquals(-399, momentum(planet, ship).y, 1e-10);
    }

    @Test
    void tangentialThrustBeyondTheStaticLimitUsesKineticFriction() {
        Fixture scene = new Fixture();
        PhysicalBody planet = scene.body(100, 10, 0, 0, 0, 0);
        PhysicalBody ship = scene.body(1, 1, 11, 0, 0, 0);
        planet.addForce(10, 0);
        ship.addForce(-10, 8);
        scene.physics.updateVelocities(0.1);
        scene.collisions.resolve();
        assertVector(planet.getVelocity(), 0, 0.004);
        assertVector(ship.getVelocity(), 0, 0.4);
        assertEquals(0.8, momentum(planet, ship).y, 1e-12);
    }

    @Test
    void slidingFrictionIsRelativeToAMovingSurfaceAndNeverReversesTheSlide() {
        for (double boost : new double[] { 0, 1000 }) {
            for (double direction : new double[] { -1, 1 }) {
                Fixture scene = new Fixture();
                PhysicalBody planet = scene.body(100, 10, 0, 0, 0, boost);
                PhysicalBody ship = scene.body(1, 1, 11, 0, 0, boost + direction);
                double previousSlip = 1;
                for (int step = 0; step < 8; step++) {
                    planet.addForce(10, 0);
                    ship.addForce(-10, 0);
                    scene.physics.updateVelocities(0.1);
                    scene.collisions.resolve();
                    double slip = direction * (ship.getVelocity().y - planet.getVelocity().y);
                    if (step == 0) {
                        assertEquals(0.596, slip, 1e-11);
                    }
                    assertTrue(slip >= -1e-11);
                    assertTrue(slip <= previousSlip + 1e-11);
                    previousSlip = slip;
                }
                assertEquals(0, previousSlip, 1e-11);
                assertEquals(boost + direction / 101, ship.getVelocity().y, 1e-11);
            }
        }
    }

    @Test
    void aFrictionlessMaterialDoesNotChangeTangentialMotion() {
        Fixture scene = new Fixture();
        PhysicalBody first = scene.body(1, 1, 0, 0, 1, 5);
        PhysicalBody second = scene.body(1, 1, 2, 0, -1, -2);
        second.getCollider().setFriction(0, 0);
        scene.collisions.resolve();
        assertVector(first.getVelocity(), 0, 5);
        assertVector(second.getVelocity(), 0, -2);
    }

    @Test
    void invalidGeometryAndFrictionCannotCorruptAnExistingCollider() {
        CircleCollider collider = new CircleCollider(1, 0.6, 0.4);
        for (double radius : new double[] { 0, -1, Double.NaN, Double.POSITIVE_INFINITY }) {
            try {
                collider.setRadius(radius);
                fail("Invalid collision radius must fail");
            } catch (IllegalArgumentException expected) {
                assertEquals(1, collider.getRadius());
            }
        }
        for (double[] values : new double[][] { { -1, 0 }, { 0.2, 0.3 }, { 0.6, -1 }, { Double.NaN, 0 }, { 1, Double.POSITIVE_INFINITY } }) {
            try {
                collider.setFriction(values[0], values[1]);
                fail("Invalid material must fail atomically");
            } catch (IllegalArgumentException expected) {
                assertEquals(0.6, collider.getStaticFriction());
                assertEquals(0.4, collider.getKineticFriction());
            }
        }
    }

    private static Vec2 momentum(PhysicalBody first, PhysicalBody second) {
        return VectorMath.add(VectorMath.scale(first.getVelocity(), first.getMass()), VectorMath.scale(second.getVelocity(), second.getMass()));
    }

    private static double energy(PhysicalBody first, PhysicalBody second) {
        return 0.5 * first.getMass() * VectorMath.dot(first.getVelocity(), first.getVelocity()) + 0.5 * second.getMass() * VectorMath.dot(second.getVelocity(), second.getVelocity());
    }

    private static void assertVector(Vec2 actual, double x, double y) {
        assertEquals(x, actual.x, 1e-11);
        assertEquals(y, actual.y, 1e-11);
    }

    private static final class CollisionOnlyBody extends PhysicalBody {
        private CollisionOnlyBody(double mass) {
            super(TEST_IDS, mass);
        }

        @Override
        public double getGravitationalMass() {
            throw new AssertionError("Collision impulses must not read gravitational mass");
        }
    }

    private static final class Fixture {
        private final PhysicsRegistry physics = new PhysicsRegistry(TEST_IDS);
        private final CollisionSolver collisions = new CollisionSolver(physics);

        private PhysicalBody body(double mass, double radius, double x, double y, double vx, double vy) {
            PhysicalBody body = new PhysicalBody(TEST_IDS, mass);
            body.setCollider(new CircleCollider(radius));
            body.setPosition(x, y);
            body.setVelocity(vx, vy);
            physics.bodies.add(body);
            return body;
        }

        private void step(double seconds) {
            physics.updateVelocities(seconds);
            collisions.resolve();
            physics.updatePositions(seconds);
            collisions.resolve();
        }
    }
}
