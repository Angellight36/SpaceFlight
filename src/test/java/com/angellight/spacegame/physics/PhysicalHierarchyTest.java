package com.angellight.spacegame.physics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import com.angellight.spacegame.GameSimulation;
import com.angellight.spacegame.GameState;
import com.angellight.spacegame.ID;
import com.angellight.spacegame.construction.BasicComponent;
import com.angellight.spacegame.construction.PhysicalComponent;
import com.angellight.spacegame.geometry.Circle;
import com.angellight.spacegame.math.Angle2D;
import com.angellight.spacegame.math.Vec2;
import com.angellight.spacegame.world.SimulationEnvironment;

class PhysicalHierarchyTest {
    @Test
    void largeParentTranslationDoesNotEraseLocalJoltMotionOrConnectionGeometry() {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        BasicComponent distantFrame = state.construction.createComponent(new Circle(1), 1, new Vec2(0, 0), 1);
        distantFrame.setPosition(new Vec2(1e12, -1e12));
        PhysicalComponent first = body(state, distantFrame.getID(), new Vec2(0, 0));
        PhysicalComponent second = body(state, distantFrame.getID(), new Vec2(2, 0));
        state.construction.createConnection(first.getID(), second.getID(), new Vec2(1, 0), new Vec2(-1, 0), 100);
        first.applyForce(new Vec2(3, 0));

        try (GameSimulation simulation = new GameSimulation(state)) {
            simulation.advance(0.5, 48);
            assertTrue(first.getPosition().x > 0.001, "Local position was " + first.getPosition().x + " and velocity was " + first.getVelocity().x);
            assertEquals(2, second.getPosition().x - first.getPosition().x, 2e-4);
            assertAttachmentCoincidence(state, first, new Vec2(1, 0), second, new Vec2(-1, 0), 2e-4);
        }
    }

    @Test
    void physicalChildKeepsItsInertialMotionWhenItsParentReceivesImpulse() {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        PhysicalComponent parent = body(state, state.universe.getID(), new Vec2(2, 3));
        PhysicalComponent child = body(state, parent.getID(), new Vec2(4, 1));
        child.setVelocity(new Vec2(1, -2));
        ReferenceFrameTransform.State initial = ReferenceFrameTransform.capture(child, state.identities);
        parent.applyImpulse(new Vec2(4, 2));
        parent.applyAngularImpulse(3);

        try (GameSimulation simulation = new GameSimulation(state)) {
            simulation.advance(0.01, 1);
            ReferenceFrameTransform.State result = ReferenceFrameTransform.capture(child, state.identities);
            assertEquals(initial.velocity().x, result.velocity().x, 1e-5);
            assertEquals(initial.velocity().y, result.velocity().y, 1e-5);
            assertEquals(initial.angularVelocity(), result.angularVelocity(), 1e-5);
            assertEquals(initial.origin().x + initial.velocity().x * 0.01, result.origin().x, 2e-4);
            assertEquals(initial.origin().y + initial.velocity().y * 0.01, result.origin().y, 2e-4);
        }
    }

    @Test
    void reparentingPreservesWorldMotionAndResynchronizesTheNativeBody() {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        BasicComponent firstFrame = state.construction.createComponent(new Circle(1), 1, new Vec2(0, 0), 1);
        firstFrame.setPosition(new Vec2(10, -3));
        firstFrame.setOrientation(new Angle2D(0.4));
        firstFrame.setVelocity(new Vec2(3, 2));
        firstFrame.setAngularVelocity(0.6);
        BasicComponent secondFrame = state.construction.createComponent(new Circle(1), 1, new Vec2(0, 0), 1);
        secondFrame.setPosition(new Vec2(-20, 5));
        secondFrame.setOrientation(new Angle2D(-0.7));
        PhysicalComponent body = body(state, firstFrame.getID(), new Vec2(2, 0));
        body.setOrientation(new Angle2D(0.2));
        body.setVelocity(new Vec2(1, -1));

        try (GameSimulation simulation = new GameSimulation(state)) {
            simulation.advance(0.01, 2);
            ReferenceFrameTransform.State before = ReferenceFrameTransform.capture(body, state.identities);
            body.changeParentID(secondFrame.getID(), state.identities);
            ReferenceFrameTransform.State after = ReferenceFrameTransform.capture(body, state.identities);
            assertEquals(before.origin().x, after.origin().x, 1e-10);
            assertEquals(before.origin().y, after.origin().y, 1e-10);
            assertEquals(before.orientation(), after.orientation(), 1e-10);
            assertEquals(before.velocity().x, after.velocity().x, 1e-10);
            assertEquals(before.velocity().y, after.velocity().y, 1e-10);
            assertEquals(before.angularVelocity(), after.angularVelocity(), 1e-10);
            simulation.advance(0.01, 2);
            ReferenceFrameTransform.State continued = ReferenceFrameTransform.capture(body, state.identities);
            assertTrue(Double.isFinite(continued.origin().x));
            assertTrue(Double.isFinite(continued.velocity().y));
        }
    }

    private static PhysicalComponent body(GameState state, ID parentID, Vec2 position) {
        PhysicalComponent body = state.construction.createPhysicalComponent(parentID, new Circle(0.25), 2, new Vec2(0, 0), 2);
        body.setPosition(position);
        state.construction.registerForPhysics(body);
        return body;
    }

    private static void assertAttachmentCoincidence(GameState state, PhysicalComponent first, Vec2 firstPoint, PhysicalComponent second, Vec2 secondPoint, double tolerance) {
        Vec2 secondInFirst = ReferenceFrameTransform.transformPosition(second, first, secondPoint, state.identities);
        assertEquals(firstPoint.x, secondInFirst.x, tolerance);
        assertEquals(firstPoint.y, secondInFirst.y, tolerance);
    }
}
