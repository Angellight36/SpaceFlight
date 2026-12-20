package com.angellight.spacegame.physics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

import com.angellight.spacegame.math.Vec3;
import com.angellight.spacegame.world.UniverseGenerator;

class GravitationalMassTest {
    @Test
    void gravityUsesGravitationalMassButIntegratesByInertialMass() {
        PhysicsTestWorld world = new PhysicsTestWorld();
        IndependentMassBody first = new IndependentMassBody(world.ids, 2, 3);
        IndependentMassBody second = new IndependentMassBody(world.ids, 5, 7);
        first.setPosition(new Vec3(0, 0, 0));
        second.setPosition(new Vec3(3, 4, 0));
        world.spawn(first);
        world.spawn(second);
        GravitySolver gravity = new GravitySolver(world.bodies, world.identities);

        gravity.updateForces();

        double fx = Constants.GravitationalConstant * 0.504;
        double fy = Constants.GravitationalConstant * 0.672;
        assertVector(first.getAccumulatedForce(), fx, fy, 1e-22);
        assertVector(second.getAccumulatedForce(), -fx, -fy, 1e-22);
        new PhysicsSolver(world.bodies, world.identities).update(0.5);
        assertVector(first.getUniverseVelocity(), fx / 4, fy / 4, 1e-22);
        assertVector(second.getUniverseVelocity(), -fx / 10, -fy / 10, 1e-22);
        assertEquals(0, 2 * first.getUniverseVelocity().x + 5 * second.getUniverseVelocity().x, 1e-22);
        assertEquals(0, 2 * first.getUniverseVelocity().y + 5 * second.getUniverseVelocity().y, 1e-22);
    }

    @Test
    void defaultGravitationalMassTracksInertialMassAndZeroMassSkipsOnlyThatPair() {
        PhysicsTestWorld world = new PhysicsTestWorld();
        TestPhysicalBody ordinary = new TestPhysicalBody(world.ids, 5);
        ordinary.setMass(7);
        TestPhysicalBody zeroGravity = new IndependentMassBody(world.ids, 2, 0);
        zeroGravity.setPosition(new Vec3(3, 4, 0));
        world.spawn(ordinary);
        world.spawn(zeroGravity);
        ordinary.applyForce(new Vec3(2, 3, 0));
        zeroGravity.applyForce(new Vec3(4, 5, 0));
        new GravitySolver(world.bodies, world.identities).updateForces();
        assertEquals(7, ordinary.getGravitationalMass());
        assertVector(ordinary.getAccumulatedForce(), 2, 3, 1e-12);
        assertVector(zeroGravity.getAccumulatedForce(), 4, 5, 1e-12);
    }

    @Test
    void gravityUsesLocalSeparationBeneathADistantRotatedParent() {
        PhysicsTestWorld world = new PhysicsTestWorld();
        TestPhysicalBody parent = new IndependentMassBody(world.ids, 1, 0);
        parent.setPosition(new Vec3(1e18, -1e18, 0));
        parent.setOrientation(SpatialTestSupport.rotation(0, 0, 0.7));
        world.spawn(parent);
        TestPhysicalBody first = new TestPhysicalBody(world.ids, 2);
        first.setOrientation(SpatialTestSupport.rotation(0, 0, 0.4));
        world.spawn(first, parent.getID());
        TestPhysicalBody second = new TestPhysicalBody(world.ids, 3);
        second.setPosition(new Vec3(1.5, 0, 0));
        second.setOrientation(SpatialTestSupport.rotation(0, 0, -0.6));
        world.spawn(second, parent.getID());

        new GravitySolver(world.bodies, world.identities).updateForces();

        double expected = Constants.GravitationalConstant * 6 / (1.5 * 1.5);
        assertVector(first.getAccumulatedForce(), expected, 0, 1e-24);
        assertVector(second.getAccumulatedForce(), -expected, 0, 1e-24);
    }

    @Test
    void nonfiniteGravitationalMassIsRejectedWithoutContaminatingLoads() {
        PhysicsTestWorld world = new PhysicsTestWorld();
        IndependentMassBody invalid = new IndependentMassBody(world.ids, 2, Double.NaN);
        TestPhysicalBody ordinary = new TestPhysicalBody(world.ids, 5);
        ordinary.setPosition(new Vec3(3, 4, 0));
        world.spawn(invalid);
        world.spawn(ordinary);
        GravitySolver gravity = new GravitySolver(world.bodies, world.identities);

        assertThrows(IllegalStateException.class, new Executable() {
            @Override
            public void execute() {
                gravity.updateForces();
            }
        });
        assertVector(invalid.getAccumulatedForce(), 0, 0, 0);
        assertVector(ordinary.getAccumulatedForce(), 0, 0, 0);
    }

    @Test
    void circularSetupRejectsMismatchedReportedMassBeforeChangingVelocity() {
        TestPhysicalBody ordinary = new TestPhysicalBody(new com.angellight.spacegame.IDGenerator(), 6);
        ordinary.setVelocity(new Vec3(3, 4, 0));
        IndependentMassBody exotic = new IndependentMassBody(new com.angellight.spacegame.IDGenerator(), 2, 3);
        exotic.setPosition(new Vec3(10, 0, 0));

        assertThrows(IllegalArgumentException.class, new Executable() {
            @Override
            public void execute() {
                UniverseGenerator.initOrbit(ordinary, exotic);
            }
        });

        assertVector(ordinary.getVelocity(), 3, 4, 0);
        assertVector(exotic.getVelocity(), 0, 0, 0);
    }

    private static void assertVector(Vec3 actual, double x, double y, double tolerance) {
        assertEquals(x, actual.x, tolerance);
        assertEquals(y, actual.y, tolerance);
    }

    private static final class IndependentMassBody extends TestPhysicalBody {
        private final double gravitationalMass;

        private IndependentMassBody(com.angellight.spacegame.IDGenerator identification, double inertialMass, double gravitationalMass) {
            super(identification, inertialMass);
            this.gravitationalMass = gravitationalMass;
        }

        @Override
        public double getGravitationalMass() {
            return gravitationalMass;
        }
    }
}
