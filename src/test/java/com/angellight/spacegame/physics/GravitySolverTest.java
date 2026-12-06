package com.angellight.spacegame.physics;

import com.angellight.spacegame.GameStateProvider;
import com.angellight.spacegame.ui.UIRegistry;
import com.angellight.spacegame.IDGenerator;

import com.angellight.spacegame.world.SimulationEnvironment;

import com.angellight.spacegame.GameInitializer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;

import org.junit.jupiter.api.Test;

import com.angellight.engine.input.KeyboardState;
import com.angellight.engine.input.MouseInput;
import com.angellight.spacegame.GameLoop;
import com.angellight.spacegame.math.Vec2;
import com.angellight.spacegame.math.VectorMath;
import com.angellight.spacegame.render.RenderableRegistry;
import com.angellight.spacegame.ship.SpaceShip;
import com.angellight.spacegame.ship.SpaceShipControls;
import com.angellight.spacegame.ship.SpaceShipIntent;
import com.angellight.spacegame.ship.SpaceShipView;
import com.angellight.spacegame.world.BodyFactory;
import com.angellight.spacegame.world.CelestialBody;
import com.angellight.spacegame.world.StarSystem;
import com.angellight.spacegame.world.Universe;

/** Protects shared registry gravity, live membership, and force preparation before integration. */
class GravitySolverTest {
    private static final IDGenerator TEST_IDS = new IDGenerator();

    @Test
    void shipsAndCelestialBodiesReceiveEachPairOnceAlongsidePreparedThrust() {
        PhysicsRegistry physics = new PhysicsRegistry(TEST_IDS);
        RenderableRegistry visuals = new RenderableRegistry();
        Universe universe = new Universe(TEST_IDS);
        StarSystem system = new StarSystem(physics.getIdentification(), physics, visuals);
        universe.starSystems.add(system);
        CelestialBody star = BodyFactory.forSystem(system.getIdentification(), system).star().mass(12).spawn();
        CelestialBody planet = BodyFactory.forSystem(system.getIdentification(), system).planet().mass(3).position(4, 0).spawn();
        SpaceShip ship = new SpaceShip(physics.getIdentification(), physics, visuals).spawn();
        ship.physicalBody.setPosition(0, 3);

        universe.updateForces();
        ship.updateForces(new SpaceShipIntent(0.4, 0));
        new GravitySolver(physics).updateForces();

        double g = Constants.GravitationalConstant;
        assertVector(star.physicalBody.getAccumulatedForce(), 2.25 * g, 4d / 3 * g, 1e-22);
        assertVector(planet.physicalBody.getAccumulatedForce(), -2.346 * g, 0.072 * g, 1e-22);
        assertVector(ship.physicalBody.getAccumulatedForce(), 2 + 0.096 * g, -(4d / 3 + 0.072) * g, 1e-15);
        Vec2 combinedForce = VectorMath.sum(star.physicalBody.getAccumulatedForce(), planet.physicalBody.getAccumulatedForce(), ship.physicalBody.getAccumulatedForce());
        assertVector(combinedForce, 2, 0, 1e-15);
        assertVector(ship.physicalBody.getPosition(), 0, 3, 1e-22);
        assertVector(ship.physicalBody.getVelocity(), 0, 0, 1e-22);
    }

