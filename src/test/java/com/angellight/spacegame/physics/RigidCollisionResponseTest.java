package com.angellight.spacegame.physics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import com.angellight.spacegame.IDGenerator;
import com.angellight.spacegame.geometry.Circle;
import com.angellight.spacegame.geometry.OrientedBox;
import com.angellight.spacegame.math.Angle2D;
import com.angellight.spacegame.math.Vec2;

/** Verifies normal impulse response, conservation, energy and frame-safe velocity updates. */
class RigidCollisionResponseTest {
    @Test
    void elasticEqualMassesExchangeVelocityAndConserveMomentumAndEnergy() {
        World world = new World();
        PhysicalBody a = world.circle(1, 0, 0, 1, 1);
        PhysicalBody b = world.circle(1, 2, 0, 0, 1);
        world.registry.bodies.add(a);
        world.registry.bodies.add(b);
        double initialMomentum = linearMomentumX(a, b);
        double initialEnergy = kineticEnergy(a) + kineticEnergy(b);

        RigidCollisionResponse.Result result = world.response.resolve(world.registry, world.touchingContact(a, b));

        assertTrue(result.applied());
        assertEquals(1, result.impulseMagnitude(), 1e-10);
        assertEquals(0, a.getVelocity().x, 1e-10);
        assertEquals(1, b.getVelocity().x, 1e-10);
        assertEquals(initialMomentum, linearMomentumX(a, b), 1e-10);
        assertEquals(initialEnergy, kineticEnergy(a) + kineticEnergy(b), 1e-10);
    }

    @Test
    void inelasticUnequalMassesShareVelocityAndLoseTheExpectedEnergy() {
        World world = new World();
        PhysicalBody a = world.circle(2, 0, 0, 3, 0);
        PhysicalBody b = world.circle(1, 2, 0, 0, 0);
        world.registry.bodies.add(a);
        world.registry.bodies.add(b);
        double initialMomentum = linearMomentumX(a, b);
        double initialEnergy = kineticEnergy(a) + kineticEnergy(b);

        RigidCollisionResponse.Result result = world.response.resolve(world.registry, world.touchingContact(a, b));

        assertTrue(result.applied());
        assertEquals(2, a.getVelocity().x, 1e-10);
        assertEquals(2, b.getVelocity().x, 1e-10);
        assertEquals(initialMomentum, linearMomentumX(a, b), 1e-10);
        assertEquals(6, kineticEnergy(a) + kineticEnergy(b), 1e-10);
        assertEquals(3, initialEnergy - kineticEnergy(a) - kineticEnergy(b), 1e-10);
    }

    @Test
    void elasticUnequalMassesMatchTheOneDimensionalImpactSolution() {
        World world = new World();
        PhysicalBody a = world.circle(2, 0, 0, 3, 1);
        PhysicalBody b = world.circle(1, 2, 0, 0, 1);
        world.registry.bodies.add(a);
        world.registry.bodies.add(b);
        double initialEnergy = kineticEnergy(a) + kineticEnergy(b);

        world.response.resolve(world.registry, world.touchingContact(a, b));

        assertEquals(1, a.getVelocity().x, 1e-10);
        assertEquals(4, b.getVelocity().x, 1e-10);
        assertEquals(initialEnergy, kineticEnergy(a) + kineticEnergy(b), 1e-10);
    }

    @Test
    void offCenterElasticImpactCreatesSpinAndConservesAngularMomentumAndEnergyChange() {
        World world = new World();
        PhysicalBody a = new PhysicalBody(world.ids, 2);
        a.setMomentOfInertia(2);
        a.setCollider(new Collider(new OrientedBox(1, 1)));
        a.getCollider().setFriction(0, 0);
        a.getCollider().setMaterial(new CollisionMaterial(0, 0, 0, false, 1));
        a.setVelocity(1, 0);
        PhysicalBody b = world.circle(1, 1.5, 0.5, 0, 1);
        b.setCollider(new Collider(new Circle(0.5)));
        b.getCollider().setFriction(0, 0);
        b.getCollider().setMaterial(new CollisionMaterial(0, 0, 0, false, 1));
        world.registry.bodies.add(a);
        world.registry.bodies.add(b);
        RigidCollisionDetector.Contact contact = world.touchingContact(a, b);
        double initialAngularMomentum = angularMomentum(a) + angularMomentum(b);
        double initialEnergy = kineticEnergy(a) + kineticEnergy(b);
        double denominator = 1 / a.getMass() + 1 / b.getMass();
        double armA = contact.pointY() - a.getPosition().y;
        double armB = contact.pointY() - b.getPosition().y;
        denominator += armA * armA / a.getMomentOfInertia() + armB * armB / b.getMomentOfInertia();

        RigidCollisionResponse.Result result = world.response.resolve(world.registry, contact);

        assertTrue(result.applied());
        assertNotEquals(0, a.getAngularVelocity(), 1e-10);
        assertEquals(initialAngularMomentum, angularMomentum(a) + angularMomentum(b), 1e-9);
        assertEquals(-2 * result.normalSpeedBefore() / denominator, result.impulseMagnitude(), 1e-10);
        assertEquals(initialEnergy, kineticEnergy(a) + kineticEnergy(b), 1e-9);
    }

