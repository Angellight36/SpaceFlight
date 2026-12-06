package com.angellight.spacegame.physics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Locale;
import java.util.Map;
import org.junit.jupiter.api.Test;

import com.angellight.spacegame.GameSimulation;
import com.angellight.spacegame.GameState;
import com.angellight.spacegame.network.PacketSerializer;
import com.angellight.spacegame.network.WorldSnapshotPacket;
import com.angellight.spacegame.snapshot.CollisionSnapshot;
import com.angellight.spacegame.snapshot.SnapshotContext;
import com.angellight.spacegame.snapshot.SnapshotGenerator;
import com.angellight.spacegame.world.SimulationEnvironment;

class CollisionVerificationTest {
    @Test
    void gravitySettlesAtTheSpringEquilibriumAtTwoTimesteps() {
        for (double dt : new double[] {0.001, 0.008}) {
            Fixture fixture = new Fixture();
            double gravityMass = 4 / Constants.GravitationalConstant;
            PhysicalBody ground = fixture.body(gravityMass, 0, 0, CollisionMaterial.RIGID, 0);
            PhysicalBody ship = fixture.body(1, 2, 0, new CollisionMaterial(1000, 2, 0.1, false, 0), 0);
            GameSimulation simulation = new GameSimulation(fixture.state);
            simulation.enableCollisionDiagnostics();
            simulation.advance(2, (int) (2 / dt), Map.of());
            double distance = ship.getPosition().x - ground.getPosition().x;
            double relativeSpeed = ship.getVelocity().x - ground.getVelocity().x;
            double load = Constants.GravitationalConstant * gravityMass / (distance * distance);
            var contact = simulation.collisionDiagnostics().get(ship.getID()).contacts().get(0);
            assertEquals(0, relativeSpeed, 1e-9);
            assertEquals(load, 1000 * (2 - distance), 1e-8);
            assertEquals(load, contact.force().x(), 1e-8);
            assertEquals(0, contact.rigidImpulse().length(), 1e-12);
            System.out.printf(Locale.ROOT, "Gravity rest dt=%.6g s cut=%.9g m relative speed=%.9g m/s load=%.9g N%n", dt, contact.compression(), relativeSpeed, load);
        }
    }

    @Test
    void elasticAndDampedReboundAreStableAcrossGlobalIntervals() {
        Rebound fine = rebound(0.00005, 0);
        Rebound medium = rebound(0.001, 0);
        Rebound coarse = rebound(0.06, 0);
        assertEquals(1, fine.separationSpeed(), 1e-9);
        assertEquals(fine.separationSpeed(), medium.separationSpeed(), 1e-9);
        assertEquals(fine.separationSpeed(), coarse.separationSpeed(), 1e-9);
        assertEquals(0.5, coarse.kinetic(), 1e-9);
        assertEquals(0, fine.dampingLoss());
        Rebound damped = rebound(0.00005, 10);
        assertTrue(damped.separationSpeed() > 0 && damped.separationSpeed() < 0.65);
        assertTrue(damped.dampingLoss() > 0.1);
        Rebound coarseDamped = rebound(0.06, 10);
        assertEquals(damped.separationSpeed(), coarseDamped.separationSpeed(), 1e-9);
        assertEquals(0.5, coarseDamped.kinetic() + coarseDamped.dampingLoss(), 1e-9);
    }

    @Test
    void opposingSpringsSeeTheSameExternalLoadAndPreserveSymmetry() {
        Fixture fixture = new Fixture();
        var material = new CollisionMaterial(100, 24, 0.4, false, 1);
        PhysicalBody center = fixture.body(1, 0, 0, material, 0);
        PhysicalBody right = fixture.body(1, 1.75, 0, material, 0);
        PhysicalBody left = fixture.body(1, -1.75, 0, material, 0);
        var collision = new CollisionSolver(fixture.state.physics);
        collision.beginUpdate(true);
        collision.advance(0.02);
        assertEquals(0, center.getVelocity().x, 1e-12);
        assertEquals(right.getVelocity().x, -left.getVelocity().x, 1e-12);
        assertTrue(right.getVelocity().x > 0);
        var measured = collision.captureDiagnostics().get(center.getID());
        assertEquals(2, measured.contacts().size());
        assertTrue(measured.elasticEnergy().orElseThrow() > 0);
        assertEquals(2, center.getCollider().getContactPlanes().size());
        assertTrue(center.getCollider().containsEffective(0, 0));
    }

