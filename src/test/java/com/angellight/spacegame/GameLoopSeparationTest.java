package com.angellight.spacegame;

import com.angellight.spacegame.ui.UIRegistry;
import static org.junit.jupiter.api.Assertions.*;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import com.angellight.engine.input.KeyboardState;
import com.angellight.engine.input.MouseInput;
import com.angellight.spacegame.math.Vec2;
import com.angellight.spacegame.physics.PhysicsRegistry;
import com.angellight.spacegame.render.RenderableRegistry;
import com.angellight.spacegame.ship.SpaceShip;
import com.angellight.spacegame.ship.SpaceShipControls;
import com.angellight.spacegame.ship.SpaceShipIntent;
import com.angellight.spacegame.ship.SpaceShipView;
import com.angellight.spacegame.snapshot.SnapshotVector;
import com.angellight.spacegame.world.SimulationEnvironment;

class GameLoopSeparationTest {

    private static final MouseInput NO_MOUSE = new MouseInput(false, 0, 0, Set.of());

    @Test
    void contactFreeDesktopStateAndSnapshotsRemainEquivalentToTheFrozenLoopInExistingEnvironments() {
        for (SimulationEnvironment environment : new SimulationEnvironment[] {SimulationEnvironment.SOLAR_SYSTEM, SimulationEnvironment.SINGLE_PLANET, SimulationEnvironment.EMPTY_SPACE}) {
            Controls expectedControls = new Controls();
            Controls actualControls = new Controls();
            PhysicsRegistry expectedPhysics = new PhysicsRegistry(new IDGenerator());
            PhysicsRegistry actualPhysics = new PhysicsRegistry(new IDGenerator());
            LegacyGameLoopReference expected = new LegacyGameLoopReference(expectedPhysics, new RenderableRegistry(), expectedControls, environment);
            GameLoop actual = new GameLoop(new GameStateProvider(com.angellight.spacegame.TestWorlds.create(actualPhysics.getIdentification(), actualPhysics, environment)), 1, new RenderableRegistry(), new UIRegistry(), actualControls, GameLoop.PHYSICS_SUBSTEPS);
            assertPhysicalSnapshots(expected.getEntitySnapshots(), actual.getEntitySnapshots());
            // Collision response now has its own continuous trajectory tests.
            expected.getPlayer().physicalBody.setPosition(2e11, -2e11);
            actual.getPlayer().physicalBody.setPosition(2e11, -2e11);
            float[] rates = {1, 1, 0, 2, 0.5f, 3, 0, 1};
            double[] durations = {1d / 240, 0.01, 0.1, 1d / 60, 0.03, 0.1, 0.5, 0.02};
            for (int index = 0; index < rates.length; index++) {
                SpaceShipIntent command = index % 3 == 0 ? SpaceShipIntent.NONE : new SpaceShipIntent((0.25 - index * 0.02) / 5, -0.5);
                expectedControls.intent = actualControls.intent = command;
                expectedControls.rate = actualControls.rate = rates[index];
                expected.step(durations[index], new KeyboardState(), NO_MOUSE);
                actual.step(durations[index], new KeyboardState(), NO_MOUSE);
                for (int body = 0; body < expectedPhysics.bodies.size(); body++) assertBodyEquivalent(expectedPhysics.bodies.get(body), actualPhysics.bodies.get(body));
                assertPhysicalSnapshots(expected.getEntitySnapshots(), actual.getEntitySnapshots());
                assertVectorEquivalent(SnapshotVector.copyOf(expected.getPlayerForce()), SnapshotVector.copyOf(actual.getPlayerForce()));
                assertVectorEquivalent(SnapshotVector.copyOf(expected.getPlayerThrust()), SnapshotVector.copyOf(actual.getPlayerThrust()));
                assertEquals(expectedControls.intentSamples, actualControls.intentSamples);
                assertEquals(expectedControls.timeSamples, actualControls.timeSamples);
            }
        }
    }

