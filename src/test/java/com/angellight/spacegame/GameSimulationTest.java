package com.angellight.spacegame;

import static org.junit.jupiter.api.Assertions.*;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.DoubleConsumer;
import org.junit.jupiter.api.Test;
import com.angellight.spacegame.math.Angle2D;
import com.angellight.spacegame.math.Vec2;
import com.angellight.spacegame.geometry.Circle;
import com.angellight.spacegame.physics.Collider;
import com.angellight.spacegame.physics.CollisionMaterial;
import com.angellight.spacegame.physics.PhysicalBody;
import com.angellight.spacegame.physics.StructuralIntegrity;
import com.angellight.spacegame.physics.StructuralMaterial;
import com.angellight.spacegame.ship.SpaceShip;
import com.angellight.spacegame.ship.SpaceShipIntent;
import com.angellight.spacegame.ship.Thruster;
import com.angellight.spacegame.snapshot.ForceSampleSnapshot;
import com.angellight.spacegame.snapshot.ShipSnapshot;
import com.angellight.spacegame.snapshot.SnapshotContext;
import com.angellight.spacegame.snapshot.SnapshotGenerator;
import com.angellight.spacegame.snapshot.SnapshotVector;
import com.angellight.spacegame.world.SimulationEnvironment;

class GameSimulationTest {

    @Test
    void authoritativeAdvancementResolvesRigidImpactBetweenPreparedForcePasses() {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        PhysicalBody projectile = new PhysicalBody(state.identification, 1);
        projectile.setCollider(new Collider(new Circle(0.5)));
        projectile.getCollider().setMaterial(new CollisionMaterial(0, 0, 0, false, 1));
        projectile.setPosition(-4, 0);
        projectile.setVelocity(100, 0);
        PhysicalBody target = new PhysicalBody(state.identification, 10);
        target.setCollider(new Collider(new Circle(1)));
        target.getCollider().setMaterial(new CollisionMaterial(0, 0, 0, false, 1));
        state.physics.bodies.add(projectile);
        state.physics.bodies.add(target);

        GameSimulation simulation = new GameSimulation(state);
        simulation.step(0.1, Map.of());

        assertTrue(projectile.getVelocity().x < 0);
        assertTrue(target.getVelocity().x > 0);
        assertEquals(1, simulation.rigidCollisionAdvance().impactsApplied());
        assertEquals(0.1, state.getSimulationSeconds(), 0);
        assertEquals(0, projectile.getAccumulatedForce().x, 0);
        assertEquals(0, target.getAccumulatedForce().x, 0);
    }

    @Test
    void callerSizedIntervalsDriveTranslationRotationAndTheAuthoritativeClock() {
        for (int steps : new int[] {1, 7, 37}) {
            GameState state = com.angellight.spacegame.TestWorlds.create(SimulationEnvironment.EMPTY_SPACE);
            SpaceShip ship = state.getPlayer(1).spacecraft();
            ship.physicalBody.setMass(2);
            ship.physicalBody.setMomentOfInertia(3);
            SpaceShipIntent intent = new SpaceShipIntent(1, 0);
            new GameSimulation(state).advance(0.1, steps, Map.of(1L, intent));
            assertEquals(0.25, ship.physicalBody.getVelocityRef().x, 1e-14);
            assertEquals(2.5 * 0.1 * 0.1 / 2, ship.physicalBody.getPositionRef().x, 1e-14);
            assertEquals(0, ship.physicalBody.getAngularVelocity());
            assertEquals(0.1, state.getSimulationSeconds());
            assertEquals(0, ship.physicalBody.getAccumulatedForceRef().y);
        }
    }

