package com.angellight.spacegame;

import java.util.Objects;
import java.util.random.RandomGenerator;

import com.angellight.spacegame.physics.PhysicsRegistry;
import com.angellight.spacegame.world.SimulationEnvironment;
import com.angellight.spacegame.world.Universe;
import com.angellight.spacegame.world.UniverseGenerator;

/** Creates the celestial contents of a new simulation. */
public final class GameInitializer {
    private GameInitializer() { }

    /** Creates a new world for the selected environment. */
    public static GameState create(SimulationEnvironment environment) {
        return createWorld(environment);
    }

    /** Creates a new world with a caller-supplied random source. */
    public static GameState create(SimulationEnvironment environment, RandomGenerator random) {
        Objects.requireNonNull(random, "random");
        return createWorld(environment);
    }

    /** Creates a world using the supplied identity allocator and physical registry. */
    public static GameState create(IDGenerator identification, PhysicsRegistry physics, SimulationEnvironment environment) {
        return populateWorld(new GameState(identification, new Universe(identification), physics, environment, 0));
    }

    /** Creates a new celestial world without a controlled entity. */
    public static GameState createWorld(SimulationEnvironment environment) {
        return populateWorld(new GameState(environment));
    }

    private static GameState populateWorld(GameState state) {
        UniverseGenerator.generate(state.identification, state.universe, state.physics, state.getEnvironment());
        return state;
    }
}
