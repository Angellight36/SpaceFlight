package com.angellight.spacegame.physics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.angellight.spacegame.GameSimulation;
import com.angellight.spacegame.GameState;
import com.angellight.spacegame.construction.PhysicalComponent;
import com.angellight.spacegame.geometry.Circle;
import com.angellight.spacegame.geometry.CompoundGeometry;
import com.angellight.spacegame.geometry.ConvexPolygon;
import com.angellight.spacegame.geometry.Geometry;
import com.angellight.spacegame.geometry.OrientedBox;
import com.angellight.spacegame.geometry.Point;
import com.angellight.spacegame.math.Vec2;
import com.angellight.spacegame.world.SimulationEnvironment;

class JoltPhysicsSpaceTest {
    private static final double CONNECTION_TOLERANCE_METERS = 2e-4;

    @Test
    void nativeWorldAdvancesAPlanarPhysicalComponentAndPreservesMassProperties() {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        PhysicalComponent body = body(state, new Circle(1), 2, new Vec2(0.25, -0.5), 3, new Vec2(0, 0));
        body.applyForce(new Vec2(4, 0));

        try (JoltPhysicsSpace physics = new JoltPhysicsSpace(state, 1)) {
            physics.step(0.5);

            assertEquals(1, body.getVelocity().x, 1e-5);
            assertEquals(0, body.getVelocity().y, 1e-7);
            assertEquals(0, body.getPosition().y, 1e-7);
            assertEquals(0, body.getAngularVelocity(), 1e-7);
            assertEquals(2, body.getMass(), 0);
            assertEquals(3, body.getMomentOfInertia(), 0);
            assertTrue(body.getPosition().x > 0);
        }
    }

    @Test
    void convertsExistingCircleBoxPolygonAndCompoundGeometry() {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        Geometry[] geometries = {
                new Circle(0.5),
                new OrientedBox(0.5, 0.25),
                new ConvexPolygon(List.of(new Point(-0.5, -0.5), new Point(0.5, -0.5), new Point(0, 0.5))),
                new CompoundGeometry(List.of(new CompoundGeometry.Part(new Circle(0.25), -0.3, 0, 0), new CompoundGeometry.Part(new Circle(0.25), 0.3, 0, 0)))
        };
        for (int index = 0; index < geometries.length; index++) {
            body(state, geometries[index], 1 + index, new Vec2(0, 0), 1 + index, new Vec2(index * 4, 0));
        }

        try (JoltPhysicsSpace physics = new JoltPhysicsSpace(state, 1)) {
            physics.step(1d / 240);
            assertEquals(geometries.length, physics.nativeBodyCount());
        }
    }

    @Test
    void offCenterForceChangesTranslationAndPlanarAngularVelocity() {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        PhysicalComponent body = body(state, new Circle(1), 2, new Vec2(0, 0), 3, new Vec2(0, 0));
        body.applyForce(new Vec2(0, 10), new Vec2(1, 0));

        try (JoltPhysicsSpace physics = new JoltPhysicsSpace(state, 1)) {
            physics.step(0.1);
            assertEquals(0.5, body.getCenterOfMassVelocity().y, 1e-5);
            assertTrue(Math.abs(body.getAngularVelocity()) > 0.01);
        }
    }

    @Test
    void onePointConnectionAllowsRotationAndTwoPointsFixRelativeRotation() {
        GameState revoluteState = new GameState(SimulationEnvironment.EMPTY_SPACE);
        PhysicalComponent revoluteFirst = body(revoluteState, new Circle(0.25), 2, new Vec2(0, 0), 1, new Vec2(0, 0));
        PhysicalComponent revoluteSecond = body(revoluteState, new Circle(0.25), 2, new Vec2(0, 0), 1, new Vec2(2, 0));
        revoluteState.construction.createConnection(revoluteFirst.getID(), revoluteSecond.getID(), new Vec2(1, 0), new Vec2(-1, 0), 100);
        revoluteSecond.applyAngularImpulse(0.2);
        try (GameSimulation simulation = new GameSimulation(revoluteState)) {
            simulation.advance(0.1, 24);
            assertTrue(Math.abs(revoluteSecond.getAngularVelocity() - revoluteFirst.getAngularVelocity()) > 1e-3);
            assertConnectionGap(revoluteState, revoluteFirst, new Vec2(1, 0), revoluteSecond, new Vec2(-1, 0), CONNECTION_TOLERANCE_METERS);
        }

        GameState fixedState = new GameState(SimulationEnvironment.EMPTY_SPACE);
        PhysicalComponent fixedFirst = body(fixedState, new Circle(0.25), 2, new Vec2(0, 0), 1, new Vec2(0, 0));
        PhysicalComponent fixedSecond = body(fixedState, new Circle(0.25), 2, new Vec2(0, 0), 1, new Vec2(2, 0));
        fixedState.construction.createConnection(fixedFirst.getID(), fixedSecond.getID(), new Vec2(1, -0.5), new Vec2(-1, -0.5), 100);
        fixedState.construction.createConnection(fixedFirst.getID(), fixedSecond.getID(), new Vec2(1, 0.5), new Vec2(-1, 0.5), 100);
        fixedSecond.applyAngularImpulse(0.2);
        try (GameSimulation simulation = new GameSimulation(fixedState)) {
            simulation.advance(0.1, 24);
            assertEquals(fixedFirst.getAngularVelocity(), fixedSecond.getAngularVelocity(), 2e-4);
            assertConnectionGap(fixedState, fixedFirst, new Vec2(1, -0.5), fixedSecond, new Vec2(-1, -0.5), CONNECTION_TOLERANCE_METERS);
            assertConnectionGap(fixedState, fixedFirst, new Vec2(1, 0.5), fixedSecond, new Vec2(-1, 0.5), CONNECTION_TOLERANCE_METERS);
        }
    }