    @Test
    void continuousFailureStopsPreparedThrustAtItsIntraSubdivisionFailureTime() {
        GameState state = com.angellight.spacegame.TestWorlds.create(SimulationEnvironment.EMPTY_SPACE);
        SpaceShip ship = state.getPlayer(1).spacecraft();
        StructuralMaterial material = new StructuralMaterial(2700, 100, 500, 1e9, 1, 1e12, 1e15, 1e15, 10, 0.01, 0.02);
        ship.physicalBody.setStructuralIntegrity(new StructuralIntegrity(material, 100));
        GameSimulation simulation = new GameSimulation(state);

        simulation.advance(0.5, 1, Map.of(1L, new SpaceShipIntent(1, 0)));

        StructuralIntegrity integrity = ship.physicalBody.getStructuralIntegrity();
        assertTrue(ship.isWreck());
        assertTrue(integrity.failureSimulationSeconds() > 0);
        assertTrue(integrity.failureSimulationSeconds() < 0.5);
        double expectedVelocity = SpaceShip.MAX_THRUST_NEWTONS / ship.physicalBody.getMass() * integrity.failureSimulationSeconds();
        assertEquals(expectedVelocity, ship.physicalBody.getVelocity().x, 1e-8);
        assertEquals(0, ship.physicalBody.getAccumulatedForce().x, 0);

        double wreckVelocity = ship.physicalBody.getVelocity().x;
        simulation.advance(0.1, 1, Map.of(1L, new SpaceShipIntent(1, 0)));
        assertEquals(wreckVelocity, ship.physicalBody.getVelocity().x, 0);
    }

    @Test
    void rotatedPropulsionStressUsesConsistentMomentsAndWreckClearsOnlyPreparedThrust() {
        double unrotatedStress = propulsionStressAtHeading(0);
        double rotatedStress = propulsionStressAtHeading(Math.PI / 2);
        assertTrue(unrotatedStress > 0);
        assertEquals(unrotatedStress, rotatedStress, 1e-9, "Rigidly rotating the same prepared propulsion load must not change estimated stress");

        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        SpaceShip ship = state.registerSpacecraft(new SpaceShip(state.identification, state.physics));
        ship.physicalBody.setHeading(new Angle2D(Math.PI / 2));
        ship.updateForces(new SpaceShipIntent(1, 0));
        double expectedTorqueMagnitude = 0;
        for (Thruster thruster : ship.getThrusters()) {
            double force = thruster.throttle() * thruster.maximumThrust();
            double localForceX = thruster.direction().x() * force;
            double localForceY = thruster.direction().y() * force;
            expectedTorqueMagnitude += Math.abs(thruster.mount().x() * localForceY - thruster.mount().y() * localForceX);
        }
        assertTrue(expectedTorqueMagnitude > 0);
        assertEquals(expectedTorqueMagnitude, ship.getPreparedStructuralLoad().torqueMagnitudeNewtonMeters(), 1e-12);

        ship.becomeWreck();
        assertEquals(0, ship.physicalBody.getAccumulatedForce().x, 1e-12);
        assertEquals(0, ship.physicalBody.getAccumulatedForce().y, 1e-12);
        assertEquals(0, ship.physicalBody.getAccumulatedTorque(), 1e-12);
    }

    private static double propulsionStressAtHeading(double heading) {
        GameState state = com.angellight.spacegame.TestWorlds.create(SimulationEnvironment.EMPTY_SPACE);
        SpaceShip ship = state.getFirstPlayer().spacecraft();
        ship.physicalBody.setHeading(new Angle2D(heading));
        long playerId = state.getFirstPlayer().id();
        SpaceShipIntent intent = new SpaceShipIntent(1, heading + 0.25);
        new GameSimulation(state).advance(0.01, 1, Map.of(playerId, intent));
        return ship.physicalBody.getStructuralIntegrity().previousContinuousStressPascals();
    }

