package com.angellight.spacegame.client.inspection;

import com.angellight.spacegame.IDGenerator;

import static org.junit.jupiter.api.Assertions.*;
import java.util.Random;
import org.junit.jupiter.api.Test;
import com.angellight.spacegame.math.Vec2;
import com.angellight.spacegame.math.VectorMath;
import com.angellight.spacegame.physics.Constants;
import com.angellight.spacegame.physics.GravitySolver;
import com.angellight.spacegame.physics.PhysicalBody;
import com.angellight.spacegame.physics.PhysicsRegistry;
import com.angellight.spacegame.snapshot.BodyReference;
import com.angellight.spacegame.snapshot.EntitySnapshot;
import com.angellight.spacegame.snapshot.ForceBreakdownSnapshot;
import com.angellight.spacegame.snapshot.ForceBreakdownSnapshot.Contribution;
import com.angellight.spacegame.snapshot.ForceBreakdownSnapshot.Kind;
import com.angellight.spacegame.snapshot.ForceBreakdownSnapshot.Origin;
import com.angellight.spacegame.snapshot.ForceSampleSnapshot;
import com.angellight.spacegame.snapshot.SnapshotContext;
import com.angellight.spacegame.snapshot.SnapshotGenerator;
import com.angellight.spacegame.snapshot.SnapshotVector;
import com.angellight.spacegame.client.render.RenderableRegistry;
import com.angellight.spacegame.ship.SpaceShip;
import com.angellight.spacegame.world.Universe;

class ForceDiagnosticsTest {
    private static final IDGenerator TEST_IDS = new IDGenerator();

    private static final double G = Constants.GravitationalConstant;

    @Test
    void individualSourceForcesAndCentralBackreactionHaveKnownValues() {
        Scene scene = new Scene(body(2, 3, 4), body(5, 0, 0));
        scene.prepare();
        ForceBreakdownSnapshot data = scene.inspect(0, 1);
        Contribution primary = source(data, scene.entity(1));
        vector(primary.observedForce(), -0.24 * G, -0.32 * G, 1e-24);
        vector(primary.observedAcceleration(), -0.12 * G, -0.16 * G, 1e-24);
        assertEquals(SnapshotVector.ZERO, primary.referenceForce());
        assertEquals(Kind.REFERENCE_GRAVITY, primary.kind());
        Contribution reaction = source(data, scene.entity(0));
        assertEquals(Kind.OBSERVED_BACKREACTION, reaction.kind());
        vector(reaction.referenceAcceleration(), 0.048 * G, 0.064 * G, 1e-24);
        vector(data.totalGravity().relativeAcceleration(), -0.168 * G, -0.224 * G, 1e-24);
        assertEquals(-0.28 * G, data.centralGravity().projections().radial().orElseThrow(), 1e-24);
        assertEquals(SnapshotVector.ZERO, data.externalGravity().relativeAcceleration());
        assertEquals(Origin.RECONSTRUCTED, primary.origin());
        assertTrue(data.preparedPhase());
    }

    @Test
    void externalGravityIsDifferentialRatherThanAbsoluteAndKeepsSmallPerturbations() {
        Scene scene = new Scene(body(1, 1, 0), body(4, 0, 0), body(1e30, 1e12, 0));
        scene.prepare();
        ForceBreakdownSnapshot data = scene.inspect(0, 1);
        Contribution external = source(data, scene.entity(2));
        assertEquals(Kind.EXTERNAL_GRAVITY, external.kind());
        double expected = G * 1e30 / ((1e12 - 1) * (1e12 - 1)) - G * 1e30 / 1e24;
        assertEquals(expected, external.relativeAcceleration().x(), 5e-20);
        assertTrue(external.relativeAcceleration().x() > 0);
        assertTrue(external.relativeAcceleration().length() < external.observedAcceleration().length() * 1e-10);
        assertEquals(external.relativeAcceleration(), data.externalGravity().relativeAcceleration());
        String text = ForceBreakdownText.format(data);
        assertTrue(text.contains("e-16"), text);
        assertTrue(text.contains("NOT source-force history"));
        assertTrue(text.contains("Totals show prepared external forces; sustained contact forces and impact impulses are separate."));
    }

