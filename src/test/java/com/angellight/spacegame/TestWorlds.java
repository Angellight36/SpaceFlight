package com.angellight.spacegame;

import com.angellight.spacegame.physics.PhysicsRegistry;
import com.angellight.spacegame.math.Angle2D;
import com.angellight.spacegame.math.Vec2;
import com.angellight.spacegame.world.CelestialBody;
import com.angellight.spacegame.world.SimulationEnvironment;

/** Reproducible initial conditions for tests comparing independently created worlds. */
public final class TestWorlds {
    private TestWorlds() { }

    public static GameState create(SimulationEnvironment environment) {
        return fixed(GameInitializer.create(environment));
    }

    public static GameState create(IDGenerator ids, PhysicsRegistry physics, SimulationEnvironment environment) {
        return fixed(GameInitializer.create(ids, physics, environment));
    }

    private static GameState fixed(GameState state) {
        if (state.getEnvironment() == SimulationEnvironment.COMBAT_TEST) {
            var ship = state.getFirstPlayer().spacecraft().physicalBody;
            ship.setPosition(0, 0);
            ship.setVelocity(0, 0);
            ship.setHeading(new Angle2D(0));
            ship.setAngularVelocity(0);
            return state;
        }
        for (var system : state.universe.starSystems) for (CelestialBody body : system.bodies) {
            if (body.getKind() != CelestialBody.Kind.PLANET) {
                continue;
            }
            var ship = state.getFirstPlayer().spacecraft().physicalBody;
            double separation = body.physicalBody.getCollider().getRadius() + ship.getCollider().getGeometry().support(-1, 0);
            ship.setPosition(body.physicalBody.getPosition().x + separation, body.physicalBody.getPosition().y);
            ship.setHeading(new Angle2D(0));
            ship.setAngularVelocity(body.physicalBody.getAngularVelocity());
            Vec2 velocity = body.physicalBody.getVelocity();
            velocity.y += body.physicalBody.getAngularVelocity() * separation;
            ship.setVelocity(velocity);
            return state;
        }
        return state;
    }
}
