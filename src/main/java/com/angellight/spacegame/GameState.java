package com.angellight.spacegame;

import java.util.Objects;
import com.angellight.engine.Registry;
import com.angellight.spacegame.physics.PhysicsRegistry;
import com.angellight.spacegame.ship.SpaceShip;
import com.angellight.spacegame.world.SimulationEnvironment;
import com.angellight.spacegame.world.StarSystem;
import com.angellight.spacegame.world.Universe;

/**
 * Owns one simulation's world, entity registrations, player associations and SI
 * clock. Like SurviveOneNight, shared registries hold the actual entity objects;
 * unlike its static state, instances permit independent or resumed worlds.
 * Construction adopts state only: it never generates contents or resets bodies.
 */
public final class GameState {
    public final Universe universe;
    public final PhysicsRegistry physics;
    private final Registry<SpaceShip> registeredSpacecraft = new Registry<>();
    private final Registry<Player> registeredPlayers = new Registry<>();
    /** Read-only live membership; use registerSpacecraft/addPlayer to preserve physical registration. */
    public final Iterable<SpaceShip> spacecraft = registeredSpacecraft;
    public final Iterable<Player> players = registeredPlayers;
    private final SimulationEnvironment environment;
    private double simulationSeconds;

    /** Creates empty state, not the selected environment's startup contents. */
    public GameState(SimulationEnvironment environment) {
        this(new Universe(), new PhysicsRegistry(), environment, 0);
    }

    /** Adopts existing hierarchy, registry and clock; future loading can rebuild these same references without generation. */
    public GameState(Universe universe, PhysicsRegistry physics, SimulationEnvironment environment, double simulationSeconds) {
        this.universe = Objects.requireNonNull(universe, "universe");
        this.physics = Objects.requireNonNull(physics, "physics");
        this.environment = Objects.requireNonNull(environment, "environment");
        if (!Double.isFinite(simulationSeconds) || simulationSeconds < 0) throw new IllegalArgumentException("Simulation time must be finite and nonnegative");
        for (StarSystem system : universe.starSystems) {
            if (system.getPhysicsRegistry() != physics) throw new IllegalArgumentException("Star systems must use the state's physical registry");
        }
        this.simulationSeconds = simulationSeconds;
    }

    /** Registers the existing ship and its owned physical component, without copying either. */
    public SpaceShip registerSpacecraft(SpaceShip ship) {
        Objects.requireNonNull(ship, "ship");
        if (ship.getPhysicsRegistry() != physics) throw new IllegalArgumentException("Spacecraft must use the state's physical registry");
        ship.spawn();
        registeredSpacecraft.add(ship);
        return ship;
    }

    /** Associates a positive state-local player identity with one registered craft; neither player IDs nor controlled craft may conflict. */
    public Player addPlayer(long id, SpaceShip ship) {
        if (id <= 0) throw new IllegalArgumentException("Player identity must be positive");
        Objects.requireNonNull(ship, "ship");
        for (Player existing : players) {
            if (existing.id() == id) {
                if (existing.spacecraft() == ship) return existing;
                throw new IllegalArgumentException("Player identity is already assigned");
            }
            if (existing.spacecraft() == ship) throw new IllegalArgumentException("Spacecraft already has a controlling player");
        }
        registerSpacecraft(ship);
        Player player = new Player(id, ship);
        registeredPlayers.add(player);
        return player;
    }

    public Player getPlayer(long id) {
        for (Player player : players) if (player.id() == id) return player;
        throw new IllegalArgumentException("Player does not belong to this state: " + id);
    }

    /** Convenience selection for the existing one-local-player client, not a simulation-wide primary-player rule. */
    public Player getFirstPlayer() {
        if (registeredPlayers.size() == 0) throw new IllegalStateException("State has no player for this client to control");
        return registeredPlayers.get(0);
    }

    public double getSimulationSeconds() { return simulationSeconds; }
    public SimulationEnvironment getEnvironment() { return environment; }

    // Only simulation completion advances the clock; restoring time belongs to construction.
    void completePhysicsStep(double simulationSeconds) { this.simulationSeconds = simulationSeconds; }

    /** Authoritative identity/spacecraft association; presentation snapshot IDs are separate session-local observations. */
    public record Player(long id, SpaceShip spacecraft) { }
}