    @Test
    void staticImpactFrictionCapturesSmallTangentialSlipWithinItsCoulombLimit() {
        World world = new World();
        PhysicalBody a = world.circle(1, 0, 0, 1, 1);
        PhysicalBody b = world.circle(1, 2, 0, 0, 1);
        a.getCollider().setFriction(0.8, 0.4);
        b.getCollider().setFriction(0.8, 0.4);
        b.setVelocity(0, 0.02);
        world.registry.bodies.add(a);
        world.registry.bodies.add(b);
        RigidCollisionDetector.Contact contact = world.touchingContact(a, b);
        double initialAngularMomentum = angularMomentum(a) + angularMomentum(b);
        double initialEnergy = kineticEnergy(a) + kineticEnergy(b);

        RigidCollisionResponse.Result result = world.response.resolve(world.registry, contact);

        assertTrue(result.applied());
        assertEquals(0, relativeTangentSpeed(contact), 1e-10);
        assertEquals(initialAngularMomentum, angularMomentum(a) + angularMomentum(b), 1e-9);
        assertTrue(kineticEnergy(a) + kineticEnergy(b) <= initialEnergy + 1e-10);
    }

    @Test
    void kineticImpactFrictionOpposesSlipTransfersAngularMomentumAndDissipatesEnergy() {
        World world = new World();
        PhysicalBody a = world.circle(1, 0, 0, 1, 1);
        PhysicalBody b = world.circle(1, 2, 0, 0, 1);
        a.getCollider().setFriction(0.8, 0.4);
        b.getCollider().setFriction(0.8, 0.4);
        b.setVelocity(0, 4);
        world.registry.bodies.add(a);
        world.registry.bodies.add(b);
        RigidCollisionDetector.Contact contact = world.touchingContact(a, b);
        double initialMomentumX = linearMomentumX(a, b);
        double initialAngularMomentum = angularMomentum(a) + angularMomentum(b);
        double initialEnergy = kineticEnergy(a) + kineticEnergy(b);
        double initialSlip = relativeTangentSpeed(contact);

        RigidCollisionResponse.Result result = world.response.resolve(world.registry, contact);

        assertTrue(result.applied());
        assertTrue(Math.abs(relativeTangentSpeed(contact)) < Math.abs(initialSlip));
        assertTrue(Math.abs(a.getAngularVelocity()) + Math.abs(b.getAngularVelocity()) > 0);
        assertEquals(initialMomentumX, linearMomentumX(a, b), 1e-9);
        assertEquals(initialAngularMomentum, angularMomentum(a) + angularMomentum(b), 1e-9);
        assertTrue(kineticEnergy(a) + kineticEnergy(b) < initialEnergy, "Kinetic friction must dissipate relative motion energy");
    }

    @Test
    void separatingContactDoesNotReceiveAnImpulse() {
        World world = new World();
        PhysicalBody a = world.circle(1, 0, 0, 0, 1);
        PhysicalBody b = world.circle(1, 2, 0, 1, 1);
        world.registry.bodies.add(a);
        world.registry.bodies.add(b);
        RigidCollisionResponse.Result result = world.response.resolve(world.registry, world.touchingContact(a, b));

        assertFalse(result.applied());
        assertEquals(0, result.impulseMagnitude(), 0);
        assertEquals(0, a.getVelocity().x, 0);
        assertEquals(1, b.getVelocity().x, 0);
    }

