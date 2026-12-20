package com.angellight.spacegame.physics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.angellight.spacegame.GameSimulation;
import com.angellight.spacegame.GameState;
import com.angellight.spacegame.construction.BasicComponent;
import com.angellight.spacegame.construction.PhysicalComponent;
import com.angellight.spacegame.construction.PointConnection;
import com.angellight.spacegame.geometry.Circle;
import com.angellight.spacegame.geometry.CompoundGeometry;
import com.angellight.spacegame.math.Angle2D;
import com.angellight.spacegame.math.Vec2;
import com.angellight.spacegame.world.CelestialBody;
import com.angellight.spacegame.world.SimulationEnvironment;
import com.github.stephengold.joltjni.AaBox;
import com.github.stephengold.joltjni.ShapeRefC;
import com.github.stephengold.joltjni.Vec3;

class JoltRefinementTest {
    @Test
    void independentGroupsShareOnlyNearbySpacesAndConnectionsOverrideParentFrames() {
        GameState state = empty();
        BasicComponent frame = state.construction.createComponent(new Circle(1), 1, new Vec2(0, 0), 1);
        frame.setPosition(new Vec2(1e12, -1e12));
        PhysicalComponent first = body(state, frame.getID(), 0, 0);
        PhysicalComponent second = body(state, frame.getID(), 3, 0);
        PhysicalComponent distant = body(state, state.universe.getID(), -1e12, 1e12);
        PhysicalComponent third = body(state, state.universe.getID(), 1e12 + 6, -1e12);
        state.construction.createConnection(second.getID(), third.getID(), new Vec2(1.5, 0), new Vec2(-1.5, 0), 100);
        try (JoltPhysicsSpace physics = new JoltPhysicsSpace(state, 1)) {
            physics.step(0.01);
            assertEquals(2, physics.spaceCount());
            assertTrue(physics.sharesSpace(first, second));
            assertTrue(physics.sharesSpace(second, third));
            assertFalse(physics.sharesSpace(first, distant));
            assertTrue(physics.maximumConnectionError() < 0.001);
        }
    }

    @Test
    void independentSpacesMergeBeforeContactAndSeparateAgain() {
        GameState state = empty();
        PhysicalComponent first = body(state, state.universe.getID(), -1500, 0);
        PhysicalComponent second = body(state, state.universe.getID(), 1500, 0);
        state.construction.registerForCollision(first);
        state.construction.registerForCollision(second);
        first.setRestitutionCoefficient(1);
        second.setRestitutionCoefficient(1);
        first.setVelocity(new Vec2(100, 0));
        second.setVelocity(new Vec2(-100, 0));
        try (JoltPhysicsSpace physics = new JoltPhysicsSpace(state, 1)) {
            physics.step(0.1);
            assertEquals(2, physics.spaceCount());
            for (int step = 0; step < 148; step++) physics.step(0.1);
            assertTrue(physics.sharesSpace(first, second));
            physics.step(0.09);
            for (int step = 0; step < 30; step++) physics.step(0.001);
            assertTrue(first.getVelocity().x < -90);
            assertTrue(second.getVelocity().x > 90);
            first.setPosition(new Vec2(-5000, 0));
            second.setPosition(new Vec2(5000, 0));
            for (int step = 0; step < 61; step++) physics.step(0.001);
            assertEquals(2, physics.spaceCount());
        }
    }

    @Test
    void movingCelestialAnchorsAreIncludedInInteractionBounds() {
        GameState state = empty();
        CelestialBody left = new CelestialBody(state.identification, CelestialBody.Kind.PLANET, 1, 1);
        CelestialBody right = new CelestialBody(state.identification, CelestialBody.Kind.PLANET, 1, 1);
        left.setPosition(new Vec2(-1500, 0));
        right.setPosition(new Vec2(1500, 0));
        state.universe.spawn(left);
        state.universe.spawn(right);
        PhysicalComponent first = body(state, left.getID(), 0, 100);
        PhysicalComponent second = body(state, right.getID(), 0, 100);
        try (JoltPhysicsSpace physics = new JoltPhysicsSpace(state, 1)) {
            physics.step(0.1);
            assertFalse(physics.sharesSpace(first, second));
            left.setVelocity(new Vec2(20000, 0));
            right.setVelocity(new Vec2(-20000, 0));
            physics.prepareStep(0.1);
            assertTrue(physics.sharesSpace(first, second));
        }
    }

