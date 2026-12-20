package com.angellight.spacegame.physics;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import com.angellight.spacegame.math.Vec3;
import com.angellight.spacegame.math.VectorMath;

/** Checks conservation over multiple revolutions in an inclined plane. */
class InclinedOrbitTest {
    @Test
    void equalMassBinaryRetainsItsInclinedOrbit() {
        PhysicsTestWorld world = new PhysicsTestWorld();
        double mass = 1e10;
        double separation = 1e4;
        double speed = Math.sqrt(Constants.GravitationalConstant * 2 * mass / separation);
        TestPhysicalBody first = new TestPhysicalBody(world.ids, mass);
        TestPhysicalBody second = new TestPhysicalBody(world.ids, mass);
        first.setPosition(new Vec3(-0.3 * separation, 0, -0.4 * separation));
        second.setPosition(new Vec3(0.3 * separation, 0, 0.4 * separation));
        first.setVelocity(new Vec3(0, -speed / 2, 0));
        second.setVelocity(new Vec3(0, speed / 2, 0));
        world.spawn(first);
        world.spawn(second);
        GravitySolver gravity = new GravitySolver(world.bodies, world.identities);
        PhysicsSolver physics = new PhysicsSolver(world.bodies, world.identities);
        double period = 2 * Math.PI * separation / speed;
        double initialEnergy = energy(first, second);
        Vec3 initialMomentum = angularMomentum(first, second);
        for (int step = 0; step < 4000; step++) {
            gravity.updateForces();
            gravity.captureCelestialAccelerations(world.bodies);
            physics.update(period / 2000);
            gravity.correctCelestialVelocities(world.bodies, period / 2000);
        }
        double relativeEnergyError = Math.abs((energy(first, second) - initialEnergy) / initialEnergy);
        double relativeMomentumError = VectorMath.distance(angularMomentum(first, second), initialMomentum) / initialMomentum.length();
        assertTrue(relativeEnergyError < 1e-6, "energy drift " + relativeEnergyError);
        assertTrue(relativeMomentumError < 1e-10, "angular momentum drift " + relativeMomentumError);
        assertTrue(Math.abs(second.getPosition().x) > 0 && Math.abs(second.getPosition().z) > 0);
    }

    private static double energy(PhysicalBody first, PhysicalBody second) {
        double kinetic = 0.5 * first.getMass() * first.getVelocity().dot(first.getVelocity())
                + 0.5 * second.getMass() * second.getVelocity().dot(second.getVelocity());
        return kinetic - Constants.GravitationalConstant * first.getMass() * second.getMass()
                / VectorMath.distance(first.getPosition(), second.getPosition());
    }

    private static Vec3 angularMomentum(PhysicalBody first, PhysicalBody second) {
        return VectorMath.add(VectorMath.scale(VectorMath.cross(first.getPosition(), first.getVelocity()), first.getMass()),
                VectorMath.scale(VectorMath.cross(second.getPosition(), second.getVelocity()), second.getMass()));
    }
}
