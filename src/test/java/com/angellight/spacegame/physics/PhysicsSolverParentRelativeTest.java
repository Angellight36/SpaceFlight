package com.angellight.spacegame.physics;

import static com.angellight.spacegame.physics.SpatialTestSupport.*;

import org.junit.jupiter.api.Test;

import com.angellight.spacegame.math.Vec3;
import com.angellight.spacegame.math.VectorMath;

class PhysicsSolverParentRelativeTest {
    @Test
    void freeChildDoesNotInheritParentAcceleration() {
        PhysicsTestWorld world = new PhysicsTestWorld();
        TestPhysicalBody parent = new TestPhysicalBody(world.ids, 10);
        parent.setOrientation(rotation(0.2, -0.4, 0.3));
        parent.setAngularVelocity(new Vec3(0.2, 0.3, -0.1));
        world.spawn(parent);
        TestPhysicalBody child = new TestPhysicalBody(world.ids, 1);
        child.setPosition(new Vec3(2, -3, 4));
        child.setVelocity(new Vec3(1, 2, -1));
        child.setAngularVelocity(new Vec3(0.1, -0.2, 0.3));
        world.spawn(child, parent.getID());
        parent.applyForce(new Vec3(3, 4, 5));
        parent.applyTorque(new Vec3(0.1, -0.2, 0.3));
        KinematicTransform before = ReferenceFrameTransform.resolveKinematic(child, world.universe, world.identities);
        Vec3 p = new Vec3(0,0,0), v = new Vec3(0,0,0);
        before.getTranslation(p); before.getVelocity(v);
        new PhysicsSolver(world.bodies, world.identities).update(0.0001);
        KinematicTransform after = ReferenceFrameTransform.resolveKinematic(child, world.universe, world.identities);
        Vec3 next = new Vec3(0,0,0);
        after.getTranslation(next);
        vector(next, VectorMath.add(p, VectorMath.scale(v, 0.0001)), 1e-8);
    }
}