    @Test
    void saturatedDashpotsDoNotDependOnRegistryOrder() {
        for (boolean reverse : new boolean[] {false, true}) {
            Fixture fixture = new Fixture();
            var damped = new CollisionMaterial(100, 1000, 0.125, false, 0);
            var plain = new CollisionMaterial(100, 0, 0.125, false, 0);
            PhysicalBody first = fixture.body(1, 0, 0, reverse ? plain : damped, 0);
            PhysicalBody second = fixture.body(1, 1.75, 0, reverse ? damped : plain, 0);
            first.setVelocity(1, 0);
            second.setVelocity(-1, 0);
            var solver = new CollisionSolver(fixture.state.physics);
            solver.beginUpdate(true);
            solver.resolve();
            assertEquals(0, first.getVelocity().x, 1e-12);
            assertEquals(0, second.getVelocity().x, 1e-12);
            var contact = solver.captureDiagnostics().get(second.getID()).contacts().get(0);
            assertEquals(1, contact.rigidImpulse().x(), 1e-12);
            assertEquals(0, contact.dampingLoss().orElseThrow(), 1e-12);
        }
    }

    @Test
    void sweptGlancingImpactAccountsForMomentumAndFrictionWork() {
        Fixture fixture = new Fixture();
        var elasticRigid = new CollisionMaterial(0, 0, 0, false, 1);
        PhysicalBody a = fixture.body(2, -3, 1.2, elasticRigid, 0.35);
        PhysicalBody b = fixture.body(1, 0, 0, elasticRigid, 0.35);
        a.setVelocity(100, 0);
        var solver = new CollisionSolver(fixture.state.physics);
        solver.beginUpdate(true);
        solver.advance(0.06);
        var ca = solver.captureDiagnostics().get(a.getID()).contacts().get(0);
        var cb = solver.captureDiagnostics().get(b.getID()).contacts().get(0);
        assertFalse(ca.active());
        assertEquals(-ca.rigidImpulse().x(), cb.rigidImpulse().x());
        assertEquals(-ca.rigidImpulse().y(), cb.rigidImpulse().y());
        assertEquals(200, 2 * a.getVelocity().x + b.getVelocity().x, 1e-10);
        assertEquals(0, 2 * a.getVelocity().y + b.getVelocity().y, 1e-10);
        assertEquals(0, ca.rigidNormalLoss().orElseThrow(), 1e-9);
        assertEquals(10000 - kinetic(a) - kinetic(b), ca.frictionLoss().orElseThrow(), 1e-9);
        double exitSlip = relativeTangent(a, b, ca);
        assertTrue(exitSlip <= 1e-12 && exitSlip > -60);
        var transfer = solver.captureDiagnostics().get(a.getID()).lastRigidTransfer().orElseThrow();
        assertEquals(ca.rigidImpulse(), transfer.impulse());
        solver.beginUpdate(true);
        assertEquals(transfer, solver.captureDiagnostics().get(a.getID()).lastRigidTransfer().orElseThrow());
        System.out.printf(Locale.ROOT, "Glancing rigid impact friction loss=%.9g J, exit slip=%.9g m/s, momentum=(%.9g, %.9g)%n", ca.frictionLoss().orElseThrow(), exitSlip, 2 * a.getVelocity().x + b.getVelocity().x, 2 * a.getVelocity().y + b.getVelocity().y);
    }

    @Test
    void briefSoftMarginGrazeTransfersMomentumEvenInsideOneGlobalInterval() {
        double coarse = graze(1);
        double fine = graze(300);
        assertTrue(coarse > 0.7);
        assertEquals(fine, coarse, 1e-6);
        System.out.printf(Locale.ROOT, "Soft-margin graze 60 ms step impulse magnitude=%.9g N s, 0.2 ms step impulse magnitude=%.9g N s%n", coarse, fine);
    }

    @Test
    void recomputesTheNextImpactAfterAnEarlierTransfer() {
        Fixture fixture = new Fixture();
        var rigid = new CollisionMaterial(0, 0, 0, false, 1);
        PhysicalBody first = fixture.body(1, -5, 0, rigid, 0);
        PhysicalBody middle = fixture.body(1, 0, 0, rigid, 0);
        PhysicalBody last = fixture.body(1, 3, 0, rigid, 0);
        first.setVelocity(12, 0);
        var solver = new CollisionSolver(fixture.state.physics);
        solver.advance(0.5);
        assertEquals(0, first.getVelocity().x, 1e-10);
        assertEquals(0, middle.getVelocity().x, 1e-10);
        assertEquals(12, last.getVelocity().x, 1e-10);
        assertEquals(5, last.getPosition().x, 1e-10);
        assertTrue(solver.work().events() >= 2);
    }