    @Test
    void chainsBranchesAndClosedLoopsKeepIndependentNativeConstraints() {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        PhysicalComponent[] bodies = {
                body(state, new Circle(0.25), 1, new Vec2(0, 0), 1, new Vec2(0, 0)),
                body(state, new Circle(0.25), 1, new Vec2(0, 0), 1, new Vec2(2, 0)),
                body(state, new Circle(0.25), 1, new Vec2(0, 0), 1, new Vec2(2, 2)),
                body(state, new Circle(0.25), 1, new Vec2(0, 0), 1, new Vec2(0, 2)),
                body(state, new Circle(0.25), 1, new Vec2(0, 0), 1, new Vec2(-2, 0))
        };
        connect(state, bodies[0], new Vec2(1, 0), bodies[1], new Vec2(-1, 0));
        connect(state, bodies[1], new Vec2(0, 1), bodies[2], new Vec2(0, -1));
        connect(state, bodies[2], new Vec2(-1, 0), bodies[3], new Vec2(1, 0));
        connect(state, bodies[3], new Vec2(0, -1), bodies[0], new Vec2(0, 1));
        connect(state, bodies[0], new Vec2(-1, 0), bodies[4], new Vec2(1, 0));
        bodies[4].applyForce(new Vec2(0, 10));

        try (GameSimulation simulation = new GameSimulation(state)) {
            simulation.advance(0.1, 24);
            assertEquals(5, simulation.getPhysicsSpace().nativeConstraintCount());
            for (com.angellight.spacegame.construction.Connection storedConnection : state.construction.getConnections()) {
                com.angellight.spacegame.construction.PointConnection connection = (com.angellight.spacegame.construction.PointConnection) storedConnection;
                PhysicalComponent first = (PhysicalComponent) state.construction.getComponent(connection.getFirstComponentID());
                PhysicalComponent second = (PhysicalComponent) state.construction.getComponent(connection.getSecondComponentID());
                assertConnectionGap(state, first, connection.getFirstAttachmentPoint(), second, connection.getSecondAttachmentPoint(), 2e-3);
            }
        }
    }

    @Test
    void removingAConnectionRemovesItsNativeConstraintWithoutChangingFreeMotion() {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        PhysicalComponent first = body(state, new Circle(0.25), 1, new Vec2(0, 0), 1, new Vec2(0, 0));
        PhysicalComponent second = body(state, new Circle(0.25), 1, new Vec2(0, 0), 1, new Vec2(1, 0));
        var connection = connect(state, first, new Vec2(0.5, 0), second, new Vec2(-0.5, 0));
        first.applyForce(new Vec2(0, 2));

        try (GameSimulation simulation = new GameSimulation(state)) {
            simulation.advance(0.05, 12);
            assertEquals(1, simulation.getPhysicsSpace().nativeConstraintCount());
            assertTrue(state.construction.removeConnection(connection.getID()));
            Vec2 firstVelocity = first.getVelocity();
            Vec2 secondVelocity = second.getVelocity();
            simulation.advance(0.01, 1);
            assertEquals(0, simulation.getPhysicsSpace().nativeConstraintCount());
            assertEquals(firstVelocity.x, first.getVelocity().x, 1e-5);
            assertEquals(firstVelocity.y, first.getVelocity().y, 1e-5);
            assertEquals(secondVelocity.x, second.getVelocity().x, 1e-5);
            assertEquals(secondVelocity.y, second.getVelocity().y, 1e-5);
        }
    }

