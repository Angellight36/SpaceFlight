package com.angellight.spacegame.physics;

// TODO [DAMAGE-REWORK] Review this code when reworking damage and collision results.

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Random;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import com.angellight.spacegame.GameInitializer;
import com.angellight.spacegame.GameSimulation;
import com.angellight.spacegame.GameState;
import com.angellight.spacegame.math.Vec2;
import com.angellight.spacegame.ship.SpaceShipIntent;
import com.angellight.spacegame.snapshot.EntitySnapshot;
import com.angellight.spacegame.snapshot.OrbitSnapshot;
import com.angellight.spacegame.snapshot.SnapshotContext;
import com.angellight.spacegame.snapshot.SnapshotGenerator;
import com.angellight.spacegame.world.SimulationEnvironment;

class RestingContactDeterminismTest {
    private static final double PLANET_OMEGA = 2 * Math.PI / 86400;
    private static final int TICKS_PER_SECOND = DeterministicPhysicsScenario.BASELINE_TICKS_PER_SECOND;
    private static final int SUBDIVISIONS = DeterministicPhysicsScenario.BASELINE_SUBDIVISIONS;

    @TempDir
    Path temporaryDirectory;

    @Test
    void seededInitializationAndExplicitSurfacePoseAreRepeatable() {
        GameState firstSeeded = GameInitializer.create(SimulationEnvironment.SINGLE_PLANET, new Random(71));
        GameState secondSeeded = GameInitializer.create(SimulationEnvironment.SINGLE_PLANET, new Random(71));
        Vec2 firstRandomPosition = firstSeeded.getFirstPlayer().spacecraft().physicalBody.getPosition();
        Vec2 secondRandomPosition = secondSeeded.getFirstPlayer().spacecraft().physicalBody.getPosition();
        assertEquals(firstRandomPosition.x, secondRandomPosition.x, 0);
        assertEquals(firstRandomPosition.y, secondRandomPosition.y, 0);

        DeterministicPhysicsScenario.Configuration configuration = config(71, 0.73, 0, 0.2, 0.04, -0.01, 0.002, SpaceShipIntent.NONE);
        DeterministicPhysicsScenario first = DeterministicPhysicsScenario.create(configuration);
        DeterministicPhysicsScenario second = DeterministicPhysicsScenario.create(configuration);
        assertStateEquals(first.ship().physicalBody, second.ship().physicalBody, 0);
        assertEquals(configuration.surfaceAngleRadians(), first.configuration().surfaceAngleRadians(), 0);
        assertEquals(1d / TICKS_PER_SECOND, configuration.tickSeconds(), 0);
        assertEquals(SUBDIVISIONS, configuration.subdivisions());
    }

    @Test
    void hudSurfaceGapMatchesTheDetectorConvexGeometryGap() {
        DeterministicPhysicsScenario scenario = DeterministicPhysicsScenario.create(config(12, 1.13, 0, 0, 0, 0, PLANET_OMEGA, SpaceShipIntent.NONE));
        SnapshotGenerator snapshots = new SnapshotGenerator();
        snapshots.publish(scenario.state(), Map.of(), new SnapshotContext(0, 0, 1, "diagnostic"));
        EntitySnapshot shipSnapshot = snapshots.snapshotOf(scenario.ship().physicalBody).orElseThrow();
        OrbitSnapshot hudOrbit = shipSnapshot.nearestOrbit().orElseThrow();
        RigidCollisionDetector.Contact detectorContact = new RigidCollisionDetector().contactAtCurrentState(scenario.ship().physicalBody, scenario.planet());

        assertTrue(detectorContact != null);
        assertTrue(hudOrbit.surfaceSeparation().isPresent());
        assertEquals(detectorContact.separation(), hudOrbit.surfaceSeparation().getAsDouble(), 1e-7,
                "The HUD and detector should report the same signed ConvexContact gap for these captured shapes");
    }

