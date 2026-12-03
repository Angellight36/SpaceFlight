package com.angellight.spacegame.physics;

import com.angellight.spacegame.IDGenerator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.fail;

import org.junit.jupiter.api.Test;

import com.angellight.spacegame.math.Vec2;
import com.angellight.spacegame.math.VectorMath;

/** Protects live barycentric state and recursive velocity changes without altering internal motion. */
class OrbitalSystemTest {
    private static final IDGenerator TEST_IDS = new IDGenerator();

    @Test
    void stateUsesCurrentMemberMassesAndReturnsIndependentSnapshots() {
        PhysicalBody first = createBody(6, 10, -5, 1, -3);
        PhysicalBody second = createBody(2, -2, 7, -7, 5);
        OrbitalBody[] members = { first, second };
        OrbitalSystem system = new OrbitalSystem(members);
        members[0] = second;

        assertEquals(8, system.getMass());
        assertVector(system.getPosition(), 7, -2);
        assertVector(system.getVelocity(), -1, -1);
        Vec2 position = system.getPosition();
        Vec2 velocity = system.getVelocity();
        position.x = 999;
        velocity.y = 999;
        assertVector(system.getPosition(), 7, -2);
        assertVector(system.getVelocity(), -1, -1);

        first.setMass(2);
        second.setPosition(-6, 9);
        second.setVelocity(new Vec2(-5, 7));
        assertEquals(4, system.getMass());
        assertVector(system.getPosition(), 2, 2);
        assertVector(system.getVelocity(), -2, 2);
    }

    @Test
    void nestedVelocityChangeAppliesOneCommonDeltaAndPreservesAllRelativeMotion() {
        PhysicalBody star = createBody(20, -10, 0, 5, -1);
        PhysicalBody planet = createBody(3, 5, 2, -4, 7);
        PhysicalBody moon = createBody(1, 9, 3, 8, -5);
        OrbitalSystem planetMoon = new OrbitalSystem(planet, moon);
        OrbitalSystem system = new OrbitalSystem(star, planetMoon);
        assertEquals(24, system.getMass());
        assertVector(system.getPosition(), -22d / 3, 0.375);
        assertVector(system.getVelocity(), 4, -1d / 6);

        system.setVelocity(new Vec2(-2, 3));
        assertVector(system.getVelocity(), -2, 3);
        assertVector(star.getVelocity(), -1, 13d / 6);
        assertVector(planet.getVelocity(), -10, 61d / 6);
        assertVector(moon.getVelocity(), 2, -11d / 6);
        assertVector(VectorMath.subtract(moon.getVelocity(), planet.getVelocity()), 12, -12);
        assertVector(VectorMath.subtract(planet.getVelocity(), star.getVelocity()), -9, 8);
        assertVector(planetMoon.getVelocity(), -7, 43d / 6);
        assertVector(star.getPosition(), -10, 0);
        assertVector(planet.getPosition(), 5, 2);
        assertVector(moon.getPosition(), 9, 3);
        assertEquals(24, system.getMass());
    }

    @Test
    void emptyAndOverlappingGroupsAreRejectedRatherThanCountingOrShiftingABodyTwice() {
        PhysicalBody first = new PhysicalBody(TEST_IDS, 10);
        PhysicalBody second = new PhysicalBody(TEST_IDS, 1);
        PhysicalBody third = new PhysicalBody(TEST_IDS, 1000);
        assertRejected();
        assertRejected(first, first);
        assertRejected(new OrbitalSystem(first, second), second);
        assertRejected(new OrbitalSystem(first, second), new OrbitalSystem(second, third));
        assertVector(first.getVelocity(), 0, 0);
        assertVector(second.getVelocity(), 0, 0);
    }

    private static void assertRejected(OrbitalBody... members) {
        try {
            new OrbitalSystem(members);
            fail("An empty or overlapping orbital system must be rejected");
        } catch (IllegalArgumentException expected) {
            // A body must be represented exactly once within an aggregate hierarchy.
        }
    }

    private static PhysicalBody createBody(double mass, double x, double y, double vx, double vy) {
        PhysicalBody body = new PhysicalBody(TEST_IDS, mass);
        body.setPosition(x, y);
        body.setVelocity(vx, vy);
        return body;
    }

    private static void assertVector(Vec2 actual, double x, double y) {
        assertEquals(x, actual.x, 1e-12);
        assertEquals(y, actual.y, 1e-12);
    }
}
