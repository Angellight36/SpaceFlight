package com.angellight.spacegame.physics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

import com.angellight.spacegame.GameInitializer;
import com.angellight.spacegame.GameSimulation;
import com.angellight.spacegame.GameState;
import com.angellight.spacegame.geometry.Circle;
import com.angellight.spacegame.world.SimulationEnvironment;

class CollisionFailureTransactionTest {
    @Test
    void materialFailureCallbacksFromAnAbortedIntervalDoNotMutateTheCommittedState() {
        GameState state = GameInitializer.create(SimulationEnvironment.EMPTY_SPACE);
        GameSimulation simulation = new GameSimulation(state);
        GameState.Player player = state.getFirstPlayer();
        PhysicalBody ship = player.spacecraft().physicalBody;
        CollisionMaterial breakable = new CollisionMaterial(10_000, 50, 0.01, true, 0.2);
        ship.getCollider().setMaterial(breakable);

        PhysicalBody overlap = new PhysicalBody(state.identification, 10);
        overlap.setCollider(new Collider(new Circle(0.5)));
        overlap.setPosition(0.9, 0);
        state.physics.bodies.add(overlap);

        PhysicalBody incoming = new PhysicalBody(state.identification, 1);
        incoming.setCollider(new Collider(new Circle(0.5)));
        PhysicalBody target = new PhysicalBody(state.identification, 1);
        target.setCollider(new Collider(new Circle(0.5)));
        CollisionMaterial numericallyUnrepresentable = new CollisionMaterial(Double.MAX_VALUE, Double.MAX_VALUE, 0.1, false, 0);
        incoming.getCollider().setMaterial(numericallyUnrepresentable);
        target.getCollider().setMaterial(numericallyUnrepresentable);
        incoming.setPosition(10, 0);
        incoming.setVelocity(100, 0);
        target.setPosition(11.1, 0);
        state.physics.bodies.add(incoming);
        state.physics.bodies.add(target);

        assertThrows(CollisionResolutionException.class, new Advance(simulation));

        assertFalse(player.spacecraft().isWreck());
        assertFalse(ship.getCollider().isFailed());
        assertEquals(breakable, ship.getCollider().getMaterial());
        assertEquals(0, state.getSimulationSeconds());
        assertEquals(0, ship.getPosition().x);
        assertEquals(0, ship.getPosition().y);
        assertEquals(0, simulation.drainMaterialFailures().size());
    }

    private record Advance(GameSimulation simulation) implements Executable {
        @Override
        public void execute() {
            simulation.advance(0.01, 1, java.util.Map.of());
        }
    }
}
