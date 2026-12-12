package com.angellight.spacegame;

import com.angellight.spacegame.world.SimulationEnvironment;
import com.angellight.spacegame.world.Universe;
import com.angellight.spacegame.world.UniverseGenerator;

/** Creates the celestial contents of a new simulation. */
public final class GameInitializer {
    private GameInitializer() { }

    /** Creates a new celestial world without a controlled entity. */
    public static GameState createWorld(SimulationEnvironment environment) {
        return populateWorld(new GameState(environment));
    }

    private static GameState populateWorld(GameState state) {
        UniverseGenerator.generate(state.identification, state.universe, state.getEnvironment());
        return state;
    }
}
