package com.angellight.spacegame.physics;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import com.angellight.spacegame.GameInitializer;
import com.angellight.spacegame.GameSimulation;
import com.angellight.spacegame.GameState;
import com.angellight.spacegame.construction.ComponentPreset;
import com.angellight.spacegame.construction.ForceComponent;
import com.angellight.spacegame.geometry.Box;
import com.angellight.spacegame.math.Vec3;
import com.angellight.spacegame.math.VectorMath;
import com.angellight.spacegame.world.BodyFactory;
import com.angellight.spacegame.world.SimulationEnvironment;

class SprintOrbitalConstructionTest {
    @Test
    void constructionStaysConnectedThroughThrustReversalsAndTenTimesTimeAcceleration() {
        GameState state = GameInitializer.createWorld(SimulationEnvironment.SINGLE_PLANET);
        var planet = state.universe.bodies.iterator().next();
        var beam = ComponentPreset.BEAM.create(state.construction, planet.getID());
        double radius = 1.5 * planet.getRadius();
        beam.setPosition(new Vec3(radius, 0, 0));
        beam.setVelocity(new Vec3(0, Math.sqrt(Constants.GravitationalConstant * planet.getMass() / radius) - planet.getAngularVelocity().z * radius, 0));
        ForceComponent thruster = (ForceComponent) ComponentPreset.THRUSTER.create(state.construction, beam.getID());
        thruster.setPosition(new Vec3(0.6, -0.5, 0));
        state.construction.registerForPhysics(beam);
        state.construction.registerForPhysics(thruster);
        state.construction.registerForCollision(beam);
        state.construction.registerForCollision(thruster);
        state.construction.createConnection(beam.getID(), thruster.getID(), new Vec3(0.6, -0.2, 0), new Vec3(0, 0.3, 0), 1000);
        state.construction.createConnection(beam.getID(), thruster.getID(), new Vec3(0.7, -0.2, 0), new Vec3(0.1, 0.3, 0), 1000);
        state.construction.createConnection(beam.getID(), thruster.getID(), new Vec3(0.6, -0.2, 0.1), new Vec3(0, 0.3, 0.1), 1000);
        try (GameSimulation simulation = new GameSimulation(state, 1)) {
            double max = 0;
            double maxSpin = 0;
            for (int tick = 0; tick < 7320; tick++) {
                double phase = state.getSimulationSeconds();
                thruster.setThrottle(((int) phase & 1) == 0 ? 0.04 : -0.04);
                simulation.step(tick < 7200 ? 1d / 240 : 10d / 240);
                if (tick % 30 == 0) {
                    max = Math.max(max, simulation.getPhysicsSpace().maximumConnectionError());
                    maxSpin = Math.max(maxSpin, beam.getAngularVelocity().length());
                }
            }
            assertEquals(35, state.getSimulationSeconds(), 1e-9);
            assertTrue(max < 0.005, "Maximum attachment error " + max);
            assertTrue(beam.getPosition().length() > planet.getRadius());
            assertTrue(maxSpin > 1e-3);
        }
    }

    @Test
    void creatingNativeBodyUnderRotatingParentPreservesOffsetCenterVelocity() {
        var state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        var planet = BodyFactory.planet(state.identification).spawn(state.universe);
        planet.setAngularVelocity(new Vec3(0.1, 0.04, 0.25));
        var part = state.construction.createPhysicalComponent(planet.getID(), new Box(1, 1, 1), 2, new Vec3(0.6, 0.1, 0.2), com.angellight.spacegame.math.InertiaTensor.diagonal(1, 2, 3));
        part.setPosition(new Vec3(100, 30, 10));
        state.construction.registerForPhysics(part);
        Vec3 expected = part.getUniverseCenterOfMassVelocity();
        try (GameSimulation simulation = new GameSimulation(state, 1)) {
            simulation.step(1d / 240);
            assertTrue(VectorMath.distance(expected, part.getUniverseCenterOfMassVelocity()) < 1e-4, "Center velocity changed during native binding");
        }
    }
}
