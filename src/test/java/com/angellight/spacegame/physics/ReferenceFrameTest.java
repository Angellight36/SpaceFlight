package com.angellight.spacegame.physics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;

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
        assertSame(parent, ReferenceFrameTransform.commonAncestor(parent, child, world.identities));
    }

    @Test
    void invalidParentChangesLeaveTopologyAndMotionIntact() {
        PhysicsTestWorld world = new PhysicsTestWorld();
        TestPhysicalBody body = new TestPhysicalBody(world.ids, 1);
        world.spawn(body);
        TestPhysicalBody child = new TestPhysicalBody(world.ids, 1);
        world.spawn(child, body.getID());
        body.setPosition(new Vec2(3, 5));
        assertThrows(IllegalArgumentException.class, new Executable() {
            @Override
            public void execute() {
                body.setParentIDRaw(new ID(9000), world.identities);
            }
        });
        assertThrows(IllegalArgumentException.class, new Executable() {
            @Override
            public void execute() {
                body.setParentIDRaw(child.getID(), world.identities);
            }
        });
        TestPhysicalBody otherRoot = new TestPhysicalBody(world.ids, 1);
        world.spawn(otherRoot, null);
        assertThrows(IllegalArgumentException.class, new Executable() {
            @Override
            public void execute() {
                body.changeParentID(otherRoot.getID(), world.identities);
            }
        });
        assertThrows(IllegalArgumentException.class, new Executable() {
            @Override
            public void execute() {
                ReferenceFrameTransform.resolveSpatial(body, otherRoot, world.identities);
            }
        });
        assertEquals(List.of(body.getID()), world.universe.getChildIDs());
        assertEquals(List.of(child.getID()), body.getChildIDs());
        assertEquals(world.universe.getID(), body.getParentID());
        assertEquals(body.getID(), child.getParentID());
        assertEquals(1, body.getDepth());
        assertEquals(2, child.getDepth());
        assertVector(body.getPosition(), 3, 5, 0);
    }

    @Test
    void rawReparentingMaintainsLinksAndAdjustsEveryDescendantDepth() {
        PhysicsTestWorld world = new PhysicsTestWorld();
        TestPhysicalBody left = spawn(world, world.universe.getID());
        TestPhysicalBody right = spawn(world, world.universe.getID());
        TestPhysicalBody deeper = spawn(world, right.getID());
        TestPhysicalBody moved = spawn(world, left.getID());
        TestPhysicalBody child = spawn(world, moved.getID());
        TestPhysicalBody grandchild = spawn(world, child.getID());
        moved.setPosition(new Vec2(2, -3));
        assertThrows(UnsupportedOperationException.class, new Executable() {
            @Override
            public void execute() {
                moved.getChildIDs().clear();
            }
        });

        moved.setParentIDRaw(right.getID(), world.identities);
        assertEquals(List.of(), left.getChildIDs());
        assertEquals(List.of(deeper.getID(), moved.getID()), right.getChildIDs());
        assertEquals(2, moved.getDepth());
        assertEquals(3, child.getDepth());
        assertEquals(4, grandchild.getDepth());

        moved.setParentIDRaw(deeper.getID(), world.identities);
        moved.setParentIDRaw(deeper.getID(), world.identities);
        assertEquals(List.of(deeper.getID()), right.getChildIDs());
        assertEquals(List.of(moved.getID()), deeper.getChildIDs());
        assertEquals(List.of(child.getID()), moved.getChildIDs());
        assertEquals(3, moved.getDepth());
        assertEquals(4, child.getDepth());
        assertEquals(5, grandchild.getDepth());
        assertVector(moved.getPosition(), 2, -3, 0);
        assertSame(right, ReferenceFrameTransform.commonAncestor(grandchild, right, world.identities));
    }

    @Test
    void reparentingBetweenRotatingParentsPreservesSmallMotionUnderAstronomicalOffsets() {
        PhysicsTestWorld world = new PhysicsTestWorld();
        TestPhysicalBody common = spawn(world, world.universe.getID());
        common.setPosition(new Vec2(1e18, -1e18));
        common.setOrientation(new Angle2D(0.47));
        common.setVelocity(new Vec2(1e12, -1e12));
        TestPhysicalBody start = spawn(world, common.getID());
        setMotion(start, new Vec2(10, 0), 0, new Vec2(2, 3), new Vec2(4, -1), 0.25, 0.125);
        TestPhysicalBody destination = spawn(world, common.getID());
        setMotion(destination, new Vec2(12, 0), Math.PI / 2, new Vec2(1, 1), new Vec2(0, 1), 0.5, -0.25);
        TestPhysicalBody body = spawn(world, start.getID());
        setMotion(body, new Vec2(0.25, 0.5), 0.2, new Vec2(-0.5, 0.25), new Vec2(0.5, -0.75), 0.2, 0.4);

        body.changeParentID(destination.getID(), world.identities);

        assertEquals(3, body.getDepth());
        assertEquals(List.of(), start.getChildIDs());
        assertEquals(List.of(body.getID()), destination.getChildIDs());
        assertVector(body.getPosition(), 0.5, 1.75, 1e-12);
        assertVector(body.getVelocity(), 3.1875, -0.625, 1e-12);
        assertVector(body.getAcceleration(), -3.9375, -6.921875, 1e-12);
        assertEquals(Math.cos(0.2 - Math.PI / 2), body.getOrientation().getCos(), 1e-12);
        assertEquals(Math.sin(0.2 - Math.PI / 2), body.getOrientation().getSin(), 1e-12);
        assertEquals(-0.05, body.getAngularVelocity(), 1e-12);
        assertEquals(0.775, body.getAngularAcceleration(), 1e-12);
    }

    @Test
    void reparentingSubtractsDistantParentOriginsBeforeApplyingTheLocalOffset() {
        PhysicsTestWorld world = new PhysicsTestWorld();
        TestPhysicalBody first = spawn(world, world.universe.getID());
        TestPhysicalBody second = spawn(world, world.universe.getID());
        first.setPosition(new Vec2(1e18, 0));
        second.setPosition(new Vec2(1e18 + 128, 0));
        TestPhysicalBody body = spawn(world, first.getID());
        body.setPosition(new Vec2(0.25, 2.5));

        body.changeParentID(second.getID(), world.identities);

        assertVector(body.getPosition(), -127.75, 2.5, 0);
    }

    @Test
    void resolvesDifferentDepthsAndReusesOutputsForSpinningAndAcceleratingFrames() {
        PhysicsTestWorld world = new PhysicsTestWorld();
        TestPhysicalBody common = spawn(world, world.universe.getID());
        common.setPosition(new Vec2(1e18, -1e18));
        TestPhysicalBody parent = spawn(world, common.getID());
        setMotion(parent, new Vec2(10, -4), Math.PI / 2, new Vec2(3, 4), new Vec2(5, 6), 2, 3);
        TestPhysicalBody source = spawn(world, parent.getID());
        setMotion(source, new Vec2(0.5, 1), Math.PI / 2, new Vec2(2, -1), new Vec2(-0.5, 0.5), 0.25, -0.5);
        TestPhysicalBody target = spawn(world, common.getID());
        setMotion(target, new Vec2(12, 2), Math.PI / 2, new Vec2(-1, 2), new Vec2(1, -1), 0.5, 0.25);
        assertSame(common, ReferenceFrameTransform.commonAncestor(source, target, world.identities));
        assertSame(common, ReferenceFrameTransform.commonAncestor(target, source, world.identities));

        Vec2 point = new Vec2(2, 1);
        Vec2 localVelocity = new Vec2(0.5, -0.25);
        Vec2 localAcceleration = new Vec2(0.5, -0.75);
        Vec2 value = new Vec2(0, 0);
        Angle2D rotation = new Angle2D();
        KinematicTransform motion = new KinematicTransform();
        SpatialTransform spatial = new SpatialTransform();
        ReferenceFrameTransform.resolveKinematic(source, target, world.identities, motion);
        ReferenceFrameTransform.resolveSpatial(source, target, world.identities, spatial);
        spatial.transformPosition(point, value);
        assertVector(value, -6.5, 5, 1e-12);
        assertVector(ReferenceFrameTransform.transformPosition(source, target, point, world.identities), value.x, value.y, 1e-12);
        motion.transformPosition(point, value);
        assertVector(value, -6.5, 5, 1e-12);
        spatial.transformDirection(point, value);
        assertVector(value, -1, 2, 1e-12);
        spatial.transformOrientation(rotation, rotation);
        assertEquals(Math.PI / 2, rotation.getTheta(), 1e-12);
        motion.transformVelocity(point, localVelocity, value);
        assertVector(value, 0.25, -2.5, 1e-12);
        assertVector(ReferenceFrameTransform.transformVelocity(source, target, point, localVelocity, world.identities), value.x, value.y, 1e-12);
        motion.transformAcceleration(point, localVelocity, localAcceleration, value);
        assertVector(value, 1.1875, -6.375, 1e-12);
        assertVector(ReferenceFrameTransform.transformAcceleration(source, target, point, localVelocity, localAcceleration, world.identities), value.x, value.y, 1e-12);
        assertEquals(1.75, motion.getAngularVelocity(), 1e-12);
        assertEquals(2.25, motion.getAngularAcceleration(), 1e-12);

        ReferenceFrameTransform.resolveKinematic(source, source, world.identities, motion);
        ReferenceFrameTransform.resolveSpatial(source, source, world.identities, spatial);
        spatial.transformPosition(point, value);
        assertVector(value, 2, 1, 0);
        motion.transformVelocity(point, localVelocity, value);
        assertVector(value, 0.5, -0.25, 0);
        motion.transformAcceleration(point, localVelocity, localAcceleration, value);
        assertVector(value, 0.5, -0.75, 0);
        assertEquals(0, motion.getAngularVelocity(), 0);
        assertEquals(0, motion.getAngularAcceleration(), 0);

        // Refill both results for the sibling frames, then move one and resolve again.
        ReferenceFrameTransform.resolveSpatial(parent, target, world.identities, spatial);
        ReferenceFrameTransform.resolveKinematic(parent, target, world.identities, motion);
        spatial.getTranslation(value);
        assertVector(value, -6, 2, 1e-12);
        motion.getTranslation(value);
        assertVector(value, -6, 2, 1e-12);
        target.setPosition(new Vec2(12, 3));
        motion.getTranslation(value);
        assertVector(value, -6, 2, 1e-12);
        ReferenceFrameTransform.resolveKinematic(parent, target, world.identities, motion);
        motion.getTranslation(value);
        assertVector(value, -7, 2, 1e-12);
    }

    @Test
    void frameGettersWriteIntoCallerStorageAndStillReturnDefensiveCopies() {
        PhysicsTestWorld world = new PhysicsTestWorld();
        TestPhysicalBody body = spawn(world, world.universe.getID());
        setMotion(body, new Vec2(5, -8), 0.7, new Vec2(-3, 6), new Vec2(0.5, 1), 2, 3);
        Vec2 output = new Vec2(0, 0);
        Angle2D angle = new Angle2D();
        body.getPosition(output);
        body.getPosition().x = 0;
        assertVector(body.getPosition(), output.x, output.y, 0);
        body.getVelocity(output);
        body.getVelocity().x = 0;
        assertVector(body.getVelocity(), output.x, output.y, 0);
        body.getAcceleration(output);
        body.getAcceleration().x = 0;
        assertVector(body.getAcceleration(), output.x, output.y, 0);
        body.getOrientation(angle);
        body.getOrientation().setAngle(0);
        assertEquals(body.getOrientation().getTheta(), angle.getTheta(), 0);
    }

    private static TestPhysicalBody spawn(PhysicsTestWorld world, ID parentID) {
        TestPhysicalBody body = new TestPhysicalBody(world.ids, 1);
        world.spawn(body, parentID);
        return body;
    }

    private static void setMotion(ReferenceFrame frame, Vec2 position, double heading, Vec2 velocity, Vec2 acceleration, double angularVelocity, double angularAcceleration) {
        frame.setPosition(position);
        frame.setOrientation(new Angle2D(heading));
        frame.setVelocity(velocity);
        frame.setAcceleration(acceleration);
        frame.setAngularVelocity(angularVelocity);
        frame.setAngularAcceleration(angularAcceleration);
    }

    private static void assertVector(Vec2 actual, double x, double y, double tolerance) {
        assertEquals(x, actual.x, tolerance);
        assertEquals(y, actual.y, tolerance);
    }
}
