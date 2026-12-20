package com.angellight.spacegame.physics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.fail;

import org.junit.jupiter.api.Test;

import com.angellight.spacegame.IDGenerator;
import com.angellight.spacegame.geometry.CompoundGeometry;
import com.angellight.spacegame.geometry.Sphere;
import com.angellight.spacegame.math.Quaternion;
import com.angellight.spacegame.math.Vec3;
import com.angellight.spacegame.math.VectorMath;

/** Protects barycentric state and recursive velocity changes without changing internal motion. */
class OrbitalSystemTest {
    private static final IDGenerator TEST_IDS = new IDGenerator();

    @Test
    void stateUsesCurrentMemberMassesAndReturnsIndependentSnapshots() {
        TestPhysicalBody first = createBody(6, 10, -5, 1, -3);
        TestPhysicalBody second = createBody(2, -2, 7, -7, 5);
        OrbitalBody[] members = { first, second };
        OrbitalSystem system = new OrbitalSystem(members);
        members[0] = second;

        assertEquals(8, system.getMass());
        assertVector(system.getOrbitalPosition(), 7, -2);
        assertVector(system.getOrbitalVelocity(), -1, -1);
        Vec3 position = system.getOrbitalPosition();
        Vec3 velocity = system.getOrbitalVelocity();
        position.x = 999;
        velocity.y = 999;
        assertVector(system.getOrbitalPosition(), 7, -2);
        assertVector(system.getOrbitalVelocity(), -1, -1);

        first.setMass(2);
        second.setPosition(new Vec3(-6, 9, 0));
        second.setOrbitalVelocity(new Vec3(-5, 7, 0));
        assertEquals(4, system.getMass());
        assertVector(system.getOrbitalPosition(), 2, 2);
        assertVector(system.getOrbitalVelocity(), -2, 2);
    }

    @Test
    void nestedVelocityChangeAppliesOneCommonDeltaAndPreservesAllRelativeMotion() {
        TestPhysicalBody star = createBody(20, -10, 0, 5, -1);
        TestPhysicalBody planet = createBody(3, 5, 2, -4, 7);
        TestPhysicalBody moon = createBody(1, 9, 3, 8, -5);
        OrbitalSystem planetMoon = new OrbitalSystem(planet, moon);
        OrbitalSystem system = new OrbitalSystem(star, planetMoon);
        assertEquals(24, system.getMass());
        assertVector(system.getOrbitalPosition(), -22d / 3, 0.375);
        assertVector(system.getOrbitalVelocity(), 4, -1d / 6);

        system.setOrbitalVelocity(new Vec3(-2, 3, 0));
        assertVector(system.getOrbitalVelocity(), -2, 3);
        assertVector(star.getOrbitalVelocity(), -1, 13d / 6);
        assertVector(planet.getOrbitalVelocity(), -10, 61d / 6);
        assertVector(moon.getOrbitalVelocity(), 2, -11d / 6);
        assertVector(VectorMath.subtract(moon.getOrbitalVelocity(), planet.getOrbitalVelocity()), 12, -12);
        assertVector(VectorMath.subtract(planet.getOrbitalVelocity(), star.getOrbitalVelocity()), -9, 8);
        assertVector(planetMoon.getOrbitalVelocity(), -7, 43d / 6);
        assertVector(star.getOrbitalPosition(), -10, 0);
        assertVector(planet.getOrbitalPosition(), 5, 2);
        assertVector(moon.getOrbitalPosition(), 9, 3);
        assertEquals(24, system.getMass());
    }

    @Test
    void physicalBodyOrbitalStateUsesItsCenterOfMass() {
        TestPhysicalBody body = createBody(2, 5, 6, 0, 0);
        body.setMassGeometry(new CompoundGeometry(java.util.List.of(new CompoundGeometry.Part(new Sphere(1), new Vec3(2,0,0), new Quaternion()))));
        body.setOrientation(SpatialTestSupport.rotation(0, 0, Math.PI / 2));
        body.setAngularVelocity(new Vec3(0, 0, 2));
        assertVector(body.getOrbitalPosition(), 5, 8);
        body.setOrbitalVelocity(new Vec3(3, 4, 0));
        assertVector(body.getOrbitalVelocity(), 3, 4);
        assertVector(body.getVelocity(), 7, 4);
    }

    @Test
    void emptyAndOverlappingGroupsAreRejectedRatherThanCountingOrShiftingABodyTwice() {
        TestPhysicalBody first = createBody(10, 0, 0, 0, 0);
        TestPhysicalBody second = createBody(1, 0, 0, 0, 0);
        TestPhysicalBody third = createBody(1000, 0, 0, 0, 0);
        assertRejected();
        assertRejected(first, first);
        assertRejected(new OrbitalSystem(first, second), second);
        assertRejected(new OrbitalSystem(first, second), new OrbitalSystem(second, third));
        assertVector(first.getOrbitalVelocity(), 0, 0);
        assertVector(second.getOrbitalVelocity(), 0, 0);
    }

    private static void assertRejected(OrbitalBody... members) {
        try {
            new OrbitalSystem(members);
            fail("An empty or overlapping orbital system must be rejected");
        } catch (IllegalArgumentException expected) {
            // A body must be represented exactly once within an aggregate hierarchy.
        }
    }

    private static TestPhysicalBody createBody(double mass, double x, double y, double vx, double vy) {
        TestPhysicalBody body = new TestPhysicalBody(TEST_IDS, mass);
        body.setPosition(new Vec3(x, y, 0));
        body.setVelocity(new Vec3(vx, vy, 0));
        return body;
    }

    private static void assertVector(Vec3 actual, double x, double y) {
        assertEquals(x, actual.x, 1e-12);
        assertEquals(y, actual.y, 1e-12);
    }
}
