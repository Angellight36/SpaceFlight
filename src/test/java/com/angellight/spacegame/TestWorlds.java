package com.angellight.spacegame;

import com.angellight.spacegame.physics.PhysicsRegistry;
import com.angellight.spacegame.world.SimulationEnvironment;

/** Creates independent environment fixtures without introducing test-only spacecraft or placement rules. */
public final class TestWorlds {
    private TestWorlds() { }

    public static GameState create(SimulationEnvironment environment) {
        return GameInitializer.createWorld(environment);
    }

    public static GameState create(IDGenerator ids, PhysicsRegistry physics, SimulationEnvironment environment) {
        return GameInitializer.createWorld(ids, physics, environment);
    }
}
