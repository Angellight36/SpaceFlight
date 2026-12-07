package com.angellight.spacegame.physics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import com.angellight.spacegame.IDGenerator;
import com.angellight.spacegame.geometry.Circle;

/** Verifies continuous event progression through a caller-sized rigid-physics interval. */
class RigidCollisionAdvancerTest {
    @Test
    void highSpeedProjectileCannotTunnelThroughTarget() {
        World world = new World();
        PhysicalBody projectile = world.circle(0.05, -10, 0, 300, 0.03, 1);
        PhysicalBody target = world.circle(10, 0, 0, 0, 1, 1);
        world.add(projectile, target);
        Collider.EffectiveGeometry projectileGeometry = projectile.getCollider().getEffectiveGeometry();
        Collider.EffectiveGeometry targetGeometry = target.getCollider().getEffectiveGeometry();

        int impacts = world.advancer.advance(0.1).impactsApplied();

        assertEquals(1, impacts);
        assertTrue(projectile.getPosition().x < target.getPosition().x);
        assertTrue(projectile.getVelocity().x < 0);
        assertTrue(target.getVelocity().x > 0);
        assertEquals(0, projectile.getAccumulatedForce().x, 0);
        assertEquals(0, target.getAccumulatedForce().x, 0);
        assertEquals(projectileGeometry, projectile.getCollider().getEffectiveGeometry());
        assertEquals(targetGeometry, target.getCollider().getEffectiveGeometry());
    }

    @Test
    void separatingContactDoesNotHideLaterCollision() {
        World world = new World();
        PhysicalBody a = world.circle(1, 0, 0, -1, 1, 1);
        PhysicalBody b = world.circle(1, 2, 0, 2, 1, 1);
        PhysicalBody c = world.circle(1, 6, 0, 0, 1, 1);
        world.add(a, b, c);

        int impacts = world.advancer.advance(1.5).impactsApplied();

        assertEquals(1, impacts);
        assertEquals(-1, a.getVelocity().x, 1e-9);
        assertEquals(0, b.getVelocity().x, 1e-9);
        assertEquals(2, c.getVelocity().x, 1e-9);
        assertEquals(4, b.getPosition().x, 1e-9);
        assertEquals(7, c.getPosition().x, 1e-9);
    }

    @Test
    void processesSeveralImpactsInsideOneInterval() {
        World world = new World();
        PhysicalBody projectile = world.circle(1, -4, 0, 10, 0.5, 1);
        PhysicalBody first = world.circle(1, 0, 0, 0, 0.5, 1);
        PhysicalBody second = world.circle(1, 4, 0, 0, 0.5, 1);
        world.add(projectile, first, second);

        int impacts = world.advancer.advance(1).impactsApplied();

        assertEquals(2, impacts);
        assertEquals(0, projectile.getVelocity().x, 1e-9);
        assertEquals(0, first.getVelocity().x, 1e-9);
        assertEquals(10, second.getVelocity().x, 1e-9);
        assertEquals(-1, projectile.getPosition().x, 1e-8);
        assertEquals(3, first.getPosition().x, 1e-8);
        assertEquals(8, second.getPosition().x, 1e-8);
    }

    @Test
    void resolvesSeveralImpactsAtTheSameInstantWithoutBlockingProgress() {
        World world = new World();
        PhysicalBody left = world.circle(1, -1, 0, 1, 0.5, 1);
        PhysicalBody middle = world.circle(1, 0, 0, 0, 0.5, 1);
        PhysicalBody right = world.circle(1, 1, 0, -1, 0.5, 1);
        world.add(left, middle, right);

        int impacts = world.advancer.advance(0.25).impactsApplied();

        assertEquals(2, impacts);
        assertEquals(-1, left.getVelocity().x, 1e-8);
        assertEquals(0, middle.getVelocity().x, 1e-8);
        assertEquals(1, right.getVelocity().x, 1e-8);
        assertEquals(1, 0.5 * (left.getVelocity().x * left.getVelocity().x + right.getVelocity().x * right.getVelocity().x), 1e-9);
        assertEquals(-1.25, left.getPosition().x, 1e-9);
        assertEquals(0, middle.getPosition().x, 1e-9);
        assertEquals(1.25, right.getPosition().x, 1e-9);
    }

