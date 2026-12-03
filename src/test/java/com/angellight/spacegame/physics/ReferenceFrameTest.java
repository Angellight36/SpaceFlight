package com.angellight.spacegame.physics;

import com.angellight.spacegame.IDGenerator;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;
import com.angellight.spacegame.math.Vec2;
import com.angellight.spacegame.snapshot.SnapshotVector;

class ReferenceFrameTest {
    private static final IDGenerator TEST_IDS = new IDGenerator();

    @Test
    void localAndWorldConversionsRetainDoublePrecisionAndDoNotAliasInputs() {
        PhysicalBody reference = new PhysicalBody(TEST_IDS, 10);
        reference.setPosition(1e12, -1e12);
        ReferenceFrame frame = new ReferenceFrame(reference);
        Vec2 world = new Vec2(1e12 + 0.125, -1e12 - 0.25);
        Vec2 local = frame.toLocal(world);
        assertEquals(0.125, local.x);
        assertEquals(-0.25, local.y);
        Vec2 roundTrip = frame.toWorld(local);
        assertEquals(world.x, roundTrip.x);
        assertEquals(world.y, roundTrip.y);
        local.x = 999;
        roundTrip.y = 999;
        assertEquals(1e12, reference.getPositionRef().x);
        assertEquals(-1e12, reference.getPositionRef().y);
        assertEquals(1e12 + 0.125, world.x);
    }

    @Test
    void liveFrameFollowsPositionVelocityAndAccelerationWithoutRotatingAxes() {
        PhysicalBody reference = new PhysicalBody(TEST_IDS, 10);
        PhysicalBody observed = new PhysicalBody(TEST_IDS, 1);
        observed.setPosition(100, 200);
        observed.setVelocity(20, 30);
        observed.setAcceleration(3, 4);
        ReferenceFrame frame = new ReferenceFrame(reference);
        reference.setPosition(10, 20);
        reference.setVelocity(5, 7);
        reference.setAcceleration(1, 2);
        reference.getHeadingRef().setAngle(Math.PI / 2);
        assertVector(frame.getPos(observed), 90, 180);
        assertVector(frame.getVel(observed), 15, 23);
        assertVector(frame.getAccel(observed), 2, 2);
        reference.setPosition(30, 40);
        reference.setVelocity(8, 9);
        reference.setAcceleration(-2, -3);
        assertVector(frame.getPos(observed), 70, 160);
        assertVector(frame.getVel(observed), 12, 21);
        assertVector(frame.getAccel(observed), 5, 7);
        frame.getPos(observed).x = 0;
        frame.getVel(observed).x = 0;
        frame.getAccel(observed).x = 0;
        assertVector(observed.getPosition(), 100, 200);
        assertVector(observed.getVelocity(), 20, 30);
        assertVector(observed.getAcceleration(), 3, 4);
    }

    @Test
    void universeIsStationaryAndSelfReferenceHasZeroRelativeState() {
        PhysicalBody body = new PhysicalBody(TEST_IDS, 1);
        body.setPosition(5, -6);
        body.setVelocity(7, -8);
        body.setAcceleration(9, -10);
        ReferenceFrame universe = ReferenceFrame.universe();
        assertVector(universe.getPos(body), 5, -6);
        assertVector(universe.getVel(body), 7, -8);
        assertVector(universe.getAccel(body), 9, -10);
        Vec2 input = new Vec2(0.125, -0.25);
        assertNotSame(input, universe.toLocal(input));
        assertNotSame(input, universe.toWorld(input));
        ReferenceFrame self = new ReferenceFrame(body);
        assertVector(self.getPos(body), 0, 0);
        assertVector(self.getVel(body), 0, 0);
        assertVector(self.getAccel(body), 0, 0);
    }

    @Test
    void capturedFrameIsImmutableAndIndependentOfLaterReferenceMovement() {
        PhysicalBody body = new PhysicalBody(TEST_IDS, 1);
        body.setPosition(1e12, -1e12);
        body.setVelocity(10, -20);
        body.setAcceleration(1, -2);
        ReferenceFrame frame = new ReferenceFrame(body);
        ReferenceFrame.State frozen = frame.capture();
        body.setPosition(0, 0);
        body.setVelocity(0, 0);
        body.setAcceleration(0, 0);
        SnapshotVector local = frozen.toLocal(new SnapshotVector(1e12 + 0.125, -1e12 - 0.25));
        assertEquals(new SnapshotVector(0.125, -0.25), local);
        assertEquals(new SnapshotVector(1e12 + 0.125, -1e12 - 0.25), frozen.toWorld(local));
        assertEquals(new SnapshotVector(10, -20), frozen.velocity());
        assertEquals(new SnapshotVector(1, -2), frozen.acceleration());
        assertEquals(SnapshotVector.ZERO, frame.capture().origin());
    }

    private static void assertVector(Vec2 actual, double x, double y) {
        assertEquals(x, actual.x);
        assertEquals(y, actual.y);
    }
}