    @Test
    void transferPreservesRotatingCenterOfMassMotion() {
        GameState state = empty();
        PhysicalComponent first = body(state, state.universe.getID(), 0, 0);
        PhysicalComponent second = state.construction.createPhysicalComponent(state.universe.getID(), new Circle(0.5), 2, new Vec2(0.3, -0.2), 2);
        second.setPosition(new Vec2(5000, 0));
        second.setVelocity(new Vec2(3, -2));
        second.setAngularVelocity(0.8);
        state.construction.registerForPhysics(second);
        try (JoltPhysicsSpace physics = new JoltPhysicsSpace(state, 1)) {
            physics.step(0.01);
            assertFalse(physics.sharesSpace(first, second));
            second.setPosition(new Vec2(20, 10));
            Vec2 center = second.getCenterOfMassPosition();
            Vec2 velocity = second.getCenterOfMassVelocity();
            double heading = second.getOrientation().getTheta();
            physics.step(0.01);
            assertTrue(physics.sharesSpace(first, second));
            assertEquals(center.x + velocity.x * 0.01, second.getCenterOfMassPosition().x, 2e-4);
            assertEquals(center.y + velocity.y * 0.01, second.getCenterOfMassPosition().y, 2e-4);
            assertEquals(velocity.x, second.getCenterOfMassVelocity().x, 2e-4);
            assertEquals(velocity.y, second.getCenterOfMassVelocity().y, 2e-4);
            assertEquals(heading + 0.008, second.getOrientation().getTheta(), 2e-4);
            assertEquals(0.8, second.getAngularVelocity(), 2e-4);
        }
    }

    @Test
    void changingOneConnectionRetainsUnrelatedNativeConstraints() {
        GameState state = empty();
        PhysicalComponent a = body(state, state.universe.getID(), 0, 0);
        PhysicalComponent b = body(state, state.universe.getID(), 2, 0);
        PhysicalComponent c = body(state, state.universe.getID(), 4, 0);
        PointConnection first = connect(state, a, b);
        PointConnection second = connect(state, b, c);
        try (JoltPhysicsSpace physics = new JoltPhysicsSpace(state, 1)) {
            physics.step(0.01);
            Object retained = physics.constraintIdentity(a, b);
            Object replaced = physics.constraintIdentity(b, c);
            assertNotNull(retained);
            state.construction.createConnection(b.getID(), c.getID(), new Vec2(1, 0.5), new Vec2(-1, 0.5), 100);
            physics.step(0.01);
            assertSame(retained, physics.constraintIdentity(a, b));
            assertNotSame(replaced, physics.constraintIdentity(b, c));
            Object fixed = physics.constraintIdentity(b, c);
            PointConnection redundant = state.construction.createConnection(b.getID(), c.getID(), new Vec2(1, -0.5), new Vec2(-1, -0.5), 100);
            physics.step(0.01);
            assertSame(fixed, physics.constraintIdentity(b, c));
            assertTrue(state.construction.removeConnection(redundant.getID()));
            physics.step(0.01);
            assertSame(fixed, physics.constraintIdentity(b, c));
            assertTrue(state.construction.removeConnection(second.getID()));
            physics.step(0.01);
            assertSame(retained, physics.constraintIdentity(a, b));
            assertTrue(state.construction.removeConnection(first.getID()));
            physics.step(0.01);
            assertEquals(1, physics.nativeConstraintCount());
        }
    }

