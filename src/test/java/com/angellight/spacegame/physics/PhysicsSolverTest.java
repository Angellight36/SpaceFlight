package com.angellight.spacegame.physics;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

import com.angellight.spacegame.geometry.OrientedBox;
import com.angellight.spacegame.math.Angle2D;
import com.angellight.spacegame.math.Vec2;

class PhysicsSolverTest {
    @Test
    void bodyLocalForcesAccumulateInParentAxesAndTorqueUsesCenterOfMass() {
        PhysicsTestWorld world = new PhysicsTestWorld();
        TestPhysicalBody body = new TestPhysicalBody(world.ids, 2);
        body.setMassGeometry(new OrientedBox(1, 1, 2, 0, 0));
        body.setOrientation(new Angle2D(Math.PI / 2));
        world.spawn(body);

        body.applyForce(new Vec2(2, 0));
        body.applyForce(new Vec2(0, 3), new Vec2(2, 0));

        assertVector(body.getAccumulatedForce(), -3, 2, 1e-12);
        assertEquals(0, body.getAccumulatedTorque(), 1e-12);
        body.applyForce(new Vec2(1, 0), new Vec2(2, 2));
        assertEquals(-2, body.getAccumulatedTorque(), 1e-12);
        body.clearForces();
        assertVector(body.getAccumulatedForce(), 0, 0, 0);
        assertEquals(0, body.getAccumulatedTorque(), 0);
    }

    @Test
    void integratesCenterOfMassAndDerivesOriginAfterLinearAndAngularMotion() {
        PhysicsTestWorld world = new PhysicsTestWorld();
        TestPhysicalBody body = new TestPhysicalBody(world.ids, 2);
        body.setMassGeometry(new OrientedBox(1, 1, 2, 0, 0));
        body.setPosition(new Vec2(3, 5));
        body.setOrientation(new Angle2D(0.4));
        body.setVelocity(new Vec2(1, 2));
        body.setAngularVelocity(0.5);
        world.spawn(body);
        PhysicsSolver solver = new PhysicsSolver(world.bodies, world.identities);

        ReferenceFrameTransform.State before = ReferenceFrameTransform.capture(body, world.identities);
        Vec2 localOffset = body.getCenterOfMass();
        Vec2 initialOffset = rotate(before.orientation(), localOffset);
        Vec2 initialCenter = new Vec2(before.origin().x + initialOffset.x, before.origin().y + initialOffset.y);
        Vec2 initialCenterVelocity = new Vec2(before.velocity().x - before.angularVelocity() * initialOffset.y,
                before.velocity().y + before.angularVelocity() * initialOffset.x);
        body.applyForce(new Vec2(4, -2));
        body.applyTorque(3);
        double seconds = 2;
        double alpha = 3 / body.getMomentOfInertia();
        double omegaAfter = before.angularVelocity() + alpha * seconds;
        double headingAfter = before.orientation() + before.angularVelocity() * seconds + 0.5 * alpha * seconds * seconds;
        Vec2 force = body.getAccumulatedForce();
        Vec2 acceleration = new Vec2(force.x / body.getMass(), force.y / body.getMass());
        Vec2 centerAfter = new Vec2(initialCenter.x + initialCenterVelocity.x * seconds + 0.5 * acceleration.x * seconds * seconds,
                initialCenter.y + initialCenterVelocity.y * seconds + 0.5 * acceleration.y * seconds * seconds);
        Vec2 centerVelocityAfter = new Vec2(initialCenterVelocity.x + acceleration.x * seconds, initialCenterVelocity.y + acceleration.y * seconds);
        Vec2 offsetAfter = rotate(headingAfter, localOffset);

        solver.update(seconds);

        ReferenceFrameTransform.State after = ReferenceFrameTransform.capture(body, world.identities);
        assertVector(after.origin(), centerAfter.x - offsetAfter.x, centerAfter.y - offsetAfter.y, 1e-10);
        assertVector(after.velocity(), centerVelocityAfter.x + omegaAfter * offsetAfter.y, centerVelocityAfter.y - omegaAfter * offsetAfter.x, 1e-10);
        assertEquals(headingAfter, after.orientation(), 1e-12);
        assertEquals(omegaAfter, after.angularVelocity(), 1e-12);
        assertEquals(alpha, after.angularAcceleration(), 1e-12);
        assertVector(body.getAccumulatedForce(), 0, 0, 0);
        assertEquals(0, body.getAccumulatedTorque(), 0);
    }

    private static Vec2 rotate(double angle, Vec2 vector) {
        Angle2D orientation = new Angle2D(angle);
        return new Vec2(orientation.rotateX(vector.x, vector.y), orientation.rotateY(vector.x, vector.y));
    }

    private static void assertVector(Vec2 actual, double x, double y, double tolerance) {
        assertEquals(x, actual.x, tolerance);
        assertEquals(y, actual.y, tolerance);
    }
}
