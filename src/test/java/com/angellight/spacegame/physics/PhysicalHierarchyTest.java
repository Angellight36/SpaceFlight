package com.angellight.spacegame.physics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import com.angellight.spacegame.GameSimulation;
import com.angellight.spacegame.GameState;
import com.angellight.spacegame.construction.ForceComponent;
import com.angellight.spacegame.construction.PhysicalComponent;
import com.angellight.spacegame.geometry.Circle;
import com.angellight.spacegame.math.Angle2D;
import com.angellight.spacegame.math.Vec2;
import com.angellight.spacegame.world.SimulationEnvironment;

class PhysicalHierarchyTest {
    @Test
    void distantParentKeepsRigidAttachmentsLocalUnderSymmetricAndAsymmetricThrust() {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        PhysicalComponent beam = body(state, state.universe.getID(), new Vec2(1e18, -1e18));
        ForceComponent left = thruster(state, beam, -2);
        ForceComponent right = thruster(state, beam, 2);
        rigid(state, beam, left, -2);
        rigid(state, beam, right, 2);
        left.setThrottle(1);
        right.setThrottle(1);
        GameSimulation simulation = new GameSimulation(state);
        simulation.advance(2, 240);
        assertEquals(0, ReferenceFrameTransform.capture(beam, state.identities).angularVelocity(), 1e-9);
        assertTrue(ReferenceFrameTransform.capture(beam, state.identities).velocity().y > 1);
        assertGap(state, beam, left, -2, 1e-8);
        assertGap(state, beam, right, 2, 1e-8);
        left.setThrottle(0);
        simulation.advance(2, 240);
        assertTrue(Math.abs(ReferenceFrameTransform.capture(beam, state.identities).angularVelocity()) > 0.1);
        assertGap(state, beam, left, -2, 1e-8);
        assertGap(state, beam, right, 2, 1e-8);
    }

    @Test
    void nestedRotatingFramesConserveMomentumAndPermitSeparation() {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        PhysicalComponent root = body(state, state.universe.getID(), new Vec2(10, -3));
        root.setOrientation(new Angle2D(0.4));
        root.setVelocity(new Vec2(3, 2));
        root.setAngularVelocity(0.6);
        PhysicalComponent middle = body(state, root.getID(), new Vec2(2, 0));
        middle.setCenterOfMass(new Vec2(0.1, -0.2));
        PhysicalComponent end = body(state, middle.getID(), new Vec2(2, 0));
        long firstLink = state.construction.createConnection(root.getID(), middle.getID(), new Vec2(1, 0), new Vec2(-1, 0), 100).getID().getValue();
        state.construction.createConnection(middle.getID(), end.getID(), new Vec2(1, 0), new Vec2(-1, 0), 100);
        Vec2 initial = momentum(state, root, middle, end);
        double initialAngular = angularMomentum(state, root, middle, end);
        GameSimulation simulation = new GameSimulation(state);
        simulation.advance(0.1, 100);
        Vec2 result = momentum(state, root, middle, end);
        assertEquals(initial.x, result.x, 2e-6);
        assertEquals(initial.y, result.y, 2e-6);
        double angularError = Math.abs(initialAngular - angularMomentum(state, root, middle, end));
        double refinedAngularError = angularErrorAtRefinedStep();
        assertTrue(refinedAngularError < angularError * 0.6, "Angular error did not converge: " + angularError + " -> " + refinedAngularError);
        assertTrue(angularError < 0.001, "Angular momentum error: " + angularError);
        System.out.println("Nested momentum error: " + Math.hypot(initial.x - result.x, initial.y - result.y) + ", angular error: " + angularError + ", refined: " + refinedAngularError);
        assertTrue(state.construction.removeConnection(new com.angellight.spacegame.ID(firstLink)));
        ReferenceFrameTransform.State before = ReferenceFrameTransform.capture(middle, state.identities);
        middle.changeParentID(state.universe.getID(), state.identities);
        ReferenceFrameTransform.State after = ReferenceFrameTransform.capture(middle, state.identities);
        assertEquals(before.origin().x, after.origin().x, 1e-12);
        assertEquals(before.velocity().y, after.velocity().y, 1e-12);
        assertEquals(before.angularVelocity(), after.angularVelocity(), 1e-12);
        simulation.advance(0.1, 100);
        assertTrue(state.construction.connectionCount() == 1);
        Vec2 attachment = ReferenceFrameTransform.transformPosition(middle, root, new Vec2(-1, 0), state.identities);
        state.construction.createConnection(root.getID(), middle.getID(), attachment, new Vec2(-1, 0), 100);
        simulation.advance(0.01, 10);
        assertEquals(2, state.construction.connectionCount());
    }

