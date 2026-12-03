package com.angellight.spacegame.physics;

import com.angellight.spacegame.IDGenerator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.fail;

import org.junit.jupiter.api.Test;

import com.angellight.spacegame.math.Vec2;
import com.angellight.spacegame.math.VectorMath;
import com.angellight.spacegame.world.UniverseGenerator;

/** Protects the separate mass contracts across gravity, integration, and orbital initialization. */
class GravitationalMassTest {
    private static final IDGenerator TEST_IDS = new IDGenerator();

    @Test
    void massGettersRespectDefaultsAndIndependentOverrides() {
        PhysicalBody body = new PhysicalBody(TEST_IDS, 5);
        assertEquals(5, body.getGravitationalMass());
        body.setMass(7);
        assertEquals(7, body.getGravitationalMass());
        body.adjustMass(-1);
        assertEquals(6, body.getGravitationalMass());
        IndependentMassBody independent = new IndependentMassBody(5, -2);
        independent.setMass(7);
        assertEquals(7, independent.getMass());
        assertEquals(-2, independent.getGravitationalMass());

        Pair pair = new Pair(new PhysicalBody(TEST_IDS, 2), new PhysicalBody(TEST_IDS, 5));
        pair.gravity.updateForces();
        assertForce(pair.first, 0.24, 0.32);
        assertForce(pair.second, -0.24, -0.32);
    }

    @Test
    void signedGravitationalMassesGiveOppositeForcesAndIntegrationUsesInertia() {
        for (double firstSign : new double[] { -1, 1 }) {
            for (double secondSign : new double[] { -1, 1 }) {
                Pair pair = new Pair(new IndependentMassBody(2, 3 * firstSign), new IndependentMassBody(5, 7 * secondSign));
                pair.gravity.updateForces();
                double sign = firstSign * secondSign;
                double fx = Constants.GravitationalConstant * 0.504 * sign;
                double fy = Constants.GravitationalConstant * 0.672 * sign;
                assertVector(pair.first.getAccumulatedForce(), fx, fy, 1e-22);
                assertVector(pair.second.getAccumulatedForce(), -fx, -fy, 1e-22);
                pair.physics.update(0.5);
                assertVector(pair.first.getAcceleration(), fx / 2, fy / 2, 1e-22);
                assertVector(pair.second.getAcceleration(), -fx / 5, -fy / 5, 1e-22);
                assertVector(pair.first.getVelocity(), fx / 4, fy / 4, 1e-22);
                assertVector(pair.second.getVelocity(), -fx / 10, -fy / 10, 1e-22);
                assertEquals(0, 2 * pair.first.getVelocity().x + 5 * pair.second.getVelocity().x, 1e-22);
                assertEquals(0, 2 * pair.first.getVelocity().y + 5 * pair.second.getVelocity().y, 1e-22);
            }
        }
    }

    @Test
    void zeroGravitationalMassSkipsThePairWithoutClearingOtherForces() {
        double[][] masses = { { 0, 7 }, { 3, 0 }, { -0.0, 7 }, { 0, 0 } };
        for (double[] values : masses) {
            Pair pair = new Pair(new IndependentMassBody(2, values[0]), new IndependentMassBody(5, values[1]));
            pair.first.addForce(2, 3);
            pair.second.addForce(4, 5);
            pair.gravity.updateForces();
            assertVector(pair.first.getAccumulatedForce(), 2, 3, 1e-22);
            assertVector(pair.second.getAccumulatedForce(), 4, 5, 1e-22);
            pair.physics.update(0.5);
            assertVector(pair.first.getAcceleration(), 1, 1.5, 1e-12);
            assertVector(pair.second.getAcceleration(), 0.8, 1, 1e-12);
        }
    }

