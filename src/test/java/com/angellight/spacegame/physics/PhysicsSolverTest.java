package com.angellight.spacegame.physics;

import static com.angellight.spacegame.physics.SpatialTestSupport.*;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import com.angellight.spacegame.math.InertiaTensor;
import com.angellight.spacegame.math.Vec3;
import com.angellight.spacegame.math.VectorMath;

class PhysicsSolverTest {
    @Test
    void offCenterLoadsAndImpulsesUseAllAxes() {
        PhysicsTestWorld world = new PhysicsTestWorld();
        TestPhysicalBody body = new TestPhysicalBody(world.ids, 2);
        body.setOrientation(rotation(0.4, -0.2, 0.7));
        body.setCenterOfMass(new Vec3(0.2, -0.1, 0.3));
        body.setInertiaTensor(new InertiaTensor(3, 4, 5, 0.2, -0.1, 0.3));
        world.spawn(body);
        Vec3 force = new Vec3(2, -3, 4), point = new Vec3(1, 2, -1);
        body.applyForce(force, point);
        body.applyImpulse(new Vec3(1, 2, 3), point);
        Vec3 expected = body.getOrientation().rotate(VectorMath.cross(new Vec3(0.8, 2.1, -1.3), force));
        vector(body.getAccumulatedTorque(), expected, 1e-12);
        assertTrue(body.getAccumulatedAngularImpulse().length() > 0);
    }

    @Test
    void integratesAsymmetricInertiaAndCenterOfMass() {
        PhysicsTestWorld world = new PhysicsTestWorld();
        TestPhysicalBody body = new TestPhysicalBody(world.ids, 2);
        body.setCenterOfMass(new Vec3(0.25, -0.5, 0.75));
        body.setInertiaTensor(new InertiaTensor(3, 4, 5, 0.2, -0.1, 0.3));
        body.setAngularVelocity(new Vec3(0.2, 0.3, 0.4));
        body.setVelocity(new Vec3(1, -2, 3));
        world.spawn(body);
        Vec3 center = body.getCenterOfMassPosition(), velocity = body.getCenterOfMassVelocity();
        new PhysicsSolver(world.bodies, world.identities).update(0.001);
        vector(body.getCenterOfMassPosition(), center.x + velocity.x * 0.001, center.y + velocity.y * 0.001, center.z + velocity.z * 0.001, 1e-10);
        vector(body.getAccumulatedForce(), 0, 0, 0, 0);
        assertTrue(body.getAngularVelocity().length() > 0);
    }
}