    @Test
    void resolvesImpactsSeparatedByLessThanAMicrosecond() {
        World world = new World();
        PhysicalBody left = world.circle(1, -1, 0, 1, 0.5, 1);
        PhysicalBody middle = world.circle(1, 0, 0, 0, 0.5, 1);
        PhysicalBody right = world.circle(1, 1.000001, 0, -1, 0.5, 1);
        world.add(left, middle, right);

        int impacts = world.advancer.advance(0.25).impactsApplied();

        assertEquals(3, impacts);
        assertEquals(-1, left.getVelocity().x, 1e-9);
        assertEquals(0, middle.getVelocity().x, 1e-9);
        assertEquals(1, right.getVelocity().x, 1e-9);
        assertEquals(-1.249999, left.getPosition().x, 2e-8);
        assertEquals(0, middle.getPosition().x, 2e-8);
        assertEquals(1.25, right.getPosition().x, 2e-8);
    }

    @Test
    void preservesExternalForceAndTorqueAcrossAnInterruptedTrajectory() {
        World world = new World();
        PhysicalBody accelerated = world.circle(1, 0, 0, 0, 1, 1);
        accelerated.setMomentOfInertia(2);
        PhysicalBody target = world.circle(1, 4, 0, 0, 1, 1);
        accelerated.getCollider().setFriction(0, 0);
        target.getCollider().setFriction(0, 0);
        accelerated.addForce(2, 0);
        accelerated.addTorque(2);
        world.add(accelerated, target);

        int impacts = world.advancer.advance(2).impactsApplied();

        double remaining = 2 - Math.sqrt(2);
        assertEquals(1, impacts);
        assertEquals(2 * remaining, accelerated.getVelocity().x, 3e-9);
        assertEquals(2 * Math.sqrt(2), target.getVelocity().x, 3e-9);
        assertEquals(2 + remaining * remaining, accelerated.getPosition().x, 1e-8);
        assertEquals(4 + 2 * Math.sqrt(2) * remaining, target.getPosition().x, 1e-8);
        assertEquals(2, accelerated.getAngularVelocity(), 1e-10);
        assertEquals(2, accelerated.getHeading().getTheta(), 1e-9);
        assertEquals(0, accelerated.getAccumulatedForce().x, 0);
        assertEquals(0, accelerated.getAccumulatedTorque(), 0);
    }

    @Test
    void correctsInitialOverlapsWithoutAddingKineticEnergy() {
        World world = new World();
        PhysicalBody a = world.circle(1, 0, 0, 0, 1, 1);
        PhysicalBody b = world.circle(1, 1, 0, -1, 1, 1);
        world.add(a, b);

        int impacts = world.advancer.advance(0.1).impactsApplied();

        assertEquals(0, impacts);
        assertEquals(-0.5, a.getVelocity().x, 1e-9);
        assertEquals(-0.5, b.getVelocity().x, 1e-9);
        assertTrue(b.getPosition().x - a.getPosition().x >= 2 - 1e-7);
        assertEquals(0.25, 0.5 * (a.getVelocity().x * a.getVelocity().x + b.getVelocity().x * b.getVelocity().x), 1e-9);
    }

    @Test
    void moreThanTheFormerNearZeroEventLimitStillAdvancesTheRemainingInterval() {
        World world = new World();
        PhysicalBody frontier = null;
        for (int index = 0; index < 130; index++) {
            PhysicalBody body = world.circle(1, index * 1.0000001, 0, index == 0 ? 1 : 0, 0.5, 1);
            if (index == 129) {
                frontier = body;
            }
            world.add(body);
        }

        RigidCollisionAdvancer.AdvanceResult result = world.advancer.advance(0.0000135);

        assertEquals(129, result.impactsApplied());
        assertEquals(RigidCollisionAdvancer.LimitReason.NONE, result.limitReason());
        assertEquals(0, result.uncheckedCollisionSeconds(), 0);
        assertTrue(frontier.getPosition().x > 129.0000129, "frontier x=" + frontier.getPosition().x + " v=" + frontier.getVelocity().x);
        assertTrue(frontier.getVelocity().x > 0, "frontier x=" + frontier.getPosition().x + " v=" + frontier.getVelocity().x);
        assertEquals(0, frontier.getAccumulatedForce().x, 0);
    }

    private static final class World {
        private final IDGenerator ids = new IDGenerator();
        private final PhysicsRegistry registry = new PhysicsRegistry(ids);
        private final RigidCollisionAdvancer advancer = new RigidCollisionAdvancer(registry);

        private PhysicalBody circle(double mass, double x, double y, double velocityX, double radius, double restitution) {
            PhysicalBody body = new PhysicalBody(ids, mass);
            body.setCollider(new Collider(new Circle(radius)));
            body.getCollider().setMaterial(new CollisionMaterial(0, 0, 0, false, restitution));
            body.setPosition(x, y);
            body.setVelocity(velocityX, 0);
            return body;
        }

        private void add(PhysicalBody... bodies) {
            for (PhysicalBody body : bodies) {
                registry.bodies.add(body);
            }
        }
    }
}
