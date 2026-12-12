package com.angellight.spacegame.physics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

import com.angellight.spacegame.ID;
import com.angellight.spacegame.math.Angle2D;
import com.angellight.spacegame.math.Vec2;

class ReferenceFrameTest {
    @Test
    void positionDirectionVelocityAndAccelerationRoundTripAcrossRotatingFrames() {
        PhysicsTestWorld world = new PhysicsTestWorld();
        TestPhysicalBody parent = new TestPhysicalBody(world.ids, 100);
        parent.setPosition(new Vec2(10, 20));
        parent.setOrientation(new Angle2D(Math.PI / 2));
        parent.setVelocity(new Vec2(5, 7));
        parent.setAcceleration(new Vec2(1, 2));
        parent.setAngularVelocity(0.25);
        parent.setAngularAcceleration(0.1);
        world.spawn(parent);
        TestPhysicalBody child = new TestPhysicalBody(world.ids, 1);
        child.setPosition(new Vec2(100, 200));
        child.setOrientation(new Angle2D(0.3));
        child.setVelocity(new Vec2(20, 30));
        child.setAcceleration(new Vec2(3, 4));
        child.setAngularVelocity(0.05);
        child.setAngularAcceleration(-0.02);
        world.spawn(child, parent.getID());

        Vec2 localPosition = child.getPosition();
        Vec2 worldPosition = ReferenceFrameTransform.transformPosition(parent, world.universe, localPosition, world.identities);
        assertVector(new Vec2(worldPosition.x, worldPosition.y), -190, 120, 1e-12);
        Vec2 recoveredPosition = ReferenceFrameTransform.transformPosition(world.universe, parent, worldPosition, world.identities);
        assertVector(recoveredPosition, localPosition.x, localPosition.y, 1e-12);

        Vec2 localDirection = new Vec2(2, 3);
        Vec2 worldDirection = ReferenceFrameTransform.transformDirection(parent, world.universe, localDirection, world.identities);
        assertVector(worldDirection, -3, 2, 1e-12);
        Vec2 recoveredDirection = ReferenceFrameTransform.transformDirection(world.universe, parent, worldDirection, world.identities);
        assertVector(recoveredDirection, 2, 3, 1e-12);

        Vec2 worldVelocity = ReferenceFrameTransform.transformVelocity(parent, world.universe, localPosition, child.getVelocity(), world.identities);
        Vec2 localVelocity = ReferenceFrameTransform.transformVelocity(world.universe, parent, worldPosition, worldVelocity, world.identities);
        assertVector(localVelocity, 20, 30, 1e-12);
        Vec2 worldAcceleration = ReferenceFrameTransform.transformAcceleration(parent, world.universe, localPosition, child.getVelocity(), child.getAcceleration(), world.identities);
        Vec2 localAcceleration = ReferenceFrameTransform.transformAcceleration(world.universe, parent, worldPosition, worldVelocity, worldAcceleration, world.identities);
        assertVector(localAcceleration, 3, 4, 1e-11);
        assertEquals(Math.PI / 2 + 0.3, ReferenceFrameTransform.transformOrientation(parent, world.universe, child.getOrientation(), world.identities).getTheta(), 1e-12);
    }