    @Test
    void optInTraceCapturesContactPhasesAndDoesNotChangeTheSimulation() throws IOException {
        DeterministicPhysicsScenario traced = DeterministicPhysicsScenario.create(config(9, 0, 0, 0, 0, 0, PLANET_OMEGA, SpaceShipIntent.NONE));
        DeterministicPhysicsScenario control = DeterministicPhysicsScenario.create(config(9, 0, 0, 0, 0, 0, PLANET_OMEGA, SpaceShipIntent.NONE));
        Path tracePath = temporaryDirectory.resolve("resting-contact.csv");
        try (RigidContactTrace trace = RigidContactTrace.open(tracePath)) {
            traced.enableTrace(trace);
            traced.advanceTicks(120, SpaceShipIntent.NONE);
            control.advanceTicks(120, SpaceShipIntent.NONE);
            assertNull(trace.failureMessage());
        }

        assertStateEquals(traced.ship().physicalBody, control.ship().physicalBody, 1e-10);
        assertEquals(traced.simulation().rigidCollisionWork().overlapCorrections(), control.simulation().rigidCollisionWork().overlapCorrections());
        List<String> lines = Files.readAllLines(tracePath);
        assertTrue(lines.size() > 1, "Opt-in trace should contain at least one sample row");
        String header = lines.get(0);
        assertTrue(header.contains("separation_tolerance_m"));
        assertTrue(header.contains("body_a") && header.contains("body_b"));
        assertTrue(header.contains("contact_x_m") && header.contains("normal_x") && header.contains("tangent_x"));
        assertTrue(header.contains("a_vx_mps") && header.contains("a_omega_radps"));
        assertTrue(header.contains("a_force_x_n") && header.contains("a_torque_nm"));
        assertTrue(header.contains("normal_reaction_n") && header.contains("friction_reaction_n"));
        assertTrue(header.contains("force_first_iterations") && header.contains("velocity_residual") && header.contains("force_final_residual"));
        assertTrue(header.contains("overlap_iterations") && header.contains("correction_b_dx_m"));
        assertTrue(header.contains("separation_before_m") && header.contains("separation_after_m"));
        assertTrue(containsEvent(lines, "CONTACT,"), "Final subdivisions should carry solved contact and phase measurements");
        assertTrue(containsEvent(lines, "INTEGRATION,"), "Trace should capture signed separation before and after integration");
        int headerColumns = lines.get(0).split(",", -1).length;
        for (int index = 1; index < lines.size(); index++) {
            assertEquals(headerColumns, lines.get(index).split(",", -1).length, "CSV row width at line " + (index + 1));
        }
    }

    @Test
    void optInTraceCanSampleEveryPhysicsSubdivision() throws IOException {
        DeterministicPhysicsScenario scenario = DeterministicPhysicsScenario.create(config(19, 0, 0, 0, 0, 0, PLANET_OMEGA, SpaceShipIntent.NONE));
        Path tracePath = temporaryDirectory.resolve("all-subdivisions.csv");
        try (RigidContactTrace trace = RigidContactTrace.open(tracePath, true)) {
            trace.setBodyFilter(scenario.ship().physicalBody.getID());
            scenario.enableTrace(trace);
            scenario.advanceTicks(1, SpaceShipIntent.NONE);
            assertNull(trace.failureMessage());
        }

        boolean[] sampled = new boolean[SUBDIVISIONS];
        for (String row : Files.readAllLines(tracePath)) {
            String[] fields = row.split(",", -1);
            if (fields.length > 2 && fields[1].equals("0")) {
                sampled[Integer.parseInt(fields[2])] = true;
            }
        }
        for (int subdivision = 0; subdivision < SUBDIVISIONS; subdivision++) {
            assertTrue(sampled[subdivision], "The contact trace must include physics subdivision " + subdivision);
        }
    }

    @Test
    void optInTraceSuppressesContactsUntilAFollowedBodyIsAssigned() throws IOException {
        DeterministicPhysicsScenario scenario = DeterministicPhysicsScenario.create(config(29, 0, 0, 0, 0, 0, PLANET_OMEGA, SpaceShipIntent.NONE));
        Path tracePath = temporaryDirectory.resolve("unassigned-contact-trace.csv");
        try (RigidContactTrace trace = RigidContactTrace.open(tracePath, true)) {
            trace.setBodyFilter(-1);
            scenario.enableTrace(trace);
            scenario.advanceTicks(1, SpaceShipIntent.NONE);
            assertNull(trace.failureMessage());
        }

        assertEquals(1, Files.readAllLines(tracePath).size(), "An unavailable followed body must not expand the recording to every contact");
    }

    @Test
    void surfaceRestIsFiniteAndAdvancesAtSeveralAngles() {
        double[] angles = new double[] {0, 0.37, 1.21, 2.49};
        for (double angle : angles) {
            DeterministicPhysicsScenario scenario = DeterministicPhysicsScenario.create(config(20261207, angle, 0, 0, 0, 0, PLANET_OMEGA, SpaceShipIntent.NONE));
            scenario.advanceTicks(TICKS_PER_SECOND * 2, SpaceShipIntent.NONE);
            assertEquals(2, scenario.state().getSimulationSeconds(), 1e-10);
            assertFinite(scenario.ship().physicalBody);
            assertTrue(scenario.simulation().rigidCollisionWork().convergenceFailures() == 0,
                    "No convergence failure at surface angle " + angle);
        }
    }

