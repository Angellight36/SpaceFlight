package com.angellight.spacegame.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

import com.angellight.spacegame.GameInitializer;
import com.angellight.spacegame.GameSimulation;
import com.angellight.spacegame.GameState;
import com.angellight.spacegame.ID;
import com.angellight.spacegame.construction.Connection;
import com.angellight.spacegame.construction.ForceComponent;
import com.angellight.spacegame.construction.PhysicalComponent;
import com.angellight.spacegame.geometry.Circle;
import com.angellight.spacegame.geometry.OrientedBox;
import com.angellight.spacegame.math.Angle2D;
import com.angellight.spacegame.math.Vec2;
import com.angellight.spacegame.physics.Constants;
import com.angellight.spacegame.physics.ReferenceFrameTransform;
import com.angellight.spacegame.world.CelestialBody;
import com.angellight.spacegame.world.SimulationEnvironment;

class StageFourPhysicsTest {
    private static final double JOLT_GEOMETRY_TOLERANCE_METERS = 5e-6;
    private static final double JOLT_LONG_FLIGHT_TOLERANCE_METERS = 5e-3;

    @Test
    void forceUsesLocalPointAndDirectionAndSupportsSignedThrottle() {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        ForceComponent force = state.construction.createForceComponent(state.universe.getID(), new Circle(1), 2, new Vec2(1, 0), 3, new Vec2(2, 0), new Vec2(0, 4), 10);
        force.setOrientation(new Angle2D(Math.PI / 2));
        force.setThrottle(-0.5);
        force.generateForce();
        assertEquals(5, force.getAccumulatedForce().x, 1e-12);
        assertEquals(0, force.getAccumulatedForce().y, 1e-12);
        assertEquals(-5, force.getAccumulatedTorque(), 1e-12);
        assertThrows(IllegalArgumentException.class, new Executable() {
            @Override public void execute() { force.setThrottle(Double.NaN); }
        });
        assertThrows(IllegalArgumentException.class, new Executable() {
            @Override public void execute() { force.setDirection(new Vec2(0, 0)); }
        });
    }

    @Test
    void starterOrbitAndConnectionsRemainCompatibleDuringThrust() {
        GameState state = GameInitializer.createWorld(SimulationEnvironment.SINGLE_PLANET);
        ControlAssignment ids = StarterSpawner.spawn(state);
        var beam = (com.angellight.spacegame.physics.PhysicalBody) state.construction.getComponent(new ID(ids.structure()));
        ForceComponent left = (ForceComponent) state.construction.getComponent(new ID(ids.left()));
        ForceComponent right = (ForceComponent) state.construction.getComponent(new ID(ids.right()));
        CelestialBody planet = state.universe.bodies.iterator().next();
        Vec2 position = ReferenceFrameTransform.capture(beam, state.identities).origin();
        Vec2 center = planet.getUniverseCenterOfMassPosition();
        Vec2 velocity = ReferenceFrameTransform.capture(beam, state.identities).velocity();
        Vec2 carrier = planet.getUniverseCenterOfMassVelocity();
        double dx = position.x - center.x;
        double dy = position.y - center.y;
        double radius = Math.hypot(dx, dy);
        assertEquals(1.5 * planet.getRadius(), radius, 1e-6);
        assertEquals(Math.sqrt(Constants.GravitationalConstant * planet.getMass() / radius), Math.hypot(velocity.x - carrier.x, velocity.y - carrier.y), 1e-8);
        assertEquals(0, dx * (velocity.x - carrier.x) + dy * (velocity.y - carrier.y), 1e-3);
        checkConnections(state);
        left.setThrottle(1);
        right.setThrottle(1);
        try (GameSimulation simulation = new GameSimulation(state)) {
            simulation.advance(0.2, 48);
            assertTrue(simulation.getPhysicsSpace().maximumNativeConstraintError() < JOLT_GEOMETRY_TOLERANCE_METERS,
                    "Native constraint error was " + simulation.getPhysicsSpace().maximumNativeConstraintError() + " m");
            assertTrue(ReferenceFrameTransform.capture(beam, state.identities).velocity().y > velocity.y + 1);
            assertEquals(0, ReferenceFrameTransform.capture(beam, state.identities).angularVelocity(), 1e-6);
            checkConnections(state);
            left.setThrottle(0);
            simulation.advance(0.2, 48);
            assertTrue(Math.abs(beam.getAngularVelocity()) > 1e-3);
            assertTrue(simulation.getPhysicsSpace().maximumNativeConstraintError() < JOLT_GEOMETRY_TOLERANCE_METERS,
                    "Asymmetric native constraint error was " + simulation.getPhysicsSpace().maximumNativeConstraintError() + " m");
            checkConnections(state);
        }
    }

