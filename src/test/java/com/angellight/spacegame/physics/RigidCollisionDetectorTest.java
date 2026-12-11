package com.angellight.spacegame.physics;

// TODO [DAMAGE-REWORK] Review this code when reworking damage and collision results.

import static org.junit.jupiter.api.Assertions.*;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import com.angellight.spacegame.IDGenerator;
import com.angellight.spacegame.geometry.Circle;
import com.angellight.spacegame.geometry.OrientedBox;
import com.angellight.spacegame.geometry.ConvexPolygon;
import com.angellight.spacegame.geometry.CompoundGeometry;
import com.angellight.spacegame.geometry.Point;
import java.util.List;

/** Exercises swept rigid queries independently of collision response. */
class RigidCollisionDetectorTest {
    private final IDGenerator ids = new IDGenerator();
    private final RigidCollisionDetector detector = new RigidCollisionDetector();

    @Test
    void distinguishesInitialOverlapTouchAndSeparation() {
        PhysicalBody a = circle(0, 0);
        PhysicalBody b = circle(3, 0);
        assertTrue(query(a, b, 5).isEmpty());
        b.setPosition(1, 0);
        assertEquals(RigidCollisionDetector.Kind.OVERLAPPING, query(a, b, 1).orElseThrow().kind());
        b.setPosition(2, 0);
        assertEquals(RigidCollisionDetector.Kind.TOUCHING, query(a, b, 1).orElseThrow().kind());
        b.setVelocity(1, 0);
        assertEquals(RigidCollisionDetector.Kind.SEPARATING, query(a, b, 1).orElseThrow().kind());
        b.setVelocity(-1, 0);
        assertEquals(RigidCollisionDetector.Kind.APPROACHING, query(a, b, 1).orElseThrow().kind());
    }

    @Test
    void findsHighSpeedImpactBetweenEndpointsAndDoesNotChangeState() {
        PhysicalBody a = circle(0, 0);
        PhysicalBody b = circle(-100, 0);
        b.setVelocity(1000, 0);
        a.addForce(0, 1);
        b.addTorque(0.2);
        double originalRestitution = a.getCollider().getRestitution();
        double originalFriction = a.getCollider().getStaticFriction();
        MotionTrajectory ta = MotionTrajectory.capture(a);
        MotionTrajectory tb = MotionTrajectory.capture(b);
        RigidCollisionDetector.Contact hit = detector.query(a, ta, b, tb, 0.2).orElseThrow();
        assertEquals(0.098, hit.time(), 1e-5);
        assertEquals(-1, hit.normalX(), 1e-3);
        assertEquals(RigidCollisionDetector.Kind.APPROACHING, hit.kind());
        assertEquals(0, a.getPosition().x, 0);
        assertEquals(-100, b.getPosition().x, 0);
        assertEquals(1000, b.getVelocity().x, 0);
        assertEquals(1, a.getAccumulatedForce().y, 0);
        assertEquals(0.2, b.getAccumulatedTorque(), 0);
        assertEquals(originalRestitution, a.getCollider().getRestitution(), 0);
        assertEquals(originalFriction, a.getCollider().getStaticFriction(), 0);
    }

    @Test
    void findsAcceleratedAndGrazingContact() {
        PhysicalBody a = circle(0, 0);
        PhysicalBody b = circle(10, 0);
        b.addForce(-2, 0);
        assertEquals(Math.sqrt(8), query(a, b, 4).orElseThrow().time(), 1e-6);
        b.clearForces();
        b.setPosition(-10, 2);
        b.setVelocity(10, 0);
        assertEquals(1, query(a, b, 2).orElseThrow().time(), 1e-4);
        b.setPosition(-10, 2.01);
        assertTrue(query(a, b, 2).isEmpty());
    }

    @Test
    void findsRotatingBoxAndConvexPolygonContact() {
        PhysicalBody box = new PhysicalBody(ids, 1);
        box.setCollider(new Collider(new OrientedBox(2, 0.2)));
        box.setAngularVelocity(Math.PI / 2);
        PhysicalBody target = circle(0, 2.5);
        RigidCollisionDetector.Contact hit = query(box, target, 1).orElseThrow();
        assertTrue(hit.time() > 0 && hit.time() < 1);
        PhysicalBody polygon = new PhysicalBody(ids, 1);
        polygon.setCollider(new Collider(new ConvexPolygon(List.of(new Point(-1, -1), new Point(1, -1), new Point(0, 1)))));
        polygon.setPosition(-5, 0);
        polygon.setVelocity(10, 0);
        assertTrue(query(polygon, circle(0, 0), 1).isPresent());
    }

    @Test
    void choosesEarliestPairWithoutAdvancingTheRegistry() {
        PhysicsRegistry registry = new PhysicsRegistry(ids);
        PhysicalBody first = circle(0, 0);
        PhysicalBody far = circle(10, 0);
        PhysicalBody near = circle(5, 0);
        first.setVelocity(1, 0);
        registry.bodies.add(first);
        registry.bodies.add(far);
        registry.bodies.add(near);
        RigidCollisionDetector.Contact hit = detector.earliest(registry, 10).orElseThrow();
        assertSame(first, hit.a());
        assertSame(near, hit.b());
        assertEquals(3, hit.time(), 1e-7);
        assertEquals(0, first.getPosition().x, 0);
        assertEquals(5, near.getPosition().x, 0);
    }

    @Test
    void includesBothBodiesAccelerationAndReturnsWorldContactPoint() {
        PhysicalBody a = circle(1000, 50);
        PhysicalBody b = circle(1010, 50);
        a.setVelocity(1, 0);
        b.setVelocity(-1, 0);
        a.addForce(1, 0);
        b.addForce(-1, 0);
        RigidCollisionDetector.Contact hit = query(a, b, 3).orElseThrow();
        double expectedTime = -1 + Math.sqrt(9);
        assertEquals(expectedTime, hit.time(), 1e-7);
        assertEquals(1, hit.normalX(), 1e-10);
        assertEquals(1005, hit.pointX(), 1e-7);
        assertEquals(50, hit.pointY(), 1e-7);
    }

    @Test
    void usesExistingCompoundColliderProxyAndRejectsInactiveColliders() {
        PhysicalBody compound = new PhysicalBody(ids, 1);
        compound.setCollider(new Collider(new CompoundGeometry(List.of(new CompoundGeometry.Part(new Circle(0.5), -2, 0, 0), new CompoundGeometry.Part(new Circle(0.5), 2, 0, 0)))));
        PhysicalBody target = circle(5, 0);
        target.setVelocity(-1, 0);
        assertEquals(1.5, query(compound, target, 5).orElseThrow().time(), 1e-7);
        target.setCollider(null);
        assertTrue(query(compound, target, 5).isEmpty());
    }

    private PhysicalBody circle(double x, double y) {
        PhysicalBody body = new PhysicalBody(ids, 1);
        body.setCollider(new Collider(new Circle(1)));
        body.setPosition(x, y);
        return body;
    }

    private Optional<RigidCollisionDetector.Contact> query(PhysicalBody a, PhysicalBody b, double duration) {
        return detector.query(a, MotionTrajectory.capture(a), b, MotionTrajectory.capture(b), duration);
    }
}
