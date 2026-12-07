package com.angellight.spacegame.physics;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;
import com.angellight.spacegame.IDGenerator;
import com.angellight.spacegame.geometry.Circle;
import com.angellight.spacegame.math.Angle2D;
import com.angellight.spacegame.math.Vec2;

/** Verifies inertial prediction, integration and observation across reference frames. */
class MotionTrajectoryTest {
    @Test
    void predictsAndIntegratesConstantForceAndTorque() {
        IDGenerator ids = new IDGenerator();
        PhysicsRegistry registry = new PhysicsRegistry(ids);
        PhysicalBody body = new PhysicalBody(ids, 2);
        body.setPosition(10, -3);
        body.setVelocity(4, -2);
        body.setHeading(new Angle2D(0.5));
        body.setAngularVelocity(0.25);
        body.setMomentOfInertia(4);
        body.addForce(6, -8);
        body.addTorque(8);
        registry.bodies.add(body);

        MotionTrajectory trajectory = MotionTrajectory.capture(body);
        MotionTrajectory.State middle = trajectory.at(1);
        MotionTrajectory.State end = trajectory.at(2);
        assertEquals(15.5, middle.x(), 1e-12);
        assertEquals(-7, middle.y(), 1e-12);
        assertEquals(24, end.x(), 1e-12);
        assertEquals(-15, end.y(), 1e-12);
        assertEquals(10, end.velocityX(), 1e-12);
        assertEquals(-10, end.velocityY(), 1e-12);
        assertEquals(5, end.heading(), 1e-12);
        assertEquals(4.25, end.angularVelocity(), 1e-12);
        assertEquals(6, body.getAccumulatedForce().x, 0);

        registry.update(2);
        assertState(end, body);
        assertEquals(0, body.getAccumulatedForce().x, 0);
        assertEquals(0, body.getAccumulatedForce().y, 0);
        assertEquals(0, body.getAccumulatedTorque(), 0);
        assertThrows(IllegalArgumentException.class, new InvalidSample(trajectory));
    }

    @Test
    void parentAndChildPredictionsSurviveMovingRotatingFrameCommit() {
        IDGenerator ids = new IDGenerator();
        PhysicsRegistry registry = new PhysicsRegistry(ids);
        PhysicalBody parent = new PhysicalBody(ids, 4);
        parent.setPosition(100, -50);
        parent.setVelocity(3, -1);
        parent.setHeading(new Angle2D(0.7));
        parent.setAngularVelocity(1.2);
        parent.setMomentOfInertia(2);
        parent.addForce(8, 4);
        parent.addTorque(-1);
        PhysicalBody child = new PhysicalBody(ids, 2);
        child.setPosition(105, -47);
        child.setVelocity(-2, 5);
        child.setHeading(new Angle2D(1.3));
        child.setAngularVelocity(-0.4);
        child.setMomentOfInertia(3);
        child.setReferenceFrame(parent.getCoordinateFrame());
        child.addForce(-4, 6);
        child.addTorque(1.5);
        registry.bodies.add(child);
        registry.bodies.add(parent);
        MotionTrajectory.State parentExpected = MotionTrajectory.capture(parent).at(0.75);
        MotionTrajectory.State childExpected = MotionTrajectory.capture(child).at(0.75);

        registry.update(0.75);
        assertState(parentExpected, parent);
        assertState(childExpected, child);
    }

    @Test
    void observationAndDiagnosticsDoNotRunCompliantSolverForOverlappingBodies() {
        IDGenerator ids = new IDGenerator();
        PhysicsRegistry registry = new PhysicsRegistry(ids);
        PhysicalBody first = new PhysicalBody(ids, 1);
        PhysicalBody second = new PhysicalBody(ids, 1);
        first.setCollider(new Collider(new Circle(1)));
        second.setCollider(new Collider(new Circle(1)));
        first.addForce(2, 0);
        registry.bodies.add(first);
        registry.bodies.add(second);
        CollisionSolver solver = new CollisionSolver(registry);
        solver.beginUpdate(true);
        ForceObserver observer = new ForceObserver(first);
        solver.observePreparedForces(0.1, 7, observer);
        assertTrue(observer.called);
        assertTrue(solver.captureDiagnostics().get(first.getID()).contacts().isEmpty());
        assertEquals(0, solver.work().forceEvaluations());
        solver.advance(0.1);
        assertEquals(0.01, first.getPosition().x, 1e-12);
        assertEquals(0, solver.work().forceEvaluations());
    }

    private static void assertState(MotionTrajectory.State expected, PhysicalBody body) {
        Vec2 position = body.getPosition();
        Vec2 velocity = body.getVelocity();
        Vec2 acceleration = body.getAcceleration();
        assertEquals(expected.x(), position.x, 1e-10);
        assertEquals(expected.y(), position.y, 1e-10);
        assertEquals(expected.velocityX(), velocity.x, 1e-10);
        assertEquals(expected.velocityY(), velocity.y, 1e-10);
        assertEquals(expected.accelerationX(), acceleration.x, 1e-10);
        assertEquals(expected.accelerationY(), acceleration.y, 1e-10);
        assertEquals(0, Math.IEEEremainder(body.getHeading().getTheta() - expected.heading(), 2 * Math.PI), 1e-10);
        assertEquals(expected.angularVelocity(), body.getAngularVelocity(), 1e-10);
        assertEquals(expected.angularAcceleration(), body.getAngularAcceleration(), 1e-10);
    }

    private record InvalidSample(MotionTrajectory trajectory) implements org.junit.jupiter.api.function.Executable {
        @Override public void execute() { trajectory.at(Double.NaN); }
    }

    private static final class ForceObserver implements java.util.function.DoubleConsumer {
        private final PhysicalBody body;
        private boolean called;
        private ForceObserver(PhysicalBody body) { this.body = body; }
        @Override public void accept(double time) {
            called = true;
            assertEquals(7, time, 0);
            assertEquals(2, body.getAccumulatedForce().x, 0);
        }
    }
}