    @Test
    void nestedClosedLoopAndArticulationRemainValidDuringAcceleratedFlight() {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        PhysicalComponent root = body(state, state.universe.getID(), new Vec2(0, 0));
        PhysicalComponent child = body(state, root.getID(), new Vec2(2, 0));
        ForceComponent tip = state.construction.createForceComponent(child.getID(), new Circle(0.25), 2, new Vec2(0, 0), 2,
                new Vec2(0, 0), new Vec2(0, 1), 0.1);
        tip.setPosition(new Vec2(0, 2));
        state.construction.registerForPhysics(tip);
        tip.setThrottle(1);
        state.construction.createConnection(root.getID(), child.getID(), new Vec2(1, 0), new Vec2(-1, 0), 100);
        state.construction.createConnection(child.getID(), tip.getID(), new Vec2(0, 1), new Vec2(0, -1), 100);
        state.construction.createConnection(root.getID(), tip.getID(), new Vec2(1, 1), new Vec2(-1, -1), 100);
        state.construction.createConnection(root.getID(), tip.getID(), new Vec2(1, 1), new Vec2(-1, -1), 100);
        GameSimulation simulation = new GameSimulation(state);
        double maximumGap = 0;
        for (int batch = 0; batch < 12; batch++) {
            simulation.advance(2, 240);
            Vec2 gap = ConstraintGeometry.difference(root, new Vec2(1, 1), tip, new Vec2(-1, -1), root, state.identities, false);
            maximumGap = Math.max(maximumGap, Math.hypot(gap.x, gap.y));
        }
        assertTrue(maximumGap <= 1e-8, "Maximum loop gap: " + maximumGap);
        System.out.println("Maximum sampled closed-loop gap over 24 s: " + maximumGap + " m");
        assertEquals(24, state.getSimulationSeconds(), 1e-12);
    }

    @Test
    void aSinglePointOnAPhysicalParentAllowsRelativeRotation() {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        PhysicalComponent root = body(state, state.universe.getID(), new Vec2(0, 0));
        PhysicalComponent child = body(state, root.getID(), new Vec2(2, 0));
        state.construction.createConnection(root.getID(), child.getID(), new Vec2(1, 0), new Vec2(-1, 0), 100);
        child.applyAngularImpulse(0.2);
        new GameSimulation(state).advance(0.1, 100);
        assertTrue(Math.abs(child.getAngularVelocity()) > 1e-3);
        Vec2 gap = ConstraintGeometry.difference(root, new Vec2(1, 0), child, new Vec2(-1, 0), root, state.identities, false);
        assertTrue(Math.hypot(gap.x, gap.y) <= 1e-8);
    }

    @Test
    void sustainedThrustAgreesAtNormalAndAcceleratedStepSizes() {
        double[] normal = fly(2400);
        double[] accelerated = fly(240);
        assertEquals(10, normal[0], 1e-5);
        assertEquals(10, accelerated[0], 1e-5);
        assertEquals(normal[1], accelerated[1], 1e-5);
    }

    @Test
    void redundantSystemRejectsIncompatibleAcceleration() {
        assertThrows(IllegalStateException.class, new org.junit.jupiter.api.function.Executable() {
            @Override public void execute() {
                ConnectionSolver.solveSymmetric(new double[][] { { 1, 1 }, { 1, 1 } }, new double[] { 1, -1 }, 1e-9, true);
            }
        });
        double[] result = ConnectionSolver.solveSymmetric(new double[][] { { 1, 1 }, { 1, 1 } }, new double[] { 2, 2 }, 1e-9, true);
        assertEquals(2, result[0] + result[1], 1e-12);
    }

    @Test
    void collisionImpulseReachesAParentedConnectedBody() {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        PhysicalComponent root = body(state, state.universe.getID(), new Vec2(0, 0));
        PhysicalComponent child = body(state, root.getID(), new Vec2(2, 0));
        PhysicalComponent projectile = body(state, state.universe.getID(), new Vec2(2.55, 0));
        projectile.setVelocity(new Vec2(-2, 0));
        state.construction.createConnection(root.getID(), child.getID(), new Vec2(1, 0), new Vec2(-1, 0), 100);
        state.construction.registerForCollision(root);
        state.construction.registerForCollision(child);
        state.construction.registerForCollision(projectile);
        new GameSimulation(state).advance(0.05, 10);
        assertTrue(ReferenceFrameTransform.capture(root, state.identities).velocity().x < -0.1);
        assertEquals(0, ConstraintGeometry.difference(root, new Vec2(1, 0), child, new Vec2(-1, 0), root, state.identities, false).x, 1e-8);
    }

    @Test
    void anUnconnectedChildDoesNotInheritAParentImpulse() {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        PhysicalComponent root = body(state, state.universe.getID(), new Vec2(2, 3));
        PhysicalComponent child = body(state, root.getID(), new Vec2(4, 1));
        child.setVelocity(new Vec2(1, -2));
        ReferenceFrameTransform.State initial = ReferenceFrameTransform.capture(child, state.identities);
        root.applyImpulse(new Vec2(4, 2));
        root.applyAngularImpulse(3);
        new RigidBodyResponseSolver(state.construction, state.physics, state.collidables, state.identities).resolveRequestedImpulses();
        ReferenceFrameTransform.State result = ReferenceFrameTransform.capture(child, state.identities);
        assertEquals(initial.velocity().x, result.velocity().x, 1e-12);
        assertEquals(initial.velocity().y, result.velocity().y, 1e-12);
        assertEquals(initial.angularVelocity(), result.angularVelocity(), 1e-12);
    }