    @Test
    void nestedBarycentersUseInertialWeightsWhileGravitationalMassSumsIndependently() {
        IndependentMassBody first = new IndependentMassBody(6, -8);
        first.setPosition(10, -5);
        first.setVelocity(1, -3);
        IndependentMassBody second = new IndependentMassBody(2, 8);
        second.setPosition(-2, 7);
        second.setVelocity(-7, 5);
        OrbitalSystem inner = new OrbitalSystem(first, second);
        PhysicalBody third = new PhysicalBody(TEST_IDS, 4);
        third.setPosition(-8, 10);
        third.setVelocity(5, -4);
        OrbitalSystem outer = new OrbitalSystem(inner, third);
        assertEquals(8, inner.getMass());
        assertEquals(0, inner.getGravitationalMass());
        assertEquals(12, outer.getMass());
        assertEquals(4, outer.getGravitationalMass());
        assertVector(outer.getPosition(), 2, 2, 1e-12);
        assertVector(outer.getVelocity(), 1, -2, 1e-12);

        first.gravitationalMass = -10;
        assertEquals(-2, inner.getGravitationalMass());
        assertEquals(2, outer.getGravitationalMass());
        assertVector(outer.getPosition(), 2, 2, 1e-12);
        assertVector(outer.getVelocity(), 1, -2, 1e-12);
        outer.setVelocity(new Vec2(3, 4));
        assertVector(outer.getVelocity(), 3, 4, 1e-12);
        assertVector(first.getVelocity(), 3, 3, 1e-12);
        assertVector(second.getVelocity(), -5, 11, 1e-12);
        assertVector(third.getVelocity(), 7, 2, 1e-12);
        assertVector(VectorMath.subtract(second.getVelocity(), first.getVelocity()), -8, 8, 1e-12);
    }

    @Test
    void circularInitializationRejectsUnsupportedReportedMassesBeforeChangingVelocities() {
        PhysicalBody ordinary = new PhysicalBody(TEST_IDS, 6);
        ordinary.setVelocity(3, 4);
        for (double mass : new double[] { 0, -2, 3, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY }) {
            PhysicalBody exotic = new IndependentMassBody(2, mass);
            exotic.setPosition(10, 0);
            exotic.setVelocity(-1, 2);
            assertOrbitRejected(ordinary, exotic);
            assertOrbitRejected(exotic, ordinary);
            assertVector(ordinary.getVelocity(), 3, 4, 1e-12);
            assertVector(exotic.getVelocity(), -1, 2, 1e-12);
        }

        PhysicalBody first = new PhysicalBody(TEST_IDS, 2);
        first.setPosition(10, 0);
        PhysicalBody second = new IndependentMassBody(2, 3);
        second.setPosition(12, 0);
        OrbitalSystem group = new OrbitalSystem(new OrbitalSystem(first, second));
        assertOrbitRejected(ordinary, group);
        assertOrbitRejected(group, ordinary);
        assertVector(group.getVelocity(), 0, 0, 1e-12);
    }

    @Test
    void invalidGravitationalMassCannotContaminatePreparedForces() {
        for (double mass : new double[] { Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY }) {
            Pair pair = new Pair(new IndependentMassBody(2, mass), new PhysicalBody(TEST_IDS, 5));
            try {
                pair.gravity.updateForces();
                fail("Non-finite gravitational mass must be rejected");
            } catch (IllegalStateException expected) {
                // An invalid implementation must not insert non-finite forces into integration.
            }
            assertVector(pair.first.getAccumulatedForce(), 0, 0, 1e-22);
            assertVector(pair.second.getAccumulatedForce(), 0, 0, 1e-22);
        }
    }

    private static void assertOrbitRejected(OrbitalBody parent, OrbitalBody child) {
        try {
            UniverseGenerator.initOrbit(parent, child);
            fail("Circular setup must reject unsupported inertial/gravitational masses");
        } catch (IllegalArgumentException expected) {
            // Unsupported initialization is explicit rather than silently using inertial mass for gravity.
        }
    }

    private static void assertForce(PhysicalBody body, double xFactor, double yFactor) {
        assertVector(body.getAccumulatedForce(), Constants.GravitationalConstant * xFactor, Constants.GravitationalConstant * yFactor, 1e-22);
    }

    private static void assertVector(Vec2 actual, double x, double y, double tolerance) {
        assertEquals(x, actual.x, tolerance);
        assertEquals(y, actual.y, tolerance);
    }

    private static final class IndependentMassBody extends PhysicalBody {
        private double gravitationalMass;

        private IndependentMassBody(double inertialMass, double gravitationalMass) {
            super(TEST_IDS, inertialMass);
            this.gravitationalMass = gravitationalMass;
        }

        @Override
        public double getGravitationalMass() {
            return gravitationalMass;
        }
    }

    private static final class Pair {
        private final PhysicsRegistry physics = new PhysicsRegistry(TEST_IDS);
        private final GravitySolver gravity = new GravitySolver(physics);
        private final PhysicalBody first;
        private final PhysicalBody second;

        private Pair(PhysicalBody first, PhysicalBody second) {
            this.first = first;
            this.second = second;
            first.setPosition(0, 0);
            second.setPosition(3, 4);
            physics.bodies.add(first);
            physics.bodies.add(second);
        }
    }
}
