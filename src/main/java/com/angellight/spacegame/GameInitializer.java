package com.angellight.spacegame;

import com.angellight.spacegame.math.Vec2;
import com.angellight.spacegame.physics.PhysicsRegistry;
import com.angellight.spacegame.ship.SpaceShip;
import com.angellight.spacegame.world.CelestialBody;
import com.angellight.spacegame.world.SimulationEnvironment;
import com.angellight.spacegame.world.StarSystem;
import com.angellight.spacegame.world.Universe;
import com.angellight.spacegame.world.UniverseGenerator;

/** Creates new-game contents and surface spawn once; simulation/resume never invokes this generator. */
public final class GameInitializer {
    private GameInitializer() { }

    public static GameState create(SimulationEnvironment environment) {
        GameState state = new GameState(environment);
        return populate(state);
    }

    /** Compatibility entry for callers supplying the shared physical registry; no render registry or desktop input is required. */
    public static GameState create(IDGenerator identification, PhysicsRegistry physics, SimulationEnvironment environment) {
        GameState state = new GameState(identification, new Universe(identification), physics, environment, 0);
        return populate(state);
    }

    private static GameState populate(GameState state) {
        UniverseGenerator.generate(state.identification, state.universe, state.physics, state.getEnvironment());
        SpaceShip ship = new SpaceShip(state.identification, state.physics);
        state.addPlayer(1, ship);
        placePlayerOnSurface(state, ship);
        return state;
    }

    private static void placePlayerOnSurface(GameState state, SpaceShip ship) {
        for (StarSystem system : state.universe.starSystems) {
            for (CelestialBody body : system.bodies) {
                if (body.getKind() == CelestialBody.Kind.PLANET) {
                    Vec2 position = body.physicalBody.getPosition();
                    double separation = body.physicalBody.getCollider().getRadius() + ship.physicalBody.getCollider().getRadius();
                    ship.physicalBody.setPosition(position.x + separation, position.y);
                    ship.physicalBody.setVelocity(body.physicalBody.getVelocity());
                    return;
                }
            }
        }
    }
}