    @Test
    void batchAndIndividuallyScheduledStepsHaveIdenticalPhysicalResults() {
        GameState batched = com.angellight.spacegame.TestWorlds.create(SimulationEnvironment.SOLAR_SYSTEM);
        GameState individual = com.angellight.spacegame.TestWorlds.create(SimulationEnvironment.SOLAR_SYSTEM);
        SpaceShipIntent intent = new SpaceShipIntent(0.05, 0.5);
        Map<Long, SpaceShipIntent> commands = Map.of(1L, intent);
        new GameSimulation(batched).advance(0.125, 64, commands);
        GameSimulation simulation = new GameSimulation(individual);
        for (int index = 0; index < 64; index++) simulation.step(0.125 / 64, commands);
        for (int index = 0; index < batched.physics.bodies.size(); index++) exactBody(batched.physics.bodies.get(index), individual.physics.bodies.get(index));
        assertEquals(batched.getSimulationSeconds(), individual.getSimulationSeconds());
    }

    @Test
    void multipleStatePlayersReceiveIndependentIntentsAndUncontrolledCraftStillIntegrate() {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        SpaceShip first = state.registerSpacecraft(new SpaceShip(state.physics.getIdentification(), state.physics));
        SpaceShip second = state.registerSpacecraft(new SpaceShip(state.physics.getIdentification(), state.physics));
        SpaceShip coasting = state.registerSpacecraft(new SpaceShip(state.physics.getIdentification(), state.physics));
        first.physicalBody.setPosition(-1e9, 0);
        second.physicalBody.setPosition(1e9, 0);
        coasting.physicalBody.setPosition(0, 1e9);
        coasting.physicalBody.setVelocity(2, 3);
        state.addPlayer(42, first);
        state.addPlayer(99, second);
        Map<Long, SpaceShipIntent> commands = new LinkedHashMap<>();
        commands.put(99L, new SpaceShipIntent(0.1, -0.5));
        commands.put(42L, new SpaceShipIntent(0.05, 0));
        SnapshotGenerator snapshots = new SnapshotGenerator();
        PreparedObserver observer = new PreparedObserver(state, commands, snapshots);
        new GameSimulation(state).advance(0.1, 20, commands, observer);
        assertEquals(1, observer.calls);
        assertEquals(0.095, observer.time, 1e-14);
        assertEquals(0.025, first.physicalBody.getVelocityRef().x, 1e-14);
        assertTrue(second.physicalBody.getVelocityRef().x > 0.03);
        assertTrue(second.physicalBody.getAngularVelocity() < 0);
        assertEquals(2, coasting.physicalBody.getVelocityRef().x, 1e-14);
        assertEquals(3, coasting.physicalBody.getVelocityRef().y, 1e-14);
        snapshots.publish(state, commands, new SnapshotContext(1, state.getSimulationSeconds(), 1, "test"));
        assertTrue(snapshots.snapshotOf(first.physicalBody).orElseThrow().identity().name().startsWith("SHIP"));
        assertTrue(snapshots.snapshotOf(second.physicalBody).orElseThrow().identity().name().startsWith("SHIP"));
        assertEquals(new SnapshotVector(0.25, 0), snapshots.snapshotOf(first.physicalBody).orElseThrow().component(ShipSnapshot.class).orElseThrow().appliedThrust());
        assertEquals(0.5, snapshots.snapshotOf(second.physicalBody).orElseThrow().component(ForceSampleSnapshot.class).orElseThrow().propulsion().length(), 1e-12);
        assertEquals(SnapshotVector.ZERO, snapshots.snapshotOf(coasting.physicalBody).orElseThrow().component(ShipSnapshot.class).orElseThrow().appliedThrust());
    }

