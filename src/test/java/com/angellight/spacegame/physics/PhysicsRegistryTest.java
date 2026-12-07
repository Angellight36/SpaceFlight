package com.angellight.spacegame.physics;

import com.angellight.spacegame.IDGenerator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.fail;

import org.junit.jupiter.api.Test;

import com.angellight.spacegame.math.Vec2;

/** Checks translational integration and rejection of invalid steps without mutation. */
class PhysicsRegistryTest {
    private static final IDGenerator TEST_IDS = new IDGenerator();

    @Test
    void splitIntegrationAllowsContactVelocityChangesBeforePositionsAdvance() {
        PhysicsRegistry physics = new PhysicsRegistry(TEST_IDS);
        PhysicalBody body = new PhysicalBody(TEST_IDS, 2);
        body.addForce(4, -6);
        physics.bodies.add(body);
        physics.updateVelocities(0.5);
        assertVector(body.getAcceleration(), 2, -3);
        assertVector(body.getVelocity(), 1, -1.5);
        assertVector(body.getPosition(), 0, 0);
        assertVector(body.getAccumulatedForce(), 0, 0);
        body.setVelocity(0, 2);
        physics.updatePositions(0.5);
        assertVector(body.getPosition(), 0, 1);
    }

    @Test
    void integratesEachBodyOnceThenClearsForcesAndCoasts() {
        PhysicsRegistry physics = new PhysicsRegistry(TEST_IDS);
        PhysicalBody first = new PhysicalBody(TEST_IDS, 2);
        first.setPosition(10, -20);
        first.setVelocity(3, -4);
        first.setAcceleration(99, 99);
        first.addForce(8, -12);
        first.addForce(-4, 4);
        PhysicalBody second = new PhysicalBody(TEST_IDS, 4);
        second.setVelocity(-2, 1);
        second.addForce(8, 4);
        physics.bodies.add(first);
        physics.bodies.add(first);
        physics.bodies.add(second);

        physics.update(0.5);
        assertVector(first.getAcceleration(), 2, -4);
        assertVector(first.getVelocity(), 4, -6);
        assertVector(first.getPosition(), 11.75, -22.5);
        assertVector(first.getAccumulatedForce(), 0, 0);
        assertVector(second.getAcceleration(), 2, 1);
        assertVector(second.getVelocity(), -1, 1.5);
        assertVector(second.getPosition(), -0.75, 0.625);
        assertVector(second.getAccumulatedForce(), 0, 0);

        physics.update(0.5);
        assertVector(first.getAcceleration(), 0, 0);
        assertVector(first.getVelocity(), 4, -6);
        assertVector(first.getPosition(), 13.75, -25.5);
        assertVector(second.getAcceleration(), 0, 0);
        assertVector(second.getVelocity(), -1, 1.5);
        assertVector(second.getPosition(), -1.25, 1.375);
    }

    @Test
    void invalidTimestepsAreRejectedBeforeChangingBodiesOrPreparedForces() {
        PhysicsRegistry empty = new PhysicsRegistry(TEST_IDS);
        PhysicsRegistry physics = new PhysicsRegistry(TEST_IDS);
        PhysicalBody body = new PhysicalBody(TEST_IDS, 2);
        body.setPosition(5, -7);
        body.setVelocity(2, 3);
        body.setAcceleration(-4, 6);
        body.addForce(8, -10);
        physics.bodies.add(body);

        double[] invalid = { 0, -0.0, -1, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY };
        for (double timestep : invalid) {
            assertInvalidTimestep(empty, timestep);
            assertInvalidTimestep(physics, timestep);
            assertVector(body.getPosition(), 5, -7);
            assertVector(body.getVelocity(), 2, 3);
            assertVector(body.getAcceleration(), -4, 6);
            assertVector(body.getAccumulatedForce(), 8, -10);
            assertEquals(2, body.getMass());
        }
    }

    private static void assertInvalidTimestep(PhysicsRegistry physics, double timestep) {
        for (int phase = 0; phase < 3; phase++) {
            try {
                if (phase == 0) {
                    physics.update(timestep);
                }
                if (phase == 1) {
                    physics.updateVelocities(timestep);
                }
                if (phase == 2) {
                    physics.updatePositions(timestep);
                }
                fail("Accepted invalid timestep: " + timestep);
            } catch (IllegalArgumentException expected) {
                // Invalid time must be rejected before integration or force clearing.
            }
        }
    }

    private static void assertVector(Vec2 actual, double expectedX, double expectedY) {
        assertEquals(expectedX, actual.x, 1e-12);
        assertEquals(expectedY, actual.y, 1e-12);
    }
}