    @Test
    void identicalExternalAccelerationsCancelExactlyEvenWithDifferentInertialMasses() {
        Scene scene = new Scene(body(2, 0, 0), body(4, 0, 0), body(8, 2, 0));
        scene.prepare();
        Contribution external = source(scene.inspect(0, 1), scene.entity(2));
        assertTrue(external.observedAcceleration().length() > 0);
        assertEquals(external.observedAcceleration(), external.referenceAcceleration());
        assertEquals(SnapshotVector.ZERO, external.relativeAcceleration());
        assertEquals(SnapshotVector.ZERO, scene.inspect(0, 1).centralGravity().relativeAcceleration());
    }

    @Test
    void radialTangentAndVelocityProjectionsUseSignedRelativeAxes() {
        PhysicalBody observed = new SignedMass(2, 0);
        observed.setPosition(3, 4);
        observed.setVelocity(14, 20);
        observed.addForce(4, 6);
        PhysicalBody reference = new SignedMass(4, 0);
        reference.setVelocity(10, 20);
        Scene scene = new Scene(observed, reference);
        scene.prepare();
        Contribution other = kind(scene.inspect(0, 1), Kind.OTHER_APPLIED);
        vector(other.relativeAcceleration(), 2, 3, 0);
        assertEquals(3.6, other.projections().radial().orElseThrow(), 1e-14);
        assertEquals(0.2, other.projections().tangential().orElseThrow(), 1e-14);
        assertEquals(2, other.projections().alongVelocity().orElseThrow());
        assertEquals(Origin.INFERRED_RESIDUAL, other.origin());
        observed.clearForces();
        observed.addForce(-4, -6);
        scene.prepare();
        other = kind(scene.inspect(0, 1), Kind.OTHER_APPLIED);
        assertEquals(-3.6, other.projections().radial().orElseThrow(), 1e-14);
        assertEquals(-2, other.projections().alongVelocity().orElseThrow());
    }

    @Test
    void universeSelfCoincidentAndZeroVelocityDoNotInventDirections() {
        Scene scene = new Scene(body(2, 0, 0), body(4, 0, 0), body(8, 2, 0));
        scene.prepare();
        ForceBreakdownSnapshot universe = scene.inspect(0, -1);
        assertTrue(universe.reference().isEmpty());
        assertEquals(SnapshotVector.ZERO, universe.totalGravity().referenceAcceleration());
        assertEquals(universe.totalGravity().observedAcceleration(), universe.totalGravity().relativeAcceleration());
        assertTrue(universe.totalGravity().projections().radial().isEmpty());
        assertTrue(universe.totalGravity().projections().tangential().isEmpty());
        assertTrue(universe.totalGravity().projections().alongVelocity().isEmpty());
        ForceBreakdownSnapshot self = scene.inspect(0, 0);
        for (Contribution contribution : self.contributions()) {
            assertEquals(SnapshotVector.ZERO, contribution.relativeAcceleration());
            assertTrue(contribution.projections().radial().isEmpty());
            assertTrue(contribution.projections().alongVelocity().isEmpty());
        }
        ForceBreakdownSnapshot coincident = scene.inspect(0, 1);
        assertTrue(coincident.totalGravity().projections().radial().isEmpty());
        assertTrue(coincident.totalGravity().relativeAcceleration().isFinite());
    }

