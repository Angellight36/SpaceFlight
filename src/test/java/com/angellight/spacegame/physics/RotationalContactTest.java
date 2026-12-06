package com.angellight.spacegame.physics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import com.angellight.spacegame.IDGenerator;
import com.angellight.spacegame.geometry.Circle;
import com.angellight.spacegame.geometry.Geometry;
import com.angellight.spacegame.geometry.OrientedBox;

class RotationalContactTest {
    @Test
    void stationaryCentersCanCollideDuringAFullRevolution() {
        Sample coarse = spinningImpact(1, false);
        Sample reduced = spinningImpact(24, false);
        Sample reverse = spinningImpact(24, true);
        assertTrue(Math.hypot(coarse.vx, coarse.vy) > 0.25, "A rotating corner reaches the second body between samples");
        assertEquals(coarse.vx, reduced.vx, 1e-5);
        assertEquals(coarse.vy, reduced.vy, 1e-5);
        assertEquals(reduced, reverse);
    }

    private static Sample spinningImpact(int steps, boolean reverse) {
        IDGenerator ids = new IDGenerator();
        PhysicsRegistry registry = new PhysicsRegistry(ids);
        PhysicalBody a = body(ids, new OrientedBox(2, 0.1), 2, 0, 0, 0, 1);
        PhysicalBody b = body(ids, new Circle(0.25), 2, 0, 1.6, 0, 1);
        a.setAngularVelocity(2 * Math.PI);
        if (reverse) {
            registry.bodies.add(b);
            registry.bodies.add(a);
        } else {
            registry.bodies.add(a);
            registry.bodies.add(b);
        }
        double initial = energy(a) + energy(b);
        double angular = angularMomentum(a) + angularMomentum(b);
        var solver = new CollisionSolver(registry);
        for (int i = 0; i < steps; i++) solver.advance(1d / steps);
        assertEquals(0, a.getMass() * a.getVelocity().x + b.getMass() * b.getVelocity().x, 1e-9);
        assertEquals(0, a.getMass() * a.getVelocity().y + b.getMass() * b.getVelocity().y, 1e-9);
        assertEquals(initial, energy(a) + energy(b), 1e-6);
        assertEquals(angular, angularMomentum(a) + angularMomentum(b), 1e-6);
        return new Sample(b.getVelocity().x, b.getVelocity().y, a.getAngularVelocity());
    }

    @Test
    void offCenterPolygonCollisionTransfersAngularMomentumAndReportsItsContactPoint() {
        IDGenerator ids = new IDGenerator();
        PhysicsRegistry registry = new PhysicsRegistry(ids);
        PhysicalBody a = body(ids, new OrientedBox(1, 0.25), 2, 0, 0, 0, 1);
        PhysicalBody b = body(ids, new OrientedBox(0.2, 0.25), 1, 1.7, 0.45, 0, 1);
        a.setVelocity(4, 0);
        registry.bodies.add(a);
        registry.bodies.add(b);
        var solver = new CollisionSolver(registry);
        solver.beginUpdate(true);
        solver.advance(0.1251);
        assertTrue(a.getAngularVelocity() > 0.1, "a omega " + a.getAngularVelocity());
        assertTrue(b.getAngularVelocity() > 0.1, "b omega " + b.getAngularVelocity());
        assertEquals(8, a.getMass() * a.getVelocity().x + b.getMass() * b.getVelocity().x, 1e-9);
        assertEquals(0, angularMomentum(a) + angularMomentum(b), 1e-7);
        assertEquals(16, energy(a) + energy(b), 1e-7);
        var diagnostic = solver.captureDiagnostics().get(a.getID()).contacts().get(0);
        assertEquals(0.225, diagnostic.pointOffset().y(), 1e-8);
        assertTrue(diagnostic.rigidImpulse().length() > 0);
    }

    @Test
    void compliantOffCenterImpactStoresAndReturnsRotationalEnergy() {
        IDGenerator ids = new IDGenerator();
        PhysicsRegistry registry = new PhysicsRegistry(ids);
        PhysicalBody a = body(ids, new OrientedBox(1, 0.5), 2, 0, 0, 0, 1);
        PhysicalBody b = body(ids, new OrientedBox(0.2, 0.25), 1, 1.3, 0.55, 0, 1);
        a.getCollider().setMaterial(new CollisionMaterial(1000, 0, 0.2, false, 1));
        a.setVelocity(1, 0);
        registry.bodies.add(a);
        registry.bodies.add(b);
        var solver = new CollisionSolver(registry);
        solver.beginUpdate(true);
        double initialEnergy = energy(a) + energy(b);
        var initialContact = solver.captureDiagnostics().get(a.getID());
        double initialElastic = initialContact == null ? 0 : initialContact.elasticEnergy().orElse(0);
        for (int i = 0; i < 120; i++) solver.advance(0.001);
        var diagnostic = solver.captureDiagnostics().get(a.getID());
        double stored = diagnostic.elasticEnergy().orElseThrow();
        assertTrue(stored > 0.01);
        assertTrue(a.getAngularVelocity() > 0);
        assertEquals(initialEnergy + initialElastic, energy(a) + energy(b) + stored, 2e-5);
        assertEquals(0, angularMomentum(a) + angularMomentum(b), 1e-8);
        assertTrue(a.getCollider().getContactPlanes().size() > 0);
        for (int i = 0; i < 200; i++) solver.advance(0.001);
        assertEquals(initialEnergy + initialElastic, energy(a) + energy(b), 2e-5);
        assertTrue(a.getCollider().getContactPlanes().isEmpty());
    }

