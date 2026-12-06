package com.angellight.spacegame;

import static org.junit.jupiter.api.Assertions.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import com.angellight.spacegame.math.Vec2;
import com.angellight.spacegame.physics.PhysicsRegistry;
import com.angellight.spacegame.ship.SpaceShip;
import com.angellight.spacegame.world.BodyFactory;
import com.angellight.spacegame.world.CelestialBody;
import com.angellight.spacegame.world.SimulationEnvironment;
import com.angellight.spacegame.world.StarSystem;
import com.angellight.spacegame.world.Universe;

class GameStateTest {
    private static final IDGenerator TEST_IDS = new IDGenerator();

    @Test
    void stateConstructionIsEmptyAndStartupAloneGeneratesTheSelectedWorld() {
        GameState empty = new GameState(SimulationEnvironment.SOLAR_SYSTEM);
        assertEquals(0, empty.universe.starSystems.size());
        assertEquals(0, empty.physics.bodies.size());
        assertTrue(copy(empty.players).isEmpty());
        assertTrue(copy(empty.spacecraft).isEmpty());
        for (SimulationEnvironment environment : SimulationEnvironment.values()) {
            GameState state = GameInitializer.create(environment);
            int expected = environment == SimulationEnvironment.SOLAR_SYSTEM ? 4 : environment == SimulationEnvironment.SINGLE_PLANET ? 2 : environment == SimulationEnvironment.COMBAT_TEST ? 4 : 1;
            assertEquals(expected, state.physics.bodies.size());
            assertEquals(1, copy(state.players).size());
            List<SpaceShip> stateShips = copy(state.spacecraft);
            assertEquals(environment == SimulationEnvironment.COMBAT_TEST ? 4 : 1, stateShips.size());
            assertTrue(stateShips.contains(state.getPlayer(1).spacecraft()));
            SpaceShip ship = state.getPlayer(1).spacecraft();
            assertSame(ship.physicalBody, state.physics.bodies.get(expected - 1));
            assertEquals(0, state.getSimulationSeconds());
            for (StarSystem system : state.universe.starSystems) {
                assertSame(state.physics, system.getPhysicsRegistry());
                for (CelestialBody body : system.bodies) assertSame(body.physicalBody, findPhysical(state, body));
            }
        }
    }

    @Test
    void adoptingCustomHierarchyAndTimeRetainsInstancesAndNeverRunsStartup() {
        PhysicsRegistry physics = new PhysicsRegistry(TEST_IDS);
        Universe universe = new Universe(TEST_IDS);
        StarSystem system = new StarSystem(physics.getIdentification(), physics);
        universe.starSystems.add(system);
        CelestialBody planet = BodyFactory.forSystem(system.getIdentification(), system).planet().mass(7e11).radius(100).position(300, 400).velocity(5, 6).spawn();
        GameState state = new GameState(physics.getIdentification(), universe, physics, SimulationEnvironment.EMPTY_SPACE, 1234.5);
        SpaceShip ship = new SpaceShip(physics.getIdentification(), physics);
        ship.physicalBody.setPosition(999, 888);
        ship.physicalBody.setVelocity(7, 8);
        ship.physicalBody.setAngularVelocity(0.25);
        state.addPlayer(42, ship);
        GameSimulation first = new GameSimulation(state);
        assertSame(state, first.getState());
        assertSame(universe, state.universe);
        assertSame(physics, state.physics);
        assertEquals(2, physics.bodies.size());
        assertEquals(1, universe.starSystems.size());
        assertSame(planet, copy(system.bodies).get(0));
        assertEquals(1234.5, state.getSimulationSeconds());
        assertEquals(999, ship.physicalBody.getPositionRef().x);
        assertEquals(888, ship.physicalBody.getPositionRef().y);
        first.step(0.01, Map.of());
        Vec2 beforeResume = ship.physicalBody.getPosition();
        GameSimulation resumed = new GameSimulation(state);
        assertEquals(beforeResume.x, ship.physicalBody.getPositionRef().x);
        assertEquals(beforeResume.y, ship.physicalBody.getPositionRef().y);
        resumed.step(0.02, Map.of());
        assertEquals(1234.53, state.getSimulationSeconds(), 1e-12);
        assertSame(planet.physicalBody, physics.bodies.get(0));
        assertSame(ship.physicalBody, physics.bodies.get(1));
        assertEquals(1, universe.starSystems.size());
    }

    @Test
    void registrationIsIdentityIdempotentAndRejectsConflictingOwnershipBeforeMutation() {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        SpaceShip ship = new SpaceShip(state.physics.getIdentification(), state.physics);
        GameState.Player player = state.addPlayer(42, ship);
        assertSame(player, state.addPlayer(42, ship));
        assertSame(ship, state.registerSpacecraft(ship));
        assertEquals(1, state.physics.bodies.size());
        assertEquals(1, copy(state.spacecraft).size());
        assertEquals(1, copy(state.players).size());
        expectRegistrationFailure(state, 42, new SpaceShip(state.physics.getIdentification(), state.physics));
        expectRegistrationFailure(state, 43, ship);
        expectRegistrationFailure(state, -1, new SpaceShip(state.physics.getIdentification(), state.physics));
        expectRegistrationFailure(state, 44, new SpaceShip(TEST_IDS, new PhysicsRegistry(TEST_IDS)));
        assertEquals(1, state.physics.bodies.size());
        assertEquals(1, copy(state.players).size());
        assertEquals(1, copy(state.spacecraft).size());
        var iterator = state.spacecraft.iterator();
        iterator.next();
        assertThrows(UnsupportedOperationException.class, new RemoveMember(iterator));
    }

    @Test
    void independentlyOwnedStatesDoNotShareRegistriesOrClocks() {
        GameState first = GameInitializer.create(SimulationEnvironment.EMPTY_SPACE);
        GameState second = GameInitializer.create(SimulationEnvironment.EMPTY_SPACE);
        first.getPlayer(1).spacecraft().physicalBody.setVelocity(1, 2);
        new GameSimulation(first).step(0.25, Map.of());
        assertNotSame(first.physics, second.physics);
        assertNotSame(first.getPlayer(1).spacecraft(), second.getPlayer(1).spacecraft());
        assertEquals(0, second.getSimulationSeconds());
        assertEquals(0, second.getPlayer(1).spacecraft().physicalBody.getPositionRef().x);
        assertEquals(0.25, first.getSimulationSeconds());
    }

    private static com.angellight.spacegame.physics.PhysicalBody findPhysical(GameState state, CelestialBody celestial) {
        for (var body : state.physics.bodies) if (body == celestial.physicalBody) {
            return body;
        }
        throw new AssertionError("Hierarchy body missing from shared physical registry");
    }

    private static <T> List<T> copy(Iterable<T> values) {
        List<T> result = new ArrayList<>();
        for (T value : values) result.add(value);
        return result;
    }

    private static void expectRegistrationFailure(GameState state, long id, SpaceShip ship) {
        assertThrows(IllegalArgumentException.class, new RegisterPlayer(state, id, ship));
    }

    private record RegisterPlayer(GameState state, long id, SpaceShip ship) implements org.junit.jupiter.api.function.Executable {
        @Override public void execute() { state.addPlayer(id, ship); }
    }
    private record RemoveMember(java.util.Iterator<?> iterator) implements org.junit.jupiter.api.function.Executable {
        @Override public void execute() { iterator.remove(); }
    }
}
