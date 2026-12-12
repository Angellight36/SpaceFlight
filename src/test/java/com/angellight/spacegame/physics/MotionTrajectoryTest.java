package com.angellight.spacegame.physics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

import com.angellight.spacegame.math.Angle2D;
import com.angellight.spacegame.math.Vec2;

class MotionTrajectoryTest {
    @Test
    void predictionMatchesCommittedCenterOfMassMotionAndConsumesLoadsAfterward() {
        PhysicsTestWorld world = new PhysicsTestWorld();
        TestPhysicalBody body = new TestPhysicalBody(world.ids, 2);
        body.setPosition(new Vec2(10, -3));
        body.setVelocity(new Vec2(4, -2));
        body.setOrientation(new Angle2D(0.5));
        body.setAngularVelocity(0.25);
        body.setMomentOfInertia(4);
        body.applyForce(new Vec2(6, -8));
        body.applyTorque(8);
        world.spawn(body);

        MotionTrajectory trajectory = MotionTrajectory.capture(body, world.identities);
        MotionTrajectory.State end = trajectory.at(2);
        double cosine = Math.cos(0.5);
        double sine = Math.sin(0.5);
        double accelerationX = (6 * cosine + 8 * sine) / 2;
        double accelerationY = (6 * sine - 8 * cosine) / 2;
        assertEquals(10 + 4 * 2 + 0.5 * accelerationX * 4, end.x(), 1e-12);
        assertEquals(-3 - 2 * 2 + 0.5 * accelerationY * 4, end.y(), 1e-12);
        assertEquals(4 + accelerationX * 2, end.velocityX(), 1e-12);
        assertEquals(-2 + accelerationY * 2, end.velocityY(), 1e-12);
        assertEquals(5, end.heading(), 1e-12);
        assertEquals(4.25, end.angularVelocity(), 1e-12);
        assertEquals(6 * cosine + 8 * sine, body.getAccumulatedForce().x, 1e-12);
        assertEquals(6 * sine - 8 * cosine, body.getAccumulatedForce().y, 1e-12);

        new PhysicsSolver(world.bodies, world.identities).update(2);
        ReferenceFrameTransform.State committed = ReferenceFrameTransform.capture(body, world.identities);
        assertState(end, committed);
        assertEquals(0, body.getAccumulatedForce().x, 0);
        assertEquals(0, body.getAccumulatedForce().y, 0);
        assertEquals(0, body.getAccumulatedTorque(), 0);
        assertThrows(IllegalArgumentException.class, new Executable() {
            @Override
            public void execute() {
                trajectory.at(Double.NaN);
            }
        });
    }

    @Test
    void allBodiesArePredictedBeforeParentChildStatesAreCommitted() {
        PhysicsTestWorld world = new PhysicsTestWorld();
        TestPhysicalBody parent = new TestPhysicalBody(world.ids, 4);
        parent.setPosition(new Vec2(100, -50));
        parent.setVelocity(new Vec2(3, -1));
        parent.setOrientation(new Angle2D(0.7));
        parent.setAngularVelocity(1.2);
        parent.setMomentOfInertia(2);
        parent.applyForce(new Vec2(8, 4));
        parent.applyTorque(-1);
        world.spawn(parent);
        TestPhysicalBody child = new TestPhysicalBody(world.ids, 2);
        child.setPosition(new Vec2(5, 3));
        child.setVelocity(new Vec2(-2, 5));
        child.setOrientation(new Angle2D(1.3));
        child.setAngularVelocity(-0.4);
        child.setMomentOfInertia(3);
        world.spawn(child, parent.getID());
        child.applyForce(new Vec2(-4, 6));
        child.applyTorque(1.5);
        MotionTrajectory.State parentExpected = MotionTrajectory.capture(parent, world.identities).at(0.75);
        MotionTrajectory.State childExpected = MotionTrajectory.capture(child, world.identities).at(0.75);

        new PhysicsSolver(world.bodies, world.identities).update(0.75);

        assertState(parentExpected, ReferenceFrameTransform.capture(parent, world.identities));
        assertState(childExpected, ReferenceFrameTransform.capture(child, world.identities));
    }

    private static void assertState(MotionTrajectory.State expected, ReferenceFrameTransform.State actual) {
        assertEquals(expected.x(), actual.origin().x, 1e-10);
        assertEquals(expected.y(), actual.origin().y, 1e-10);
        assertEquals(expected.velocityX(), actual.velocity().x, 1e-10);
        assertEquals(expected.velocityY(), actual.velocity().y, 1e-10);
        assertEquals(expected.accelerationX(), actual.acceleration().x, 1e-10);
        assertEquals(expected.accelerationY(), actual.acceleration().y, 1e-10);
        assertEquals(0, Math.IEEEremainder(actual.orientation() - expected.heading(), 2 * Math.PI), 1e-10);
        assertEquals(expected.angularVelocity(), actual.angularVelocity(), 1e-10);
        assertEquals(expected.angularAcceleration(), actual.angularAcceleration(), 1e-10);
    }
}