    private static PhysicalComponent body(GameState state, com.angellight.spacegame.ID parent, Vec2 position) {
        PhysicalComponent body = state.construction.createPhysicalComponent(parent, new Circle(0.25), 2, new Vec2(0, 0), 2);
        body.setPosition(position);
        state.construction.registerForPhysics(body);
        return body;
    }

    private static double[] fly(int steps) {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        PhysicalComponent beam = body(state, state.universe.getID(), new Vec2(0, 0));
        ForceComponent left = thruster(state, beam, -2);
        ForceComponent right = thruster(state, beam, 2);
        rigid(state, beam, left, -2);
        rigid(state, beam, right, 2);
        left.setThrottle(1);
        right.setThrottle(1);
        new GameSimulation(state).advance(2, steps);
        assertGap(state, beam, left, -2, 1e-8);
        assertGap(state, beam, right, 2, 1e-8);
        ReferenceFrameTransform.State motion = ReferenceFrameTransform.capture(beam, state.identities);
        return new double[] { motion.velocity().y, motion.origin().y };
    }

    private static ForceComponent thruster(GameState state, PhysicalComponent parent, double x) {
        ForceComponent body = state.construction.createForceComponent(parent.getID(), new Circle(0.25), 1, new Vec2(0, 0), 1, new Vec2(0, 0), new Vec2(0, 1), 10);
        body.setPosition(new Vec2(x, 0));
        state.construction.registerForPhysics(body);
        return body;
    }

    private static void rigid(GameState state, PhysicalComponent beam, PhysicalComponent thruster, double x) {
        state.construction.createConnection(beam.getID(), thruster.getID(), new Vec2(x, -0.1), new Vec2(0, -0.1), 100);
        state.construction.createConnection(beam.getID(), thruster.getID(), new Vec2(x, 0.1), new Vec2(0, 0.1), 100);
    }

    private static void assertGap(GameState state, PhysicalComponent beam, PhysicalComponent thruster, double x, double tolerance) {
        Vec2 gap = ConstraintGeometry.difference(beam, new Vec2(x, 0.1), thruster, new Vec2(0, 0.1), beam, state.identities, false);
        assertTrue(Math.hypot(gap.x, gap.y) <= tolerance, "Attachment gap: " + Math.hypot(gap.x, gap.y));
    }

    private static Vec2 momentum(GameState state, PhysicalBody... bodies) {
        Vec2 result = new Vec2(0, 0);
        for (PhysicalBody body : bodies) {
            KinematicTransform transform = ReferenceFrameTransform.resolveKinematic(body, state.universe, state.identities);
            Vec2 velocity = new Vec2(0, 0);
            transform.transformVelocity(body.getCenterOfMass(), new Vec2(0, 0), velocity);
            result.x += body.getMass() * velocity.x;
            result.y += body.getMass() * velocity.y;
        }
        return result;
    }

    private static double angularMomentum(GameState state, PhysicalBody... bodies) {
        double result = 0;
        for (PhysicalBody body : bodies) {
            KinematicTransform transform = ReferenceFrameTransform.resolveKinematic(body, state.universe, state.identities);
            Vec2 position = new Vec2(0, 0);
            Vec2 velocity = new Vec2(0, 0);
            transform.transformPosition(body.getCenterOfMass(), position);
            transform.transformVelocity(body.getCenterOfMass(), new Vec2(0, 0), velocity);
            result += body.getMass() * (position.x * velocity.y - position.y * velocity.x)
                    + body.getMomentOfInertia() * transform.getAngularVelocity();
        }
        return result;
    }

    private static double angularErrorAtRefinedStep() {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        PhysicalComponent root = body(state, state.universe.getID(), new Vec2(10, -3));
        root.setOrientation(new Angle2D(0.4));
        root.setVelocity(new Vec2(3, 2));
        root.setAngularVelocity(0.6);
        PhysicalComponent middle = body(state, root.getID(), new Vec2(2, 0));
        middle.setCenterOfMass(new Vec2(0.1, -0.2));
        PhysicalComponent end = body(state, middle.getID(), new Vec2(2, 0));
        state.construction.createConnection(root.getID(), middle.getID(), new Vec2(1, 0), new Vec2(-1, 0), 100);
        state.construction.createConnection(middle.getID(), end.getID(), new Vec2(1, 0), new Vec2(-1, 0), 100);
        double initial = angularMomentum(state, root, middle, end);
        new GameSimulation(state).advance(0.1, 200);
        return Math.abs(initial - angularMomentum(state, root, middle, end));
    }
}