    @Test
    void reconstructedGravityExactlyMatchesSolverWithSignedAndZeroGravitationalMasses() {
        PhysicalBody exotic = new SignedMass(2, -6);
        exotic.setPosition(1e12 + 3, -1e12 + 4);
        PhysicalBody neutral = new SignedMass(7, 0);
        neutral.setPosition(1e12 + 1, -1e12 + 2);
        Scene scene = new Scene(exotic, body(5, 1e12, -1e12), neutral, body(30, 1e12 + 50, -1e12 - 80));
        scene.prepare();
        for (int observed = 0; observed < scene.bodies.length; observed++) {
            ForceBreakdownSnapshot data = scene.inspect(observed, 1);
            assertEquals(scene.entity(observed).physics().appliedForce(), data.totalGravity().observedForce());
            assertEquals(scene.entity(1).physics().appliedForce(), data.totalGravity().referenceForce());
            assertTrue(data.gravityEvaluations() <= 2 * (scene.bodies.length - 1));
            assertEquals(SnapshotVector.ZERO, kind(data, Kind.OTHER_APPLIED).relativeAcceleration());
        }
        assertEquals(SnapshotVector.ZERO, scene.inspect(2, -1).totalGravity().observedForce());
    }

    @Test
    void reconstructionUsesRecordedPhaseAndRemainsImmutableAfterPublicationAndIntegration() {
        PhysicalBody observed = body(2, 3, 4);
        observed.setVelocity(500, 600);
        Scene scene = new Scene(observed, body(5e15, 0, 0));
        scene.prepare();
        ForceSampleSnapshot frozen = scene.entity(0).component(ForceSampleSnapshot.class).orElseThrow();
        scene.registry.update(0.01);
        scene.publish();
        ForceBreakdownSnapshot data = scene.inspect(0, 1);
        assertNotEquals(frozen.position(), scene.entity(0).physics().position());
        assertEquals(frozen.force(), data.totalGravity().observedForce());
        assertEquals(SnapshotVector.ZERO, kind(data, Kind.OTHER_APPLIED).observedForce());
        observed.setPosition(0, 0);
        observed.addForce(999, 888);
        assertEquals(data, scene.inspect(0, 1));
        assertEquals(new SnapshotVector(3, 4), frozen.position());
        assertThrows(UnsupportedOperationException.class, new ClearContributions(data));
    }

    @Test
    void initialUnpreparedPublicationReconstructsGravityButDoesNotInventRecordedOrOtherForces() {
        Scene scene = new Scene(body(2, 3, 4), body(5, 0, 0));
        scene.publish();
        ForceBreakdownSnapshot data = scene.inspect(0, 1);
        assertFalse(data.preparedPhase());
        assertTrue(data.recordedTotal().isEmpty());
        assertTrue(data.totalGravity().observedForce().length() > 0);
        for (Contribution row : data.contributions()) assertEquals(Origin.RECONSTRUCTED, row.origin());
    }

    @Test
    void propulsionAndOtherForcesAreSubtractedWhenTheControlledShipIsTheReference() {
        PhysicsRegistry registry = new PhysicsRegistry(TEST_IDS);
        SpaceShip player = new SpaceShip(registry.getIdentification(), registry, new RenderableRegistry()).spawn();
        PhysicalBody observed = body(2, 30, 40);
        observed.addForce(4, 6);
        registry.bodies.add(observed);
        SnapshotVector thrust = new SnapshotVector(0.25, -0.5);
        player.physicalBody.addForce(thrust.x(), thrust.y());
        new GravitySolver(registry).updateForces();
        SnapshotGenerator generator = new SnapshotGenerator();
        generator.capturePreparedForces(registry, player, thrust, 0.1);
        generator.publish(registry, new Universe(TEST_IDS), player, thrust, new SnapshotContext(1, 0.1, 1, "test"));
        EntitySnapshot entity = SnapshotGenerator.inspect(generator.snapshotOf(observed).orElseThrow(), BodyReference.from(generator.snapshotOf(player.physicalBody).orElseThrow()));
        ForceBreakdownSnapshot data = ForceDiagnostics.calculate(generator.snapshots(), entity);
        vector(kind(data, Kind.PROPULSION).relativeAcceleration(), -0.25, 0.5, 0);
        vector(kind(data, Kind.OTHER_APPLIED).relativeAcceleration(), 2, 3, 1e-14);
        vector(data.noncentralTotal().relativeAcceleration(), 1.75, 3.5, 1e-14);
        assertEquals(0.1, data.sampleSimulationSeconds());
        assertEquals(generator.snapshotOf(observed).orElseThrow().physics().appliedForce(), data.recordedTotal().orElseThrow().observedForce());
    }