    private static void assertPhysicalSnapshots(java.util.List<com.angellight.spacegame.snapshot.EntitySnapshot> expected, java.util.List<com.angellight.spacegame.snapshot.EntitySnapshot> actual) {
        assertEquals(expected.size(), actual.size());
        for (int i = 0; i < expected.size(); i++) {
            assertEquals(expected.get(i).identity(), actual.get(i).identity());
            assertEquals(expected.get(i).context(), actual.get(i).context());
            var a = expected.get(i).physics();
            var b = actual.get(i).physics();
            assertEquals(a.mass(), b.mass());
            assertEquals(a.gravitationalMass(), b.gravitationalMass());
            assertVectorEquivalent(a.position(), b.position());
            assertVectorEquivalent(a.velocity(), b.velocity());
            assertVectorEquivalent(a.acceleration(), b.acceleration());
            assertVectorEquivalent(a.appliedForce(), b.appliedForce());
            assertVectorEquivalent(a.momentum(), b.momentum());
            assertEquivalent(a.heading(), b.heading());
            assertEquivalent(a.angularVelocity(), b.angularVelocity());
            assertEquivalent(a.angularAcceleration(), b.angularAcceleration());
            assertEquivalent(a.torque(), b.torque());
            assertEquivalent(a.angularMomentum(), b.angularMomentum());
            assertEquals(a.momentOfInertia(), b.momentOfInertia());
            assertEquals(a.collisionRadius(), b.collisionRadius());
        }
    }

    private static void assertBodyEquivalent(com.angellight.spacegame.physics.PhysicalBody expected, com.angellight.spacegame.physics.PhysicalBody actual) {
        assertEquals(expected.getMass(), actual.getMass());
        assertEquals(expected.getGravitationalMass(), actual.getGravitationalMass());
        assertVectorEquivalent(SnapshotVector.copyOf(expected.getPositionRef()), SnapshotVector.copyOf(actual.getPositionRef()));
        assertVectorEquivalent(SnapshotVector.copyOf(expected.getVelocityRef()), SnapshotVector.copyOf(actual.getVelocityRef()));
        assertVectorEquivalent(SnapshotVector.copyOf(expected.getAccelerationRef()), SnapshotVector.copyOf(actual.getAccelerationRef()));
        assertVectorEquivalent(SnapshotVector.copyOf(expected.getAccumulatedForceRef()), SnapshotVector.copyOf(actual.getAccumulatedForceRef()));
        assertEquivalent(expected.getAccumulatedTorque(), actual.getAccumulatedTorque());
        assertEquivalent(expected.getAngularVelocity(), actual.getAngularVelocity());
        assertEquivalent(expected.getAngularAcceleration(), actual.getAngularAcceleration());
        assertEquals(expected.getMomentOfInertia(), actual.getMomentOfInertia());
        assertEquivalent(expected.getHeadingRef().getCos(), actual.getHeadingRef().getCos());
        assertEquivalent(expected.getHeadingRef().getSin(), actual.getHeadingRef().getSin());
    }

    private static void assertVectorEquivalent(SnapshotVector expected, SnapshotVector actual) {
        assertEquivalent(expected.x(), actual.x());
        assertEquivalent(expected.y(), actual.y());
    }

    private static void assertEquivalent(double expected, double actual) {
        double tolerance = Math.max(1e-7, 4096 * Math.max(Math.ulp(expected), Math.ulp(actual)));
        assertEquals(expected, actual, tolerance);
    }

    @Test
    void attachingDesktopPresentationDoesNotGenerateResetOrDuplicateExistingState() {
        GameState state = com.angellight.spacegame.TestWorlds.create(SimulationEnvironment.SOLAR_SYSTEM);
        SpaceShip player = state.getPlayer(1).spacecraft();
        player.physicalBody.setPosition(1e12, -1e12);
        player.physicalBody.setVelocity(7, 8);
        new GameSimulation(state).step(0.125, Map.of());
        SnapshotVector position = SnapshotVector.copyOf(player.physicalBody.getPosition());
        double elapsed = state.getSimulationSeconds();
        int count = state.physics.bodies.size();
        Controls controls = new Controls();
        controls.rate = 0;
        RenderableRegistry visuals = new RenderableRegistry();
        GameLoop adapter = new GameLoop(new GameStateProvider(state), 1, visuals, new UIRegistry(), controls, GameLoop.PHYSICS_SUBSTEPS);
        assertSame(state, adapter.getState());
        assertSame(player, adapter.getPlayer());
        assertEquals(position, adapter.getPlayerSnapshot().physics().position());
        assertEquals(elapsed, adapter.getPlayerSnapshot().context().simulationSeconds());
        assertEquals(count, state.physics.bodies.size());
        assertSame(player.renderable, visuals.getFollowTarget());
        adapter.step(1, new KeyboardState(), NO_MOUSE);
        assertEquals(position, adapter.getPlayerSnapshot().physics().position());
        assertEquals(elapsed, state.getSimulationSeconds());
        assertEquals(count, state.physics.bodies.size());
    }