    @Test
    void multipleSolarSystemConstructionsRemainConnectedDuringFlight() {
        GameState state = GameInitializer.createWorld(SimulationEnvironment.SOLAR_SYSTEM);
        ControlAssignment first = StarterSpawner.spawn(state);
        ControlAssignment second = StarterSpawner.spawn(state);
        ((ForceComponent) state.construction.getComponent(new ID(first.right()))).setThrottle(1);
        ((ForceComponent) state.construction.getComponent(new ID(second.left()))).setThrottle(1);
        try (GameSimulation simulation = new GameSimulation(state)) {
            for (int tick = 0; tick < 2400; tick++) {
                try {
                    simulation.advance(1d / 240, 2);
                } catch (IllegalStateException failure) {
                    throw new IllegalStateException("Flight failed at tick " + tick, failure);
                }
            }
            assertEquals(8, state.construction.connectionCount());
            assertTrue(simulation.getPhysicsSpace().maximumConnectionError() < JOLT_LONG_FLIGHT_TOLERANCE_METERS,
                    "Long-flight connection error was " + simulation.getPhysicsSpace().maximumConnectionError() + " m");
            assertTrue(simulation.getPhysicsSpace().lastStepMaximumPenetration() < JOLT_LONG_FLIGHT_TOLERANCE_METERS,
                    "Long-flight penetration was " + simulation.getPhysicsSpace().lastStepMaximumPenetration() + " m");
            checkConnectionGaps(state, JOLT_LONG_FLIGHT_TOLERANCE_METERS);
        }
    }

    @Test
    void touchingStarterSurfacesRemainStableDuringThrustAndRotation() {
        GameState state = GameInitializer.createWorld(SimulationEnvironment.SOLAR_SYSTEM);
        ControlAssignment ids = StarterSpawner.spawn(state);
        PhysicalComponent beam = (PhysicalComponent) state.construction.getComponent(new ID(ids.structure()));
        ForceComponent left = (ForceComponent) state.construction.getComponent(new ID(ids.left()));
        ForceComponent right = (ForceComponent) state.construction.getComponent(new ID(ids.right()));
        assertEquals(0, surfaceGap(state, beam, left), 0);
        assertEquals(0, surfaceGap(state, beam, right), 0);

        try (GameSimulation simulation = new GameSimulation(state)) {
            left.setThrottle(1);
            right.setThrottle(1);
            checkTouchingFlight(state, simulation, beam, left, right);
            left.setThrottle(0);
            checkTouchingFlight(state, simulation, beam, left, right);
            assertTrue(Math.abs(ReferenceFrameTransform.capture(beam, state.identities).angularVelocity()) > 1e-3);
        }
    }

    @Test
    void connectedStarterComponentsStillDetectPenetration() {
        GameState state = GameInitializer.createWorld(SimulationEnvironment.SINGLE_PLANET);
        ControlAssignment ids = StarterSpawner.spawn(state);
        PhysicalComponent beam = (PhysicalComponent) state.construction.getComponent(new ID(ids.structure()));
        ForceComponent thruster = (ForceComponent) state.construction.getComponent(new ID(ids.left()));
        thruster.addPosition(new Vec2(0, 0.05));
        assertEquals(-0.05, surfaceGap(state, beam, thruster), 1e-12);
        try (GameSimulation simulation = new GameSimulation(state)) {
            simulation.advance(1d / 240, 1);
            assertTrue(simulation.getPhysicsSpace().lastStepContactCount() > 0, "Jolt should report connected-body contact");
            assertTrue(simulation.getPhysicsSpace().lastStepMaximumPenetration() > 0, "Jolt should report positive contact penetration");
        }
    }

    private static void checkTouchingFlight(GameState state, GameSimulation simulation, PhysicalComponent beam, ForceComponent left, ForceComponent right) {
        for (int tick = 0; tick < 240; tick++) {
            simulation.advance(1d / 240, 10);
            assertEquals(0, surfaceGap(state, beam, left), JOLT_GEOMETRY_TOLERANCE_METERS);
            assertEquals(0, surfaceGap(state, beam, right), JOLT_GEOMETRY_TOLERANCE_METERS);
            checkConnectionGaps(state);
        }
    }

    private static double surfaceGap(GameState state, PhysicalComponent beam, ForceComponent thruster) {
        var transform = ReferenceFrameTransform.resolveSpatial(thruster, beam, state.identities);
        double top = Double.NEGATIVE_INFINITY;
        for (var vertex : ((OrientedBox) thruster.getGeometry()).vertices()) {
            Vec2 point = new Vec2(0, 0);
            transform.transformPosition(new Vec2(vertex.x(), vertex.y()), point);
            top = Math.max(top, point.y);
        }
        return -((OrientedBox) beam.getGeometry()).halfHeight() - top;
    }

    private static void checkConnections(GameState state) {
        assertEquals(4, state.construction.connectionCount());
        checkConnectionGaps(state);
    }

    private static void checkConnectionGaps(GameState state) {
        checkConnectionGaps(state, JOLT_GEOMETRY_TOLERANCE_METERS);
    }

    private static void checkConnectionGaps(GameState state, double tolerance) {
        for (Connection connection : state.construction.getConnections()) {
            var first = state.construction.getComponent(connection.getFirstComponentID());
            var second = state.construction.getComponent(connection.getSecondComponentID());
            Vec2 point = ReferenceFrameTransform.transformPosition(second, first, connection.getSecondAttachmentPoint(), state.identities);
            Vec2 expected = connection.getFirstAttachmentPoint();
            double gap = Math.hypot(point.x - expected.x, point.y - expected.y);
            assertTrue(gap < tolerance, "Point connection gap was " + gap + " m");
        }
    }
}
