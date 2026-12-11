package com.angellight.spacegame.physics;

// TODO [DAMAGE-REWORK] Review this code when reworking damage and collision results.

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import com.angellight.spacegame.IDGenerator;
import com.angellight.spacegame.geometry.Circle;
import com.angellight.spacegame.geometry.OrientedBox;
import com.angellight.spacegame.math.Angle2D;
import com.angellight.spacegame.math.Vec2;

/** Verifies persistent rigid support forces, static-friction constraints and overlap handling. */
class RigidPersistentContactTest {
    private static final double ENDPOINT_STEP = 1e-4;

    @Test
    void endpointSolveIsReadOnlyAndTheCorrectedStepConservesPairMomentum() {
        World world = new World();
        PhysicalBody circle = world.circle(20, 0, 0, 5);
        PhysicalBody box = world.box(2, 6, 0, 1, 1);
        prepareRockingPair(world, circle, box);

        RigidContactSolver solver = new RigidContactSolver(new RigidCollisionWork());
        try (var loads = solver.prepare(world.registry, new HashSet<>(), ENDPOINT_STEP)) {
            var beforeCircle = MotionTrajectory.capture(circle).at(0);
            var beforeBox = MotionTrajectory.capture(box).at(0);
            double angularMomentum = angularMomentum(circle) + angularMomentum(box);
            var correction = solver.endpointCorrection(world.registry, loads, ENDPOINT_STEP);
            assertNotNull(correction);
            assertEquals(beforeCircle, MotionTrajectory.capture(circle).at(0));
            assertEquals(beforeBox, MotionTrajectory.capture(box).at(0));

            world.registry.advancePrepared(ENDPOINT_STEP, false);
            double heldSpin = box.getAngularVelocity();
            correction.apply(world.registry);
            assertNotEquals(heldSpin, box.getAngularVelocity());
            assertEquals(0, circle.getMass() * circle.getVelocity().x + box.getMass() * box.getVelocity().x, 1e-12);
            assertEquals(0, circle.getMass() * circle.getVelocity().y + box.getMass() * box.getVelocity().y, 1e-12);
            assertEquals(angularMomentum, angularMomentum(circle) + angularMomentum(box), 1e-12);
        }
    }

    @Test
    void aFaceToCornerTransitionDoesNotReceiveAnEndpointCorrection() {
        World world = new World();
        PhysicalBody circle = world.circle(20, 0, 0, 5);
        PhysicalBody box = world.box(2, 6, 0.999999, 1, 1);
        prepareRockingPair(world, circle, box);
        box.setAngularVelocity(0);
        box.setVelocity(0, 0.02);
        RigidContactSolver solver = new RigidContactSolver(new RigidCollisionWork());
        try (var loads = solver.prepare(world.registry, new HashSet<>(), ENDPOINT_STEP)) {
            assertTrue(box.getAccumulatedForce().x > -39, "The initial face should carry a positive normal reaction");
            assertNull(solver.endpointCorrection(world.registry, loads, ENDPOINT_STEP));
        }
    }

    @Test
    void slidingSupportDoesNotReceiveAnEndpointCorrection() {
        World world = new World();
        PhysicalBody circle = world.circle(20, 0, 0, 5);
        PhysicalBody box = world.box(2, 6, 0, 1, 1);
        prepareRockingPair(world, circle, box);
        circle.getCollider().setFriction(0.7, 0.5);
        box.getCollider().setFriction(0.7, 0.5);
        box.setVelocity(0, 0.2);
        RigidContactSolver solver = new RigidContactSolver(new RigidCollisionWork());
        try (var loads = solver.prepare(world.registry, new HashSet<>(), ENDPOINT_STEP)) {
            assertTrue(box.getAccumulatedForce().y < 0, "The initial contact should apply kinetic friction");
            assertNull(solver.endpointCorrection(world.registry, loads, ENDPOINT_STEP));
        }
    }

    @Test
    void structuralPredictionAndDamageUseTheAppliedReaction() {
        assertCompletedStructuralLoad(false);
        assertCompletedStructuralLoad(true);
    }

