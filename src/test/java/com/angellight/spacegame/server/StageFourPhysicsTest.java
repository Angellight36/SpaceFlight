package com.angellight.spacegame.server;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

import com.angellight.spacegame.GameInitializer;
import com.angellight.spacegame.GameSimulation;
import com.angellight.spacegame.GameState;
import com.angellight.spacegame.ID;
import com.angellight.spacegame.construction.ForceComponent;
import com.angellight.spacegame.math.Vec3;
import com.angellight.spacegame.world.SimulationEnvironment;

class StageFourPhysicsTest {
    @Test
    void starterRemainsConnectedUnderTranslationAndRotation() {
        GameState state = GameInitializer.createWorld(SimulationEnvironment.SINGLE_PLANET);
        ControlAssignment assignment = StarterSpawner.spawn(state);
        assertNotNull(assignment);
        assertEquals(9, assignment.components().size());
        assertEquals(27, state.construction.connectionCount());
        ForceComponent forward = (ForceComponent) state.construction.getComponent(new ID(assignment.components().get(1)));
        ForceComponent rotationA = (ForceComponent) state.construction.getComponent(new ID(assignment.components().get(3)));
        ForceComponent rotationB = (ForceComponent) state.construction.getComponent(new ID(assignment.components().get(4)));
        forward.setThrottle(1);
        rotationA.setThrottle(1);
        rotationB.setThrottle(-1);
        try (GameSimulation simulation = new GameSimulation(state, 1)) {
            simulation.advance(0.1, 24);
            assertTrue(simulation.getPhysicsSpace().maximumConnectionError() < 0.01);
            var beam = (com.angellight.spacegame.physics.PhysicalBody) state.construction.getComponent(new ID(assignment.structure()));
            assertTrue(beam.getAngularVelocity().length() > 1e-4);
        }
    }

    @Test
    void signedThrottleRejectsNonfiniteValues() {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        var shape = new com.angellight.spacegame.geometry.Sphere(1);
        ForceComponent force = state.construction.createForceComponent(state.universe.getID(), shape, 2, new Vec3(0,0,0),
                shape.massProperties(2).inertia(), new Vec3(0,1,0), new Vec3(0,0,1), 10);
        force.setThrottle(-0.5);
        force.generateForce();
        assertEquals(-5, force.getAccumulatedForce().z, 1e-12);
        assertEquals(-5, force.getAccumulatedTorque().x, 1e-12);
        assertThrows(IllegalArgumentException.class, new Executable() {
            @Override public void execute() { force.setThrottle(Double.NaN); }
        });
    }
}
