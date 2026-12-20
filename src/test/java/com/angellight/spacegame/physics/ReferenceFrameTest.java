package com.angellight.spacegame.physics;

import static com.angellight.spacegame.physics.SpatialTestSupport.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

import com.angellight.spacegame.math.Quaternion;
import com.angellight.spacegame.math.Vec3;

class ReferenceFrameTest {
    @Test
    void composesAndInvertsRotatingAcceleratingFrames() {
        PhysicsTestWorld world = new PhysicsTestWorld();
        TestPhysicalBody parent = new TestPhysicalBody(world.ids, 10);
        parent.setPosition(new Vec3(100, -20, 40));
        parent.setOrientation(rotation(0.3, -0.7, 0.2));
        parent.setVelocity(new Vec3(2, 3, -1));
        parent.setAcceleration(new Vec3(1, -2, 4));
        parent.setAngularVelocity(new Vec3(0.2, -0.4, 0.1));
        parent.setAngularAcceleration(new Vec3(-0.1, 0.3, 0.2));
        world.spawn(parent);
        TestPhysicalBody child = new TestPhysicalBody(world.ids, 1);
        child.setPosition(new Vec3(3, -2, 5));
        child.setOrientation(rotation(-0.4, 0.2, 0.5));
        child.setVelocity(new Vec3(-1, 2, 4));
        child.setAcceleration(new Vec3(0.1, -0.2, 0.7));
        child.setAngularVelocity(new Vec3(0.5, 0.1, -0.2));
        child.setAngularAcceleration(new Vec3(0.2, 0.3, -0.1));
        world.spawn(child, parent.getID());
        KinematicTransform toRoot = ReferenceFrameTransform.resolveKinematic(child, world.universe, world.identities);
        KinematicTransform fromRoot = ReferenceFrameTransform.resolveKinematic(world.universe, child, world.identities);
        Vec3 p = new Vec3(1, 4, -2), v = new Vec3(-3, 0.5, 2), a = new Vec3(0.2, -0.7, 1);
        Vec3 rp = new Vec3(0, 0, 0), rv = new Vec3(0, 0, 0), ra = new Vec3(0, 0, 0);
        toRoot.transformPosition(p, rp);
        toRoot.transformVelocity(p, v, rv);
        toRoot.transformAcceleration(p, v, a, ra);
        Vec3 backP = new Vec3(0, 0, 0), backV = new Vec3(0, 0, 0), backA = new Vec3(0, 0, 0);
        fromRoot.transformPosition(rp, backP);
        fromRoot.transformVelocity(rp, rv, backV);
        fromRoot.transformAcceleration(rp, rv, ra, backA);
        vector(backP, p, 1e-12); vector(backV, v, 1e-12); vector(backA, a, 1e-11);
        Quaternion q = rotation(0.2, 0.6, -0.1), composed = new Quaternion();
        toRoot.transformOrientation(q, composed);
        fromRoot.transformOrientation(composed, composed);
        orientation(composed, q, 1e-12);
    }

    @Test
    void reparentingPreservesMotionAtAstronomicalOffsetsAndRejectsCycles() {
        PhysicsTestWorld world = new PhysicsTestWorld();
        TestPhysicalBody a = new TestPhysicalBody(world.ids, 10);
        a.setPosition(new Vec3(1e12, -1e12, 1e12));
        a.setOrientation(rotation(0.2, 0.4, -0.3));
        a.setAngularVelocity(new Vec3(0.1, -0.2, 0.3));
        world.spawn(a);
        TestPhysicalBody b = new TestPhysicalBody(world.ids, 10);
        b.setPosition(new Vec3(0.25, 0.5, -0.75));
        b.setOrientation(rotation(-0.3, 0.1, 0.5));
        b.setVelocity(new Vec3(0.2, 0.1, -0.4));
        world.spawn(b, a.getID());
        TestPhysicalBody child = new TestPhysicalBody(world.ids, 1);
        child.setPosition(new Vec3(0.125, -0.25, 0.375));
        child.setVelocity(new Vec3(1, 2, 3));
        child.setAngularVelocity(new Vec3(-0.2, 0.3, 0.1));
        world.spawn(child, a.getID());
        KinematicTransform before = ReferenceFrameTransform.resolveKinematic(child, a, world.identities);
        child.changeParentID(b.getID(), world.identities);
        KinematicTransform after = ReferenceFrameTransform.resolveKinematic(child, a, world.identities);
        Vec3 x = new Vec3(0, 0, 0), y = new Vec3(0, 0, 0);
        before.getTranslation(x); after.getTranslation(y); vector(y, x, 1e-12);
        before.getVelocity(x); after.getVelocity(y); vector(y, x, 1e-12);
        before.getAngularVelocity(x); after.getAngularVelocity(y); vector(y, x, 1e-12);
        assertEquals(b.getID(), child.getParentID());
        assertThrows(IllegalArgumentException.class, new Executable() {
            @Override public void execute() { a.changeParentID(child.getID(), world.identities); }
        });
    }
}