    @Test
    void replacingSimulationRetainsMomentumHeadingPendingForcesAndTime() {
        GameState state = com.angellight.spacegame.TestWorlds.create(SimulationEnvironment.EMPTY_SPACE);
        PhysicalBody body = state.getPlayer(1).spacecraft().physicalBody;
        body.setVelocity(2, 3);
        body.setAngularVelocity(0.25);
        body.getHeadingRef().setAngle(0.7);
        body.addForce(4, 6);
        body.addTorque(2);
        new GameSimulation(state).step(0.125, Map.of());
        assertEquals(2.5, body.getVelocityRef().x);
        assertEquals(3.75, body.getVelocityRef().y);
        double heading = body.getHeadingRef().getTheta();
        double omega = body.getAngularVelocity();
        new GameSimulation(state).step(0.125, Map.of());
        assertEquals(2.5, body.getVelocityRef().x);
        assertEquals(omega, body.getAngularVelocity());
        assertEquals(heading + omega * 0.125, body.getHeadingRef().getTheta(), 1e-14);
        assertEquals(0.25, state.getSimulationSeconds());
    }

    @Test
    void invalidIntervalsAndForeignPlayerIntentsFailBeforeChangingState() {
        GameState state = com.angellight.spacegame.TestWorlds.create(SimulationEnvironment.EMPTY_SPACE);
        PhysicalBody body = state.getPlayer(1).spacecraft().physicalBody;
        GameSimulation simulation = new GameSimulation(state);
        for (double duration : new double[] {0, -1, Double.NaN, Double.POSITIVE_INFINITY}) {
            assertThrows(IllegalArgumentException.class, new Advance(simulation, duration, 1, Map.of()));
        }
        assertThrows(IllegalArgumentException.class, new Advance(simulation, 1, 0, Map.of()));
        assertThrows(IllegalArgumentException.class, new Advance(simulation, 1, 1, Map.of(99L, SpaceShipIntent.NONE)));
        assertEquals(0, state.getSimulationSeconds());
        assertEquals(SnapshotVector.ZERO, SnapshotVector.copyOf(body.getAccumulatedForceRef()));
        assertEquals(0, body.getPositionRef().x);
        assertEquals(0, body.getVelocityRef().x);
    }

    static void exactBody(PhysicalBody expected, PhysicalBody actual) {
        assertEquals(expected.getMass(), actual.getMass());
        assertEquals(expected.getGravitationalMass(), actual.getGravitationalMass());
        assertEquals(SnapshotVector.copyOf(expected.getPositionRef()), SnapshotVector.copyOf(actual.getPositionRef()));
        assertEquals(SnapshotVector.copyOf(expected.getVelocityRef()), SnapshotVector.copyOf(actual.getVelocityRef()));
        assertEquals(SnapshotVector.copyOf(expected.getAccelerationRef()), SnapshotVector.copyOf(actual.getAccelerationRef()));
        assertEquals(SnapshotVector.copyOf(expected.getAccumulatedForceRef()), SnapshotVector.copyOf(actual.getAccumulatedForceRef()));
        assertEquals(expected.getAccumulatedTorque(), actual.getAccumulatedTorque());
        assertEquals(expected.getAngularVelocity(), actual.getAngularVelocity());
        assertEquals(expected.getAngularAcceleration(), actual.getAngularAcceleration());
        assertEquals(expected.getMomentOfInertia(), actual.getMomentOfInertia());
        assertEquals(expected.getHeadingRef().getCos(), actual.getHeadingRef().getCos());
        assertEquals(expected.getHeadingRef().getSin(), actual.getHeadingRef().getSin());
    }

    private record Advance(GameSimulation simulation, double seconds, int steps, Map<Long, SpaceShipIntent> intents) implements org.junit.jupiter.api.function.Executable {
        @Override public void execute() { simulation.advance(seconds, steps, intents); }
    }
    private static final class PreparedObserver implements DoubleConsumer {
        private final GameState state;
        private final Map<Long, SpaceShipIntent> commands;
        private final SnapshotGenerator snapshots;
        private int calls;
        private double time;
        private PreparedObserver(GameState state, Map<Long, SpaceShipIntent> commands, SnapshotGenerator snapshots) { this.state = state; this.commands = commands; this.snapshots = snapshots; }
        @Override public void accept(double seconds) { calls++; time = seconds; snapshots.capturePreparedForces(state, commands, seconds); }
    }
}