    @Test
    void smallRockingDisturbanceStaysBoundedAndDoesNotDepleteTheHull() {
        DeterministicPhysicsScenario scenario = DeterministicPhysicsScenario.create(config(20261207, 0.37, 0, 0, 0, 0, 1e-6, SpaceShipIntent.NONE));
        PhysicalBody hull = scenario.ship().physicalBody;
        double peakRocking = 0;
        long impacts = 0;
        for (int tick = 0; tick < 12 * TICKS_PER_SECOND; tick++) {
            scenario.advanceTicks(1);
            Vec2 position = hull.getPosition();
            Vec2 center = scenario.planet().getPosition();
            double angle = hull.getHeading().getTheta() - Math.atan2(position.y - center.y, position.x - center.x);
            peakRocking = Math.max(peakRocking, Math.abs(Math.atan2(Math.sin(angle), Math.cos(angle))));
            impacts += scenario.simulation().rigidCollisionWork().impactEvents();
        }
        assertEquals(12, scenario.state().getSimulationSeconds(), 1e-10);
        assertEquals(hull.getStructuralIntegrity().maxIntegrity(), hull.getStructuralIntegrity().integrity(), 0);
        assertTrue(peakRocking < 2e-8, "peak surface-relative rocking in radians=" + peakRocking);
        assertEquals(0, impacts);
    }

    @Test
    void headfirstImpactWithoutInputRecordsAnImpactAndKeepsAdvancing() {
        DeterministicPhysicsScenario scenario = DeterministicPhysicsScenario.create(config(101, 0.4, 0.05, Math.PI, -0.001, 0, 0, SpaceShipIntent.NONE));
        long impacts = 0;
        for (int tick = 0; tick < TICKS_PER_SECOND * 3; tick++) {
            scenario.advanceTicks(1, SpaceShipIntent.NONE);
            impacts += scenario.simulation().rigidCollisionWork().impactEvents();
        }

        assertTrue(impacts > 0, "The small headfirst approach should reach the surface");
        assertEquals(3, scenario.state().getSimulationSeconds(), 1e-10);
        assertFinite(scenario.ship().physicalBody);
    }

    @Test
    void inwardThrustAndRotationInputRemainControllableOnTheSurface() {
        double surfaceAngle = 0.2;
        double inwardHeading = surfaceAngle + Math.PI;
        DeterministicPhysicsScenario thrust = DeterministicPhysicsScenario.create(config(102, surfaceAngle, 0, 0, 0, 0, 0, new SpaceShipIntent(1, inwardHeading, 0)));
        thrust.advanceTicks(TICKS_PER_SECOND, new SpaceShipIntent(1, inwardHeading, 0));
        assertEquals(1, thrust.state().getSimulationSeconds(), 1e-10);
        assertFinite(thrust.ship().physicalBody);

        DeterministicPhysicsScenario turning = DeterministicPhysicsScenario.create(config(103, surfaceAngle, Math.PI, 0, 0, 0, 0, new SpaceShipIntent(0.1, surfaceAngle, 0)));
        turning.advanceTicks(TICKS_PER_SECOND, new SpaceShipIntent(0.1, surfaceAngle, 0));
        assertEquals(1, turning.state().getSimulationSeconds(), 1e-10);
        assertFinite(turning.ship().physicalBody);
    }

    private static DeterministicPhysicsScenario.Configuration config(long seed, double surfaceAngle, double clearance, double orientationOffset, double radialVelocity, double tangentialVelocity, double relativeAngularVelocity, SpaceShipIntent input) {
        return new DeterministicPhysicsScenario.Configuration(seed, surfaceAngle, clearance, orientationOffset, radialVelocity, tangentialVelocity, relativeAngularVelocity, PLANET_OMEGA, TICKS_PER_SECOND, SUBDIVISIONS, input);
    }

    private static void assertStateEquals(PhysicalBody first, PhysicalBody second, double tolerance) {
        Vec2 firstPosition = first.getPosition();
        Vec2 secondPosition = second.getPosition();
        Vec2 firstVelocity = first.getVelocity();
        Vec2 secondVelocity = second.getVelocity();
        assertEquals(firstPosition.x, secondPosition.x, tolerance);
        assertEquals(firstPosition.y, secondPosition.y, tolerance);
        assertEquals(firstVelocity.x, secondVelocity.x, tolerance);
        assertEquals(firstVelocity.y, secondVelocity.y, tolerance);
        assertEquals(first.getHeading().getTheta(), second.getHeading().getTheta(), tolerance);
        assertEquals(first.getAngularVelocity(), second.getAngularVelocity(), tolerance);
    }

    private static void assertFinite(PhysicalBody body) {
        Vec2 position = body.getPosition();
        Vec2 velocity = body.getVelocity();
        assertTrue(Double.isFinite(position.x) && Double.isFinite(position.y));
        assertTrue(Double.isFinite(velocity.x) && Double.isFinite(velocity.y));
        assertTrue(Double.isFinite(body.getAngularVelocity()));
        assertFalse(Double.isNaN(body.getHeading().getTheta()));
    }

    private static boolean containsEvent(List<String> lines, String prefix) {
        for (String line : lines) {
            if (line.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }
}