    private static void assertCompletedStructuralLoad(boolean rejectsCorrection) {
        World world = new World();
        PhysicalBody circle = world.circle(20, 0, 0, 5);
        PhysicalBody box = world.box(2, 6, 0, 1, 1);
        prepareRockingPair(world, circle, box);
        StructuralMaterials.configureSpacecraft(box);
        StructuralPreview preview = new StructuralPreview(rejectsCorrection);
        world.advancer.advance(ENDPOINT_STEP, preview);
        assertEquals(2, preview.predicted.size());
        assertNotEquals(preview.predicted.get(0), preview.predicted.get(1));
        assertEquals(preview.predicted.get(rejectsCorrection ? 0 : 1), preview.completed);
        assertEquals(ENDPOINT_STEP, preview.completedTime, 0);
    }

    private static void prepareRockingPair(World world, PhysicalBody circle, PhysicalBody box) {
        circle.getCollider().setFriction(0, 0);
        box.getCollider().setFriction(0, 0);
        circle.addForce(40, 0);
        box.addForce(-40, 0);
        box.setAngularVelocity(0.02);
        world.add(circle, box);
    }

    private static double angularMomentum(PhysicalBody body) {
        Vec2 position = body.getPosition();
        Vec2 velocity = body.getVelocity();
        return body.getMomentOfInertia() * body.getAngularVelocity() + body.getMass() * (position.x * velocity.y - position.y * velocity.x);
    }

    private static final class StructuralPreview implements RigidCollisionAdvancer.StructuralEventHandler {
        private final boolean rejectsCorrection;
        private final List<List<StructuralLoad>> predicted = new ArrayList<>();
        private List<StructuralLoad> completed;
        private double completedTime;

        private StructuralPreview(boolean rejectsCorrection) { this.rejectsCorrection = rejectsCorrection; }

        @Override
        public double limitSegmentSeconds(double elapsed, double proposed, List<StructuralLoad> contactLoads) {
            predicted.add(contactLoads);
            return rejectsCorrection && predicted.size() == 2 ? proposed / 2 : proposed;
        }

        @Override
        public void completeEvent(double start, double end, List<StructuralLoad> contactLoads, List<MechanicalImpact> impacts) {
            completed = contactLoads;
            completedTime = end;
        }
    }

    @Test
    void gravityRestRemainsStableAcrossASeparateRotatingReferenceFrame() {
        World world = new World();
        PhysicalBody ground = world.circle(1e12, 0, 0, 5);
        PhysicalBody frame = new PhysicalBody(world.ids, 100);
        frame.setPosition(100, 80);
        frame.setVelocity(3, -2);
        frame.setHeading(new Angle2D(0.7));
        frame.setAngularVelocity(0.2);
        PhysicalBody ship = world.circle(1, 0, 5.5, 0.5);
        ship.setReferenceFrame(frame.getCoordinateFrame());
        ship.setVelocity(0, 0);
        world.add(ship, ground, frame);

        for (int step = 0; step < 100; step++) {
            ship.addForce(0, -9.8);
            world.advancer.advance(0.01);
        }

        assertEquals(0, ship.getPosition().x, 1e-7, "ship=" + ship.getPosition() + " velocity=" + ship.getVelocity() + " ground=" + ground.getPosition() + " frame=" + frame.getPosition());
        assertEquals(5.5, ship.getPosition().y, 1e-7);
        assertEquals(0, ship.getVelocity().x, 1e-7);
        assertEquals(0, ship.getVelocity().y, 1e-7);
        assertTrue(kineticEnergy(ship) < 1e-10, "resting kinetic energy=" + kineticEnergy(ship));
        assertEquals(0, ship.getAccumulatedForce().y, 0);
        assertEquals(1, new RigidCollisionDetector().contactsAtCurrentState(world.registry).size());
    }