    @Test
    void simultaneousRigidImpactsAreIndependentOfRegistryInsertionOrder() {
        for (boolean reversed : new boolean[] {false, true}) {
            Fixture fixture = new Fixture();
            var rigid = new CollisionMaterial(0, 0, 0, false, 1);
            PhysicalBody left = fixture.body(1, -3, 0, rigid, 0);
            PhysicalBody middle = fixture.body(1, 0, 0, rigid, 0);
            PhysicalBody right = fixture.body(1, 3, 0, rigid, 0);
            left.setVelocity(10, 0);
            right.setVelocity(-10, 0);
            if (reversed) {
                fixture.state.physics.bodies.remove(left);
                fixture.state.physics.bodies.remove(middle);
                fixture.state.physics.bodies.add(middle);
                fixture.state.physics.bodies.add(left);
            }
            new CollisionSolver(fixture.state.physics).advance(0.2);
            assertEquals(-10, left.getVelocity().x, 1e-9);
            assertEquals(0, middle.getVelocity().x, 1e-12);
            assertEquals(10, right.getVelocity().x, 1e-9);
        }
    }

    @Test
    void accelerationCanBringAStraightLineMissIntoTheCompliantRegion() {
        Fixture fixture = new Fixture();
        PhysicalBody first = fixture.body(1, -3, 2.05, new CollisionMaterial(1000, 0, 0.2, false, 1), 0);
        PhysicalBody second = fixture.body(1, 0, 0, CollisionMaterial.RIGID, 0);
        first.setVelocity(100, 0);
        first.addForce(0, -100);
        second.addForce(0, 100);
        var solver = new CollisionSolver(fixture.state.physics);
        solver.advance(0.06);
        assertTrue(solver.work().events() > 0);
        assertTrue(second.getVelocity().y < 5.99);
        assertEquals(100, first.getVelocity().x + second.getVelocity().x, 1e-10);
        assertEquals(0, first.getVelocity().y + second.getVelocity().y, 1e-10);
    }

    @Test
    void aSeparatingSurfaceCanReturnUnderAnExternalLoadWithinTheInterval() {
        Fixture fixture = new Fixture();
        var rigid = new CollisionMaterial(0, 0, 0, false, 1);
        PhysicalBody first = fixture.body(1, 0, 0, rigid, 0);
        PhysicalBody second = fixture.body(1, 2, 0, rigid, 0);
        first.setVelocity(-1, 0);
        first.addForce(5, 0);
        second.addForce(-5, 0);
        var solver = new CollisionSolver(fixture.state.physics);
        solver.advance(0.3);
        assertEquals(2.05, second.getPosition().x - first.getPosition().x, 1e-9);
        assertEquals(-0.5, first.getVelocity().x, 1e-9);
        assertEquals(-0.5, second.getVelocity().x, 1e-9);
    }

    @Test
    void aVeryDistantSpringEquilibriumDoesNotEraseShortTimeMotion() {
        Fixture fixture = new Fixture();
        PhysicalBody a = fixture.body(1, 0, 0, CollisionMaterial.RIGID, 0);
        PhysicalBody b = fixture.body(1, 2, 0, new CollisionMaterial(1e-30, 0, 0.25, false, 1), 0);
        a.addForce(0.5, 0);
        b.addForce(-0.5, 0);
        new CollisionSolver(fixture.state.physics).advance(0.1);
        assertEquals(1.995, b.getPosition().x - a.getPosition().x, 1e-12);
        assertEquals(-0.1, b.getVelocity().x - a.getVelocity().x, 1e-12);
    }

    @Test
    void aBrittleSurfaceAtRestFailsWhenLoadRequiresSupportBeyondItsCap() {
        Fixture fixture = new Fixture();
        PhysicalBody a = fixture.body(1, 0, 0, new CollisionMaterial(100, 0, 0.125, true, 0), 0);
        PhysicalBody b = fixture.body(1, 1.875, 0, CollisionMaterial.RIGID, 0);
        a.addForce(30, 0);
        b.addForce(-30, 0);
        var solver = new CollisionSolver(fixture.state.physics);
        solver.advance(0.1);
        assertEquals(a.getID(), solver.drainFailures().get(0).bodyId());
        assertEquals(3, a.getVelocity().x, 1e-12);
        assertEquals(-3, b.getVelocity().x, 1e-12);
    }