    @Test
    void rotatingHullCanUnloadFromAPlanetSurfaceWithoutStallingContactIntegration() {
        IDGenerator ids = new IDGenerator();
        PhysicsRegistry registry = new PhysicsRegistry(ids);
        Circle planetGeometry = new Circle(10);
        PhysicalBody planet = body(ids, planetGeometry, 1e6, 0, 0, 0, 0.2);
        planet.getCollider().setMaterial(new CollisionMaterial(1e8, 10000, 0.002, false, 0.2));
        PhysicalBody ship = body(ids, new OrientedBox(0.5, 0.3), 1, 10 + 0.5 - 0.07, 0, 0, 0.2);
        ship.getCollider().setMaterial(new CollisionMaterial(10000, 50, 0.1, false, 0.2));
        ship.setVelocity(2, 0);
        ship.setAngularVelocity(-0.5);
        registry.bodies.add(planet);
        registry.bodies.add(ship);

        double momentumX = planet.getMass() * planet.getVelocityRef().x + ship.getMass() * ship.getVelocityRef().x;
        double momentumY = planet.getMass() * planet.getVelocityRef().y + ship.getMass() * ship.getVelocityRef().y;
        double angularMomentum = angularMomentum(planet) + angularMomentum(ship);
        CollisionSolver solver = new CollisionSolver(registry);
        solver.advance(1d / 2400);

        assertTrue(Double.isFinite(ship.getAngularVelocity()));
        assertTrue(solver.work().numericalSegments() < 1000, "A feature transition should not consume the whole interval budget");
        assertEquals(momentumX, planet.getMass() * planet.getVelocityRef().x + ship.getMass() * ship.getVelocityRef().x, 1e-8);
        assertEquals(momentumY, planet.getMass() * planet.getVelocityRef().y + ship.getMass() * ship.getVelocityRef().y, 1e-8);
        assertEquals(angularMomentum, angularMomentum(planet) + angularMomentum(ship), 1e-6);
    }

    @Test
    void rotatingCirclesTransferFrictionAtTheSharedPoint() {
        IDGenerator ids = new IDGenerator();
        PhysicsRegistry registry = new PhysicsRegistry(ids);
        PhysicalBody a = body(ids, new Circle(1), 1, 0, 0, 0.8, 0);
        PhysicalBody b = body(ids, new Circle(1), 1, 2, 0, 0.8, 0);
        a.setVelocity(1, 0);
        a.setAngularVelocity(1);
        registry.bodies.add(a);
        registry.bodies.add(b);
        var solver = new CollisionSolver(registry);
        solver.beginUpdate(true);
        solver.resolve();
        assertTrue(b.getVelocity().y > 0);
        assertTrue(a.getAngularVelocity() < 1);
        assertTrue(b.getAngularVelocity() < 0);
        assertEquals(0.5, angularMomentum(a) + angularMomentum(b), 1e-10);
        assertEquals(0, a.getVelocity().y + a.getAngularVelocity() - b.getVelocity().y + b.getAngularVelocity(), 1e-10);
        assertTrue(solver.captureDiagnostics().get(a.getID()).contacts().get(0).frictionLoss().orElseThrow() > 0);
    }

    private static PhysicalBody body(IDGenerator ids, Geometry geometry, double mass, double x, double y, double friction, double restitution) {
        var body = new PhysicalBody(ids, mass);
        var collider = new Collider(geometry);
        collider.setFriction(friction, friction);
        collider.setMaterial(new CollisionMaterial(0, 0, 0, false, restitution));
        body.setCollider(collider);
        body.setMassGeometry(geometry);
        body.setPosition(x, y);
        return body;
    }

    private static double energy(PhysicalBody body) {
        var velocity = body.getVelocityRef();
        return 0.5 * (body.getMass() * (velocity.x * velocity.x + velocity.y * velocity.y) + body.getMomentOfInertia() * body.getAngularVelocity() * body.getAngularVelocity());
    }

    private static double angularMomentum(PhysicalBody body) {
        var position = body.getPositionRef();
        var velocity = body.getVelocityRef();
        return body.getMass() * (position.x * velocity.y - position.y * velocity.x) + body.getMomentOfInertia() * body.getAngularVelocity();
    }

    private record Sample(double vx, double vy, double omega) { }
}