    @Test
    void asymmetricShapeKeepsGeometryAndUsesAuthoritativeCenterForImpulses() {
        GameState state = empty();
        CompoundGeometry shape = new CompoundGeometry(List.of(new CompoundGeometry.Part(new Circle(0.5), -2, 0, 0), new CompoundGeometry.Part(new Circle(0.5), 1, 0, 0)));
        Vec2 center = new Vec2(0.7, -0.2);
        JoltPhysicsRuntime.initialize();
        try (ShapeRefC nativeShape = JoltShapeFactory.create(shape, center); AaBox bounds = nativeShape.getLocalBounds()) {
            Vec3 nativeCenter = nativeShape.getCenterOfMass();
            Vec3 min = bounds.getMin();
            Vec3 max = bounds.getMax();
            assertEquals(center.x, nativeCenter.getX(), 1e-6);
            assertEquals(center.y, nativeCenter.getY(), 1e-6);
            assertEquals(-2.5, min.getX() + nativeCenter.getX(), 1e-5);
            assertEquals(1.5, max.getX() + nativeCenter.getX(), 1e-5);
        }
        PhysicalComponent body = state.construction.createPhysicalComponent(shape, 2, center, 4);
        state.construction.registerForPhysics(body);
        body.applyImpulse(new Vec2(0, 4), new Vec2(2, 0));
        try (JoltPhysicsSpace physics = new JoltPhysicsSpace(state, 1)) {
            physics.step(0.01);
            assertEquals(2, body.getCenterOfMassVelocity().y, 2e-5);
            assertEquals(1.3, body.getAngularVelocity(), 2e-5);
            assertTrue(Math.abs(body.getOrientation().getSin()) > 0.01);
        }
    }

    @Test
    void asymmetricCollisionGeometryAndDifferentCentersKeepConnectionAnchors() {
        GameState state = empty();
        CompoundGeometry shape = new CompoundGeometry(List.of(new CompoundGeometry.Part(new Circle(0.5), -2, 0, 0), new CompoundGeometry.Part(new Circle(0.5), 1, 0, 0)));
        PhysicalComponent first = state.construction.createPhysicalComponent(shape, 2, new Vec2(0.7, -0.2), 4);
        PhysicalComponent second = state.construction.createPhysicalComponent(new Circle(0.5), 1, new Vec2(-0.1, 0.2), 1);
        second.setPosition(new Vec2(2, 0));
        state.construction.registerForPhysics(first);
        state.construction.registerForPhysics(second);
        state.construction.registerForCollision(first);
        state.construction.registerForCollision(second);
        first.setVelocity(new Vec2(1, 0));
        try (JoltPhysicsSpace physics = new JoltPhysicsSpace(state, 1)) {
            physics.step(0.01);
            assertTrue(physics.lastStepContactCount() > 0);
        }
        GameState connected = empty();
        PhysicalComponent a = connected.construction.createPhysicalComponent(shape, 2, new Vec2(0.7, -0.2), 4);
        PhysicalComponent b = connected.construction.createPhysicalComponent(new Circle(0.5), 1, new Vec2(-0.1, 0.2), 1);
        b.setPosition(new Vec2(2, 0));
        connected.construction.registerForPhysics(a);
        connected.construction.registerForPhysics(b);
        connected.construction.createConnection(a.getID(), b.getID(), new Vec2(1, 0.25), new Vec2(-1, 0.25), 100);
        connected.construction.createConnection(a.getID(), b.getID(), new Vec2(1, -0.25), new Vec2(-1, -0.25), 100);
        b.applyAngularImpulse(0.5);
        try (JoltPhysicsSpace physics = new JoltPhysicsSpace(connected, 1)) {
            for (int step = 0; step < 100; step++) physics.step(0.001);
            assertTrue(physics.maximumConnectionError() < 2e-4);
            assertEquals(a.getAngularVelocity(), b.getAngularVelocity(), 2e-4);
        }
    }