    @Test
    void materialFailureAndOppositeContactDirectionsSurvivePublicationAndDecoding() {
        Fixture fixture = new Fixture();
        PhysicalBody a = fixture.body(1, -2, 0, new CollisionMaterial(100, 0, 0.125, true, 0), 0);
        PhysicalBody b = fixture.body(1, 2, 0, CollisionMaterial.RIGID, 0);
        a.setVelocity(100, 0);
        b.setVelocity(-100, 0);
        GameSimulation simulation = new GameSimulation(fixture.state);
        simulation.enableCollisionDiagnostics();
        simulation.advance(0.1, 1, Map.of());
        var captured = simulation.collisionDiagnostics();
        var failure = captured.get(a.getID()).failure().orElseThrow();
        assertEquals(a.getID(), failure.bodyId());
        assertEquals(b.getID(), failure.otherBodyId());
        assertEquals(0.125, failure.availableCompression());
        assertEquals(0, captured.get(a.getID()).elasticEnergy().orElseThrow());
        assertTrue(captured.get(a.getID()).kineticEnergy().orElseThrow() < 5000);
        assertFalse(captured.get(a.getID()).contacts().get(0).active());
        assertEquals(1, captured.get(a.getID()).contacts().get(0).normal().x());
        assertEquals(-1, captured.get(b.getID()).contacts().get(0).normal().x());

        SnapshotContext context = new SnapshotContext(1, 0.1, 1, "empty-space");
        SnapshotGenerator snapshots = new SnapshotGenerator();
        snapshots.publish(fixture.state, Map.of(), context, captured);
        String text = PacketSerializer.serialize(new WorldSnapshotPacket(context, snapshots.snapshots()));
        WorldSnapshotPacket decoded = (WorldSnapshotPacket) PacketSerializer.deserialize(text);
        assertEquals(captured.get(a.getID()), decoded.entities().get(0).component(CollisionSnapshot.class).orElseThrow());
        assertEquals(captured.get(b.getID()), decoded.entities().get(1).component(CollisionSnapshot.class).orElseThrow());

        simulation.advance(0.1, 2, Map.of());
        var later = simulation.collisionDiagnostics().get(a.getID());
        assertTrue(later.failed());
        assertEquals(failure, later.failure().orElseThrow());
        assertTrue(later.contacts().isEmpty());
    }

    private static Rebound rebound(double dt, double damping) {
        Fixture fixture = new Fixture();
        PhysicalBody a = fixture.body(1, -2.01, 0, new CollisionMaterial(1000, damping, 0.25, false, 1), 0);
        PhysicalBody b = fixture.body(2, 0, 0, CollisionMaterial.RIGID, 0);
        a.setVelocity(1, 0);
        GameSimulation simulation = new GameSimulation(fixture.state);
        simulation.enableCollisionDiagnostics();
        simulation.advance(0.24, (int) Math.round(0.24 / dt), Map.of());
        var collision = simulation.collisionDiagnostics().get(a.getID());
        assertEquals(0, collision.elasticEnergy().orElseThrow());
        assertEquals(1, a.getVelocity().x + 2 * b.getVelocity().x, 1e-10);
        double loss = 0;
        for (var contact : collision.contacts()) loss += contact.dampingLoss().orElseThrow();
        Rebound result = new Rebound(b.getVelocity().x - a.getVelocity().x, kinetic(a) + kinetic(b), loss);
        System.out.printf(Locale.ROOT, "Rebound dt=%.6g s damping=%.6g N s/m speed=%.9g m/s kinetic=%.9g J dashpot loss=%.9g J%n", dt, damping, result.separationSpeed(), result.kinetic(), loss);
        return result;
    }

    private static double graze(int steps) {
        Fixture fixture = new Fixture();
        PhysicalBody a = fixture.body(1, -3, 1.9, new CollisionMaterial(1000, 0, 0.2, false, 1), 0);
        PhysicalBody b = fixture.body(1, 0, 0, CollisionMaterial.RIGID, 0);
        a.setVelocity(100, 0);
        var solver = new CollisionSolver(fixture.state.physics);
        for (int i = 0; i < steps; i++) {
            double dt = 0.06 / steps;
            solver.advance(dt);
        }
        return Math.hypot(b.getVelocity().x, b.getVelocity().y);
    }

    private static double relativeTangent(PhysicalBody a, PhysicalBody b, CollisionSnapshot.Contact contact) {
        return (b.getVelocity().x - a.getVelocity().x) * -contact.normal().y() + (b.getVelocity().y - a.getVelocity().y) * contact.normal().x();
    }

    private static double kinetic(PhysicalBody body) {
        var velocity = body.getVelocity();
        return 0.5 * body.getMass() * (velocity.x * velocity.x + velocity.y * velocity.y);
    }

    private record Rebound(double separationSpeed, double kinetic, double dampingLoss) { }

    private static final class Fixture {
        private final GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);

        private PhysicalBody body(double mass, double x, double y, CollisionMaterial material, double friction) {
            PhysicalBody body = new PhysicalBody(state.identification, mass);
            CircleCollider collider = new CircleCollider(1, friction, friction);
            collider.setMaterial(material);
            body.setCollider(collider);
            body.setPosition(x, y);
            state.physics.bodies.add(body);
            return body;
        }
    }
}