    @Test
    void currentRegistryMembershipControlsGravityAcrossSystemsAndForBarePhysicalBodies() {
        PhysicsRegistry physics = new PhysicsRegistry(TEST_IDS);
        GravitySolver gravity = new GravitySolver(physics);
        gravity.updateForces();
        RenderableRegistry visuals = new RenderableRegistry();
        StarSystem firstSystem = new StarSystem(physics.getIdentification(), physics, visuals);
        StarSystem secondSystem = new StarSystem(physics.getIdentification(), physics, visuals);
        PhysicalBody first = BodyFactory.forSystem(firstSystem.getIdentification(), firstSystem).planet().mass(2).spawn().physicalBody;
        PhysicalBody second = BodyFactory.forSystem(secondSystem.getIdentification(), secondSystem).planet().mass(5).position(3, 4).spawn().physicalBody;
        gravity.updateForces();
        double g = Constants.GravitationalConstant;
        assertVector(first.getAccumulatedForce(), 0.24 * g, 0.32 * g, 1e-22);
        assertVector(second.getAccumulatedForce(), -0.24 * g, -0.32 * g, 1e-22);

        first.clearForces();
        second.clearForces();
        physics.bodies.remove(second);
        gravity.updateForces();
        assertVector(first.getAccumulatedForce(), 0, 0, 1e-22);
        PhysicalBody replacement = new PhysicalBody(TEST_IDS, 5);
        replacement.setPosition(3, 4);
        physics.bodies.add(replacement);
        gravity.updateForces();
        assertVector(first.getAccumulatedForce(), 0.24 * g, 0.32 * g, 1e-22);
        assertVector(replacement.getAccumulatedForce(), -0.24 * g, -0.32 * g, 1e-22);
        assertVector(second.getAccumulatedForce(), 0, 0, 1e-22);
    }

    @Test
    void coincidentBodiesKeepTheirOtherForcesWithoutSingularGravity() {
        PhysicsRegistry physics = new PhysicsRegistry(TEST_IDS);
        PhysicalBody first = new PhysicalBody(TEST_IDS, 2);
        PhysicalBody second = new PhysicalBody(TEST_IDS, 5);
        first.setPosition(3, 4);
        second.setPosition(3, 4);
        first.addForce(2, 3);
        second.addForce(4, 5);
        physics.bodies.add(first);
        physics.bodies.add(second);
        new GravitySolver(physics).updateForces();
        assertVector(first.getAccumulatedForce(), 2, 3, 1e-22);
        assertVector(second.getAccumulatedForce(), 4, 5, 1e-22);
    }

    @Test
    void gameLoopAppliesGravityThroughoutItsSubstepsWithoutPlayerThrust() {
        ObservingControls controls = new ObservingControls();
        GameLoop loop = new GameLoop(new GameStateProvider(com.angellight.spacegame.TestWorlds.create(SimulationEnvironment.SOLAR_SYSTEM)), 1, new RenderableRegistry(), new UIRegistry(), controls, GameLoop.PHYSICS_SUBSTEPS);
        double secondsPerStep = 0.1;
        loop.step(secondsPerStep, new KeyboardState(), new MouseInput(false, 0, 0, Set.of()));
        double displacement = controls.ship.getPositionView().x - controls.positionAtSample.x;
        double acceleration = ((SpaceShip) controls.ship).physicalBody.getAcceleration().x;
        assertTrue(acceleration < 0, "The unpowered ship must receive gravitational acceleration");
        // Acceleration changes negligibly here; summing N semi-implicit steps gives (N + 1) / (2N).
        double displacementCoefficient = (GameLoop.PHYSICS_SUBSTEPS + 1d) / (2d * GameLoop.PHYSICS_SUBSTEPS);
        assertEquals(controls.velocityAtSample.x * secondsPerStep + acceleration * secondsPerStep * secondsPerStep * displacementCoefficient, displacement, 1e-6);
        assertEquals(1, controls.samples);
    }

    private static void assertVector(Vec2 actual, double x, double y, double tolerance) {
        assertEquals(x, actual.x, tolerance);
        assertEquals(y, actual.y, tolerance);
    }

    private static final class ObservingControls implements SpaceShipControls {
        private SpaceShipView ship;
        private Vec2 positionAtSample;
        private Vec2 velocityAtSample;
        private int samples;

        @Override
        public SpaceShipIntent collectIntent(KeyboardState keyboard, SpaceShipView currentShip) {
            // Isolate gravitational acceleration from the new surface contact constraint.
            ((SpaceShip) currentShip).physicalBody.setCollider(null);
            ((SpaceShip) currentShip).physicalBody.setReferenceFrame(com.angellight.spacegame.physics.ReferenceFrame.universe());
            ship = currentShip;
            positionAtSample = currentShip.getPositionView();
            velocityAtSample = ((SpaceShip) currentShip).physicalBody.getVelocity();
            samples++;
            return SpaceShipIntent.NONE;
        }
    }
}