    @Test
    void sustainedThrustAgainstAPlanetarySurfaceIsBalancedWithoutRestitution() {
        World world = new World();
        PhysicalBody planet = world.circle(1e8, 0, 0, 5);
        PhysicalBody ship = world.circle(1, 0, 5.5, 0.5);
        world.add(planet, ship);

        int impacts = 0;
        for (int step = 0; step < 50; step++) {
            ship.addForce(0, -30);
            impacts += world.advancer.advance(0.01).impactsApplied();
        }

        assertEquals(0, impacts);
        assertEquals(5.5, ship.getPosition().y - planet.getPosition().y, 1e-7);
        assertEquals(planet.getVelocity().y, ship.getVelocity().y, 1e-9);
        assertTrue(kineticEnergy(ship) < 1e-10, "thrust-supported kinetic energy=" + kineticEnergy(ship));
    }

    @Test
    void rotatingSurfaceMaintainsAContactWithTheRequiredNormalReaction() {
        World world = new World();
        PhysicalBody platform = world.box(100, 0, 0, 5, 0.5);
        platform.setAngularVelocity(0.2);
        PhysicalBody ship = world.circle(1, 2, 1, 0.5);
        ship.setVelocity(-0.1, 0.4);
        ship.addForce(0, -0.1);
        world.add(platform, ship);

        assertEquals(1, contactsFor(world, ship).size());
        world.advancer.advance(0.00001);
        RigidCollisionDetector.Contact contact = contactsFor(world, ship).get(0);

        assertTrue(Math.abs(contact.separation()) < 1e-7, "separation=" + contact.separation());
        assertTrue(Math.abs(contact.normalSpeed()) < 1e-6, "normal speed=" + contact.normalSpeed());
    }

    @Test
    void simultaneousSupportsBalanceABoxWithoutRockingOrEnergyGrowth() {
        World world = new World();
        PhysicalBody leftSupport = world.circle(1e6, -0.75, -0.5, 0.5);
        PhysicalBody rightSupport = world.circle(1e6, 0.75, -0.5, 0.5);
        PhysicalBody box = world.box(2, 0, 0.5, 1.5, 0.5);
        world.add(box, rightSupport, leftSupport);
        assertEquals(2, contactsFor(world, box).size());

        for (int step = 0; step < 50; step++) {
            box.addForce(0, -19.6);
            world.advancer.advance(0.01);
        }

        assertEquals(0, box.getPosition().x, 1e-7);
        assertEquals((leftSupport.getPosition().y + rightSupport.getPosition().y) * 0.5 + 1, box.getPosition().y, 1e-7);
        assertEquals(0, box.getAngularVelocity(), 1e-7);
        assertTrue(kineticEnergy(box) < 1e-9, "supported box kinetic energy=" + kineticEnergy(box));
    }

    private static List<RigidCollisionDetector.Contact> contactsFor(World world, PhysicalBody body) {
        List<RigidCollisionDetector.Contact> selected = new ArrayList<>();
        for (RigidCollisionDetector.Contact contact : new RigidCollisionDetector().contactsAtCurrentState(world.registry)) {
            if (contact.a() == body || contact.b() == body) {
                selected.add(contact);
            }
        }
        return selected;
    }

    private static double kineticEnergy(PhysicalBody body) {
        Vec2 velocity = body.getVelocity();
        return 0.5 * body.getMass() * (velocity.x * velocity.x + velocity.y * velocity.y)
                + 0.5 * body.getMomentOfInertia() * body.getAngularVelocity() * body.getAngularVelocity();
    }

    private static final class World {
        private final IDGenerator ids = new IDGenerator();
        private final PhysicsRegistry registry = new PhysicsRegistry(ids);
        private final RigidCollisionAdvancer advancer = new RigidCollisionAdvancer(registry);

        private PhysicalBody circle(double mass, double x, double y, double radius) {
            PhysicalBody body = new PhysicalBody(ids, mass);
            body.setCollider(new Collider(new Circle(radius)));
            body.getCollider().setRestitution(0);
            body.setPosition(x, y);
            return body;
        }

        private PhysicalBody box(double mass, double x, double y, double halfWidth, double halfHeight) {
            PhysicalBody body = new PhysicalBody(ids, mass);
            body.setCollider(new Collider(new OrientedBox(halfWidth, halfHeight)));
            body.getCollider().setRestitution(0);
            body.setPosition(x, y);
            return body;
        }

        private void add(PhysicalBody... bodies) {
            for (PhysicalBody body : bodies) {
                registry.bodies.add(body);
            }
        }
    }
}