    @Test
    void sharedKernelPreservesOriginalFloatingPointOperations() {
        Random random = new Random(74381);
        Vec2 actual = new Vec2(0, 0);
        for (int test = 0; test < 500; test++) {
            double a = (random.nextDouble() - 0.5) * 1e25;
            double b = (random.nextDouble() - 0.5) * 1e15;
            Vec2 displacement = new Vec2((random.nextDouble() - 0.5) * 1e13, (random.nextDouble() - 0.5) * 1e13);
            double distance = VectorMath.length(displacement);
            double magnitude = G * a * b / (distance * distance);
            Vec2 expected = VectorMath.scale(VectorMath.normalize(displacement), magnitude);
            assertTrue(GravitySolver.calculateForce(a, b, displacement.x, displacement.y, actual));
            assertEquals(Double.doubleToLongBits(expected.x), Double.doubleToLongBits(actual.x));
            assertEquals(Double.doubleToLongBits(expected.y), Double.doubleToLongBits(actual.y));
        }
        assertFalse(GravitySolver.calculateForce(0, Double.NaN, 1, 2, actual));
        vector(SnapshotVector.copyOf(actual), 0, 0, 0);
        assertFalse(GravitySolver.calculateForce(1, 2, 0, 0, actual));
    }

    static Contribution source(ForceBreakdownSnapshot data, EntitySnapshot source) {
        for (Contribution row : data.contributions()) if (row.source().isPresent() && row.source().orElseThrow().id() == source.identity().id()) {
            return row;
        }
        throw new AssertionError("Missing source " + source.identity());
    }

    static Contribution kind(ForceBreakdownSnapshot data, Kind kind) {
        for (Contribution row : data.contributions()) if (row.kind() == kind) {
            return row;
        }
        throw new AssertionError("Missing contribution " + kind);
    }

    private static PhysicalBody body(double mass, double x, double y) {
        PhysicalBody body = new PhysicalBody(TEST_IDS, mass);
        body.setPosition(x, y);
        return body;
    }

    private static void vector(SnapshotVector value, double x, double y, double tolerance) {
        assertEquals(x, value.x(), tolerance);
        assertEquals(y, value.y(), tolerance);
    }

    private static final class SignedMass extends PhysicalBody {
        private final double gravitationalMass;
        private SignedMass(double inertial, double gravitational) { super(TEST_IDS, inertial); gravitationalMass = gravitational; }
        @Override public double getGravitationalMass() { return gravitationalMass; }
    }

    private static final class ClearContributions implements org.junit.jupiter.api.function.Executable {
        private final ForceBreakdownSnapshot data;
        private ClearContributions(ForceBreakdownSnapshot data) { this.data = data; }
        @Override public void execute() { data.contributions().clear(); }
    }

    private static final class Scene {
        private final PhysicsRegistry registry = new PhysicsRegistry(TEST_IDS);
        private final SnapshotGenerator generator = new SnapshotGenerator();
        private final PhysicalBody[] bodies;
        private Scene(PhysicalBody... bodies) {
            this.bodies = bodies;
            for (PhysicalBody body : bodies) registry.bodies.add(body);
        }
        private void prepare() {
            new GravitySolver(registry).updateForces();
            generator.capturePreparedForces(registry);
            publish();
        }
        private void publish() { generator.publish(registry, new Universe(TEST_IDS), null, SnapshotVector.ZERO, new SnapshotContext(1, 0.1, 1, "test")); }
        private EntitySnapshot entity(int index) { return generator.snapshotOf(bodies[index]).orElseThrow(); }
        private ForceBreakdownSnapshot inspect(int observed, int reference) {
            return ForceDiagnostics.calculate(generator.snapshots(), SnapshotGenerator.inspect(entity(observed), reference < 0 ? null : BodyReference.from(entity(reference))));
        }
    }
}