    @Test
    void externalContactTransfersImpulseAcrossAConnectedConstruction() {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        PhysicalComponent beam = body(state, new Circle(0.5), 2, new Vec2(0, 0), 1, new Vec2(0, 0));
        PhysicalComponent thruster = body(state, new Circle(0.5), 1, new Vec2(0, 0), 1, new Vec2(1, 0));
        PhysicalComponent projectile = body(state, new Circle(0.5), 1, new Vec2(0, 0), 1, new Vec2(-1.4, 0));
        state.construction.registerForCollision(beam);
        state.construction.registerForCollision(thruster);
        state.construction.registerForCollision(projectile);
        connect(state, beam, new Vec2(0.5, 0), thruster, new Vec2(-0.5, 0));
        projectile.setVelocity(new Vec2(2, 0));

        try (GameSimulation simulation = new GameSimulation(state)) {
            simulation.advance(0.3, 30);
            assertTrue(simulation.getPhysicsSpace().lastStepContactCount() > 0);
            assertTrue(beam.getVelocity().x > 0.05, "Beam velocity was " + beam.getVelocity().x);
            assertTrue(thruster.getVelocity().x > 0.05, "Thruster velocity was " + thruster.getVelocity().x);
        }
    }

    @Test
    void collisionParticipationIsControlledByTheExistingRegistry() {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        PhysicalComponent first = body(state, new Circle(0.5), 1, new Vec2(0, 0), 1, new Vec2(0, 0));
        PhysicalComponent second = body(state, new Circle(0.5), 1, new Vec2(0, 0), 1, new Vec2(1.5, 0));
        state.construction.registerForCollision(first);
        second.setVelocity(new Vec2(-2, 0));

        try (GameSimulation simulation = new GameSimulation(state)) {
            simulation.advance(0.02, 2);
            assertEquals(0, simulation.getPhysicsSpace().lastStepContactCount());
            state.construction.registerForCollision(second);
            simulation.advance(0.3, 30);
            assertTrue(simulation.getPhysicsSpace().lastStepContactCount() > 0);
            assertTrue(first.getVelocity().x < -0.05);
            assertTrue(second.getVelocity().x > -1.95);
        }
    }

    @Test
    void materialRestitutionIsAppliedByTheNativeContactSolver() {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        PhysicalComponent first = body(state, new Circle(0.5), 1, new Vec2(0, 0), 1, new Vec2(-0.5, 0));
        PhysicalComponent second = body(state, new Circle(0.5), 1, new Vec2(0, 0), 1, new Vec2(0.5, 0));
        first.setRestitutionCoefficient(1);
        second.setRestitutionCoefficient(1);
        first.setFrictionCoefficient(0);
        second.setFrictionCoefficient(0);
        first.setVelocity(new Vec2(1, 0));
        second.setVelocity(new Vec2(-1, 0));
        state.construction.registerForCollision(first);
        state.construction.registerForCollision(second);

        try (GameSimulation simulation = new GameSimulation(state)) {
            simulation.advance(0.05, 10);
            assertTrue(first.getVelocity().x < -0.5);
            assertTrue(second.getVelocity().x > 0.5);
            first.setRestitutionCoefficient(0);
            second.setRestitutionCoefficient(0);
            first.setPosition(new Vec2(-0.5, 0));
            second.setPosition(new Vec2(0.5, 0));
            first.setVelocity(new Vec2(1, 0));
            second.setVelocity(new Vec2(-1, 0));
            simulation.advance(0.05, 10);
            assertEquals(0, first.getVelocity().x, 1e-3);
            assertEquals(0, second.getVelocity().x, 1e-3);
        }
    }

    private static PhysicalComponent body(GameState state, Geometry geometry, double mass, Vec2 centerOfMass, double moment, Vec2 position) {
        PhysicalComponent body = state.construction.createPhysicalComponent(geometry, mass, centerOfMass, moment);
        body.setPosition(position);
        state.construction.registerForPhysics(body);
        return body;
    }

    private static com.angellight.spacegame.construction.PointConnection connect(GameState state, PhysicalComponent first, Vec2 firstPoint, PhysicalComponent second, Vec2 secondPoint) {
        return state.construction.createConnection(first.getID(), second.getID(), firstPoint, secondPoint, 100);
    }

    private static void assertConnectionGap(GameState state, PhysicalComponent first, Vec2 firstPoint, PhysicalComponent second, Vec2 secondPoint, double tolerance) {
        Vec2 secondInFirst = ReferenceFrameTransform.transformPosition(second, first, secondPoint, state.identities);
        assertEquals(firstPoint.x, secondInFirst.x, tolerance);
        assertEquals(firstPoint.y, secondInFirst.y, tolerance);
    }
}