    @Test
    void collisionBetweenDifferentMovingRotatingFramesUsesWorldAxes() {
        World world = new World();
        PhysicalBody parentA = new PhysicalBody(world.ids, 10);
        parentA.setPosition(-20, 4);
        parentA.setVelocity(3, 1);
        parentA.setHeading(new Angle2D(0.7));
        parentA.setAngularVelocity(0.2);
        PhysicalBody parentB = new PhysicalBody(world.ids, 10);
        parentB.setPosition(20, -5);
        parentB.setVelocity(-2, 2);
        parentB.setHeading(new Angle2D(-0.4));
        parentB.setAngularVelocity(-0.15);
        PhysicalBody a = world.circle(1, 0, 0, 1, 1);
        PhysicalBody b = world.circle(1, 2, 0, 0, 1);
        a.setReferenceFrame(parentA.getCoordinateFrame());
        b.setReferenceFrame(parentB.getCoordinateFrame());
        a.setPosition(0, 0);
        b.setPosition(2, 0);
        a.setVelocity(1, 0);
        b.setVelocity(0, 0);
        world.registry.bodies.add(parentA);
        world.registry.bodies.add(b);
        world.registry.bodies.add(parentB);
        world.registry.bodies.add(a);

        world.response.resolve(world.registry, world.touchingContact(a, b));

        assertEquals(0, a.getVelocity().x, 1e-9);
        assertEquals(1, b.getVelocity().x, 1e-9);
        assertEquals(3, parentA.getVelocity().x, 0);
        assertEquals(-2, parentB.getVelocity().x, 0);
    }

    @Test
    void parentImpulsePreservesUninvolvedChildWorldVelocity() {
        World world = new World();
        PhysicalBody parent = world.circle(1, 0, 0, 1, 0);
        PhysicalBody child = new PhysicalBody(world.ids, 1);
        child.setReferenceFrame(parent.getCoordinateFrame());
        child.setPosition(5, 0);
        child.setVelocity(1.5, 0);
        PhysicalBody other = world.circle(1, 2, 0, 0, 0);
        world.registry.bodies.add(child);
        world.registry.bodies.add(other);
        world.registry.bodies.add(parent);

        world.response.resolve(world.registry, world.touchingContact(parent, other));

        assertEquals(0.5, parent.getVelocity().x, 1e-10);
        assertEquals(1.5, child.getVelocity().x, 1e-10);
        assertEquals(0.5, other.getVelocity().x, 1e-10);
    }

    private static double linearMomentumX(PhysicalBody a, PhysicalBody b) {
        return a.getMass() * a.getVelocity().x + b.getMass() * b.getVelocity().x;
    }

    private static double kineticEnergy(PhysicalBody body) {
        Vec2 velocity = body.getVelocity();
        return 0.5 * body.getMass() * (velocity.x * velocity.x + velocity.y * velocity.y)
                + 0.5 * body.getMomentOfInertia() * body.getAngularVelocity() * body.getAngularVelocity();
    }

    private static double angularMomentum(PhysicalBody body) {
        Vec2 position = body.getPosition();
        Vec2 velocity = body.getVelocity();
        return body.getMass() * (position.x * velocity.y - position.y * velocity.x)
                + body.getMomentOfInertia() * body.getAngularVelocity();
    }

    private static double relativeTangentSpeed(RigidCollisionDetector.Contact contact) {
        PhysicalBody a = contact.a();
        PhysicalBody b = contact.b();
        Vec2 positionA = a.getPosition();
        Vec2 positionB = b.getPosition();
        Vec2 velocityA = a.getVelocity();
        Vec2 velocityB = b.getVelocity();
        double armAX = contact.pointX() - positionA.x;
        double armAY = contact.pointY() - positionA.y;
        double armBX = contact.pointX() - positionB.x;
        double armBY = contact.pointY() - positionB.y;
        double pointAX = velocityA.x - a.getAngularVelocity() * armAY;
        double pointAY = velocityA.y + a.getAngularVelocity() * armAX;
        double pointBX = velocityB.x - b.getAngularVelocity() * armBY;
        double pointBY = velocityB.y + b.getAngularVelocity() * armBX;
        return (pointBX - pointAX) * -contact.normalY() + (pointBY - pointAY) * contact.normalX();
    }

    private static final class World {
        private final IDGenerator ids = new IDGenerator();
        private final PhysicsRegistry registry = new PhysicsRegistry(ids);
        private final RigidCollisionDetector detector = new RigidCollisionDetector();
        private final RigidCollisionResponse response = new RigidCollisionResponse();

        private PhysicalBody circle(double mass, double x, double y, double velocityX, double restitution) {
            PhysicalBody body = new PhysicalBody(ids, mass);
            body.setCollider(new Collider(new Circle(1)));
            body.getCollider().setMaterial(new CollisionMaterial(0, 0, 0, false, restitution));
            body.setPosition(x, y);
            body.setVelocity(velocityX, 0);
            return body;
        }

        private RigidCollisionDetector.Contact touchingContact(PhysicalBody a, PhysicalBody b) {
            return detector.query(a, MotionTrajectory.capture(a), b, MotionTrajectory.capture(b), 0).orElseThrow();
        }
    }
}