    @Test
    void adapterSubdivisionIsConfigurableWithoutChangingTheStandaloneSimulation() {
        GameState state = com.angellight.spacegame.TestWorlds.create(SimulationEnvironment.EMPTY_SPACE);
        Controls controls = new Controls();
        controls.intent = new SpaceShipIntent(0.2, 0);
        GameLoop adapter = new GameLoop(new GameStateProvider(state), 1, new RenderableRegistry(), new UIRegistry(), controls, 7);
        adapter.step(0.1, new KeyboardState(), NO_MOUSE);
        assertEquals(0.1 * 0.1 * 8d / 14d, adapter.getPlayer().physicalBody.getPositionRef().x, 1e-14);
        assertEquals(0.1, state.getSimulationSeconds());
        assertEquals(1, controls.intentSamples);
        assertEquals(1, controls.timeSamples);
    }

    @Test
    void clientSelectsAnExplicitPlayerAndBindsLaterEntitiesWithoutChangingPhysicalRegistration() {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        SpaceShip first = new SpaceShip(state.physics.getIdentification(), state.physics);
        SpaceShip second = new SpaceShip(state.physics.getIdentification(), state.physics);
        first.physicalBody.setPosition(-1e9, 0);
        second.physicalBody.setPosition(1e9, 0);
        state.addPlayer(42, first);
        state.addPlayer(99, second);
        RenderableRegistry visuals = new RenderableRegistry();
        Controls controls = new Controls();
        controls.intent = new SpaceShipIntent(0.1, 0);
        GameLoop adapter = new GameLoop(new GameStateProvider(state), 99, visuals, new UIRegistry(), controls, 5);
        assertSame(second, adapter.getPlayer());
        assertSame(second.renderable, visuals.getFollowTarget());
        adapter.step(0.1, new KeyboardState(), NO_MOUSE);
        assertEquals(0.05, second.physicalBody.getVelocityRef().x, 1e-14);
        assertEquals(0, first.physicalBody.getVelocityRef().y, 1e-14);
        SpaceShip added = state.registerSpacecraft(new SpaceShip(state.physics.getIdentification(), state.physics));
        assertFalse(visuals.contains(added.renderable));
        controls.rate = 0;
        adapter.step(1, new KeyboardState(), NO_MOUSE);
        assertTrue(visuals.contains(added.renderable));
        assertEquals(3, state.physics.bodies.size());
        assertSame(second.renderable, visuals.getFollowTarget());
        assertTrue(adapter.getEntitySnapshot(first.physicalBody).orElseThrow().identity().name().startsWith("SHIP"));
        assertTrue(adapter.getEntitySnapshot(added.physicalBody).orElseThrow().identity().name().startsWith("SHIP"));
        visuals.remove(second.renderable);
        adapter.step(1, new KeyboardState(), NO_MOUSE);
        assertFalse(visuals.contains(second.renderable), "Client-only hiding must not be undone by authoritative membership");
        assertNull(visuals.getFollowTarget());
        assertEquals(3, state.physics.bodies.size());
    }

    private static final class Controls implements SpaceShipControls {
        private SpaceShipIntent intent = SpaceShipIntent.NONE;
        private float rate = 1;
        private int intentSamples;
        private int timeSamples;
        @Override public SpaceShipIntent collectIntent(KeyboardState keyboard, SpaceShipView ship) { intentSamples++; return intent; }
        @Override public float collectTimeAcceleration(KeyboardState keyboard) { timeSamples++; return rate; }
    }
}