    @Test
    void reparentingPreservesWorldStateAndLeavesAccumulatedLoadsUntouched() {
        PhysicsTestWorld world = new PhysicsTestWorld();
        TestPhysicalBody firstParent = new TestPhysicalBody(world.ids, 100);
        firstParent.setPosition(new Vec2(10, -20));
        firstParent.setOrientation(new Angle2D(0.7));
        firstParent.setVelocity(new Vec2(8, -4));
        firstParent.setAngularVelocity(0.12);
        world.spawn(firstParent);
        TestPhysicalBody secondParent = new TestPhysicalBody(world.ids, 100);
        secondParent.setPosition(new Vec2(-250, 700));
        secondParent.setOrientation(new Angle2D(-0.9));
        secondParent.setVelocity(new Vec2(-4, 1));
        secondParent.setAngularVelocity(-0.02);
        world.spawn(secondParent);
        TestPhysicalBody body = new TestPhysicalBody(world.ids, 1);
        body.setPosition(new Vec2(0.125, -0.25));
        body.setVelocity(new Vec2(3, 4));
        body.setAcceleration(new Vec2(-1, 2));
        body.setOrientation(new Angle2D(0.15));
        body.setAngularVelocity(0.07);
        body.setAngularAcceleration(-0.08);
        world.spawn(body, firstParent.getID());
        body.applyForce(new Vec2(2, 3), new Vec2(4, 0));
        Vec2 forceBefore = body.getAccumulatedForce();
        double torqueBefore = body.getAccumulatedTorque();
        ReferenceFrameTransform.State before = ReferenceFrameTransform.capture(body, world.identities);

        body.changeParentID(secondParent.getID(), world.identities);

        ReferenceFrameTransform.State after = ReferenceFrameTransform.capture(body, world.identities);
        assertEquals(secondParent.getID(), body.getParentID());
        assertVector(after.origin(), before.origin().x, before.origin().y, 1e-9);
        assertVector(after.velocity(), before.velocity().x, before.velocity().y, 1e-10);
        assertVector(after.acceleration(), before.acceleration().x, before.acceleration().y, 1e-9);
        assertEquals(0, Math.IEEEremainder(before.orientation() - after.orientation(), 2 * Math.PI), 1e-12);
        assertEquals(before.angularVelocity(), after.angularVelocity(), 1e-12);
        assertEquals(before.angularAcceleration(), after.angularAcceleration(), 1e-12);
        assertVector(body.getAccumulatedForce(), forceBefore.x, forceBefore.y, 0);
        assertEquals(torqueBefore, body.getAccumulatedTorque(), 0);
    }

    @Test
    void reparentingCannotAttachAFrameBeneathItsDescendant() {
        PhysicsTestWorld world = new PhysicsTestWorld();
        TestPhysicalBody parent = new TestPhysicalBody(world.ids, 2);
        world.spawn(parent);
        TestPhysicalBody child = new TestPhysicalBody(world.ids, 1);
        world.spawn(child, parent.getID());

        assertThrows(IllegalArgumentException.class, new Executable() {
            @Override
            public void execute() {
                parent.changeParentID(child.getID(), world.identities);
            }
        });

        assertEquals(world.universe.getID(), parent.getParentID());
        assertEquals(parent.getID(), child.getParentID());
        ReferenceFrameTransform.pathToRoot(child, world.identities);
    }

    @Test
    void missingParentsCyclesAndDisconnectedRootsAreRejected() {
        PhysicsTestWorld world = new PhysicsTestWorld();
        TestPhysicalBody body = new TestPhysicalBody(world.ids, 1);
        world.spawn(body);
        body.setParentIDRaw(new ID(9000));
        assertThrows(IllegalArgumentException.class, new Executable() {
            @Override
            public void execute() {
                ReferenceFrameTransform.pathToRoot(body, world.identities);
            }
        });

        body.setParentIDRaw(world.universe.getID());
        TestPhysicalBody otherRoot = new TestPhysicalBody(world.ids, 2);
        world.spawn(otherRoot);
        body.setParentIDRaw(otherRoot.getID());
        otherRoot.setParentIDRaw(body.getID());
        assertThrows(IllegalStateException.class, new Executable() {
            @Override
            public void execute() {
                ReferenceFrameTransform.pathToRoot(body, world.identities);
            }
        });
        otherRoot.setParentIDRaw(null);
        body.setParentIDRaw(world.universe.getID());
        assertThrows(IllegalArgumentException.class, new Executable() {
            @Override
            public void execute() {
                body.changeParentID(otherRoot.getID(), world.identities);
            }
        });
    }

    private static void assertVector(Vec2 actual, double x, double y, double tolerance) {
        assertEquals(x, actual.x, tolerance);
        assertEquals(y, actual.y, tolerance);
    }
}