    @Test
    void acceleratingAndRotatingCelestialParentDoesNotAccelerateFreeChild() {
        GameState state = empty();
        CelestialBody parent = new CelestialBody(state.identification, CelestialBody.Kind.PLANET, 1000, 1);
        parent.setPosition(new Vec2(1000, 20));
        parent.setVelocity(new Vec2(3, -2));
        parent.setMomentOfInertia(1000);
        parent.setAngularVelocity(0.4);
        state.universe.spawn(parent);
        PhysicalComponent child = body(state, parent.getID(), 10, 0);
        child.setVelocity(new Vec2(1, 2));
        child.setAngularVelocity(-0.2);
        ReferenceFrameTransform.State initial = ReferenceFrameTransform.capture(child, state.identities);
        try (GameSimulation simulation = new GameSimulation(state, 1)) {
            for (int step = 0; step < 100; step++) {
                parent.applyForce(new Vec2(10000, 0));
                parent.applyTorque(3000);
                simulation.step(0.01);
            }
            ReferenceFrameTransform.State result = ReferenceFrameTransform.capture(child, state.identities);
            // The parent's gravity is real; at this mass it is negligible.
            assertEquals(initial.origin().x + initial.velocity().x, result.origin().x, 0.03);
            assertEquals(initial.origin().y + initial.velocity().y, result.origin().y, 0.03);
            assertEquals(initial.velocity().x, result.velocity().x, 0.03);
            assertEquals(initial.velocity().y, result.velocity().y, 0.03);
            assertEquals(initial.angularVelocity(), result.angularVelocity(), 1e-4);
        }
    }

    @Test
    void capacityFailureClosesCleanlyAndDoesNotContinue() {
        GameState state = empty();
        body(state, state.universe.getID(), 0, 0);
        body(state, state.universe.getID(), 2, 0);
        JoltPhysicsSpace physics = new JoltPhysicsSpace(state, 1, 1, 1024, 1024);
        assertThrows(IllegalStateException.class, new org.junit.jupiter.api.function.Executable() {
            @Override
            public void execute() {
                physics.step(0.01);
            }
        });
        assertThrows(IllegalStateException.class, new org.junit.jupiter.api.function.Executable() {
            @Override
            public void execute() {
                physics.step(0.01);
            }
        });
        physics.close();
        physics.close();
    }

    @Test
    void nativeContactCapacityFailureIsReportedAndStopsTheWorld() {
        GameState state = empty();
        for (int index = 0; index < 32; index++) {
            PhysicalComponent body = state.construction.createPhysicalComponent(new Circle(1), 1, new Vec2(0, 0), 1);
            body.setPosition(new Vec2(index % 8 * 0.1, index / 8 * 0.1));
            state.construction.registerForPhysics(body);
            state.construction.registerForCollision(body);
        }
        try (JoltPhysicsSpace physics = new JoltPhysicsSpace(state, 1, 64, 1, 1)) {
            org.junit.jupiter.api.function.Executable step = new org.junit.jupiter.api.function.Executable() {
                @Override
                public void execute() {
                    physics.step(0.001);
                }
            };
            IllegalStateException failure = assertThrows(IllegalStateException.class, step);
            assertTrue(failure.getMessage().contains("Jolt update failed with error flags"));
            assertThrows(IllegalStateException.class, step);
        }
    }

    private static GameState empty() {
        return new GameState(SimulationEnvironment.EMPTY_SPACE);
    }

    private static PhysicalComponent body(GameState state, com.angellight.spacegame.ID parent, double x, double y) {
        PhysicalComponent result = state.construction.createPhysicalComponent(parent, new Circle(0.5), 2, new Vec2(0, 0), 2);
        result.setPosition(new Vec2(x, y));
        state.construction.registerForPhysics(result);
        return result;
    }

    private static PointConnection connect(GameState state, PhysicalComponent first, PhysicalComponent second) {
        return state.construction.createConnection(first.getID(), second.getID(), new Vec2(1, 0), new Vec2(-1, 0), 100);
    }
}
