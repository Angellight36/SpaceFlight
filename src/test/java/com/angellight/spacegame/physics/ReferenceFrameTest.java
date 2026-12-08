package com.angellight.spacegame.physics;

import com.angellight.spacegame.IDGenerator;

import static org.junit.jupiter.api.Assertions.*;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import com.angellight.spacegame.math.Angle2D;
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
    void liveFrameFollowsPositionVelocityAndAccelerationWithRotatingAxes() {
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
        assertVectorClose(frame.getPos(observed), 180, -90, 1e-12);
        assertVectorClose(frame.getVel(observed), 23, -15, 1e-12);
        assertVectorClose(frame.getAccel(observed), 2, -2, 1e-12);
        reference.setPosition(30, 40);
        reference.setVelocity(8, 9);
        reference.setAcceleration(-2, -3);
        assertVectorClose(frame.getPos(observed), 160, -70, 1e-12);
        assertVectorClose(frame.getVel(observed), 21, -12, 1e-12);
        assertVectorClose(frame.getAccel(observed), 7, -5, 1e-12);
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

    @Test
    void nestedFramesComposeRotationAndTranslateBetweenSiblingsWithoutLargeCoordinateLoss() {
        PhysicalBody star = new PhysicalBody(TEST_IDS, 1000);
        star.setPosition(1e12, -2e12);
        star.setVelocity(100, -50);
        star.setAcceleration(2, 3);
        star.setHeading(new com.angellight.spacegame.math.Angle2D(Math.PI / 2));
        star.setAngularVelocity(0.25);
        star.setAngularAcceleration(0.04);

        PhysicalBody planet = new PhysicalBody(TEST_IDS, 100);
        planet.setReferenceFrame(star.getCoordinateFrame());
        planet.setLocalPosition(10, 0);
        planet.setLocalVelocity(0, 2);
        planet.setLocalAcceleration(0, 3);
        planet.setLocalHeading(0.3);
        planet.setLocalAngularVelocity(0.1);
        planet.setLocalAngularAcceleration(-0.02);

        PhysicalBody moon = new PhysicalBody(TEST_IDS, 1);
        moon.setReferenceFrame(planet.getCoordinateFrame());
        moon.setLocalPosition(2, -4);
        moon.setLocalVelocity(0.5, 1.25);
        moon.setLocalAcceleration(-0.25, 0.75);
        moon.setLocalHeading(-0.2);
        moon.setLocalAngularVelocity(-0.05);
        moon.setLocalAngularAcceleration(0.01);

        PhysicalBody sibling = new PhysicalBody(TEST_IDS, 10);
        sibling.setReferenceFrame(star.getCoordinateFrame());
        sibling.setLocalPosition(-20, 5);
        sibling.setLocalVelocity(0, 0);
        sibling.setLocalAcceleration(0, 0);
        sibling.setLocalHeading(-0.6);
        sibling.setLocalAngularVelocity(0);
        sibling.setLocalAngularAcceleration(0);

        Vec2 relativeMoonPosition = star.getCoordinateFrame().getPos(moon);
        Vec2 expectedPlanetOffset = new Vec2(2 * Math.cos(0.3) + 4 * Math.sin(0.3), 2 * Math.sin(0.3) - 4 * Math.cos(0.3));
        assertEquals(10 + expectedPlanetOffset.x, relativeMoonPosition.x, 1e-12);
        assertEquals(expectedPlanetOffset.y, relativeMoonPosition.y, 1e-12);

        ReferenceFrame moonFrame = moon.getCoordinateFrame();
        ReferenceFrame siblingFrame = sibling.getCoordinateFrame();
        Vec2 localPosition = new Vec2(0.125, -0.25);
        Vec2 siblingPosition = moonFrame.transformPositionTo(siblingFrame, localPosition);
        Vec2 roundTripPosition = siblingFrame.transformPositionTo(moonFrame, siblingPosition);
        assertEquals(localPosition.x, roundTripPosition.x, 1e-12);
        assertEquals(localPosition.y, roundTripPosition.y, 1e-12);

        Vec2 localVelocity = new Vec2(3.5, -2.25);
        Vec2 siblingVelocity = moonFrame.transformVelocityTo(siblingFrame, localPosition, localVelocity);
        Vec2 roundTripVelocity = siblingFrame.transformVelocityTo(moonFrame, siblingPosition, siblingVelocity);
        assertEquals(localVelocity.x, roundTripVelocity.x, 1e-10);
        assertEquals(localVelocity.y, roundTripVelocity.y, 1e-10);

        Vec2 localAcceleration = new Vec2(0.75, 1.5);
        Vec2 siblingAcceleration = moonFrame.transformAccelerationTo(siblingFrame, localPosition, localVelocity, localAcceleration);
        Vec2 roundTripAcceleration = siblingFrame.transformAccelerationTo(moonFrame, siblingPosition, siblingVelocity, siblingAcceleration);
        assertEquals(localAcceleration.x, roundTripAcceleration.x, 1e-9);
        assertEquals(localAcceleration.y, roundTripAcceleration.y, 1e-9);
        assertEquals(0.9, moonFrame.transformOrientationTo(siblingFrame, 0.2), 1e-12);
        assertEquals(0.35, moonFrame.transformAngularVelocityTo(siblingFrame, 0.3), 1e-12);
        assertEquals(-0.41, moonFrame.transformAngularAccelerationTo(siblingFrame, -0.4), 1e-12);
    }

    @Test
    void bodyHeadingsConvertBetweenNestedFramesByComposingStoredCoefficients() {
        PhysicalBody root = new PhysicalBody(TEST_IDS, 1000);
        Angle2D rootHeading = new Angle2D(0.71);
        root.setHeading(rootHeading);

        PhysicalBody parent = new PhysicalBody(TEST_IDS, 100);
        parent.setReferenceFrame(root.getCoordinateFrame());
        parent.setLocalHeading(0.31);

        PhysicalBody child = new PhysicalBody(TEST_IDS, 1);
        child.setReferenceFrame(parent.getCoordinateFrame());
        child.setLocalHeading(0.2);

        Angle2D parentWorldHeading = new Angle2D(rootHeading.getCos(), rootHeading.getSin());
        parentWorldHeading.addHeading(parent.getLocalHeadingRef());
        Angle2D expectedWorldHeading = new Angle2D(parentWorldHeading.getCos(), parentWorldHeading.getSin());
        expectedWorldHeading.addHeading(child.getLocalHeadingRef());
        Angle2D actualWorldHeading = child.getHeading();
        assertEquals(expectedWorldHeading.getCos(), actualWorldHeading.getCos(), 1e-15);
        assertEquals(expectedWorldHeading.getSin(), actualWorldHeading.getSin(), 1e-15);

        Angle2D desiredWorldHeading = new Angle2D(2.3);
        Angle2D expectedLocalHeading = new Angle2D(desiredWorldHeading.getCos(), desiredWorldHeading.getSin());
        expectedLocalHeading.addHeading(parentWorldHeading.getCos(), -parentWorldHeading.getSin());
        child.setHeading(desiredWorldHeading);
        assertEquals(expectedLocalHeading.getCos(), child.getLocalHeadingRef().getCos(), 1e-15);
        assertEquals(expectedLocalHeading.getSin(), child.getLocalHeadingRef().getSin(), 1e-15);
        assertEquals(desiredWorldHeading.getCos(), child.getHeading().getCos(), 1e-15);
        assertEquals(desiredWorldHeading.getSin(), child.getHeading().getSin(), 1e-15);
    }

    @Test
    void scalarFrameOrientationsPreserveAccumulatedRadiansAtApiBoundaries() {
        PhysicalBody root = new PhysicalBody(TEST_IDS, 1000);
        root.setHeading(new Angle2D(4.2));

        PhysicalBody child = new PhysicalBody(TEST_IDS, 1);
        child.setReferenceFrame(root.getCoordinateFrame());
        child.setLocalHeading(4.5);

        assertEquals(8.7, child.getCoordinateFrame().getUniverseOrientation(), 1e-12);
        assertEquals(-8.7, ReferenceFrame.universe().transformOrientationTo(child.getCoordinateFrame(), 0), 1e-12);
        assertEquals(-4.5, child.getCoordinateFrame().getOrientation(root), 1e-12);
    }

    @Test
    void rotatingFrameAccelerationIncludesCoriolisCentrifugalAndEulerTerms() {
        PhysicalBody parent = new PhysicalBody(TEST_IDS, 1000);
        parent.setAngularVelocity(0.25);
        parent.setAngularAcceleration(0.1);
        PhysicalBody child = new PhysicalBody(TEST_IDS, 1);
        child.setReferenceFrame(parent.getCoordinateFrame());
        child.setLocalPosition(10, 0);
        child.setLocalVelocity(0, 2);
        child.setLocalAcceleration(0, 0);

        assertVectorClose(child.getAcceleration(), -1.625, 1, 1e-12);
        assertVectorClose(parent.getCoordinateFrame().getAccel(child), 0, 0, 1e-12);
    }

    @Test
    void reassignmentBetweenLargeSharedAncestorFramesPreservesInertialStateAndInvalidatesPathCache() {
        PhysicalBody root = new PhysicalBody(TEST_IDS, 1000);
        root.setPosition(1e12, 1e12);
        root.setHeading(new com.angellight.spacegame.math.Angle2D(0.7));
        root.setVelocity(80, -120);
        root.setAcceleration(0.3, -0.4);
        root.setAngularVelocity(0.12);
        root.setAngularAcceleration(-0.03);

        PhysicalBody firstFrame = new PhysicalBody(TEST_IDS, 100);
        firstFrame.setReferenceFrame(root.getCoordinateFrame());
        firstFrame.setLocalPosition(100, 50);
        firstFrame.setLocalHeading(0.4);
        firstFrame.setLocalVelocity(2, -3);
        firstFrame.setLocalAcceleration(0.1, 0.2);
        firstFrame.setLocalAngularVelocity(0.05);
        firstFrame.setLocalAngularAcceleration(0.01);

        PhysicalBody secondFrame = new PhysicalBody(TEST_IDS, 100);
        secondFrame.setReferenceFrame(root.getCoordinateFrame());
        secondFrame.setLocalPosition(-250, 700);
        secondFrame.setLocalHeading(-0.9);
        secondFrame.setLocalVelocity(-4, 1);
        secondFrame.setLocalAcceleration(-0.2, 0.3);
        secondFrame.setLocalAngularVelocity(-0.02);
        secondFrame.setLocalAngularAcceleration(0.05);

        PhysicalBody body = new PhysicalBody(TEST_IDS, 1);
        body.setReferenceFrame(firstFrame.getCoordinateFrame());
        body.setLocalPosition(0.125, -0.25);
        body.setLocalVelocity(3, 4);
        body.setLocalAcceleration(-1, 2);
        body.setLocalHeading(0.15);
        body.setLocalAngularVelocity(0.07);
        body.setLocalAngularAcceleration(-0.08);
        Vec2 worldPosition = body.getPosition();
        Vec2 worldVelocity = body.getVelocity();
        Vec2 worldAcceleration = body.getAcceleration();
        double worldHeading = body.getHeading().getTheta();
        double worldAngularVelocity = body.getAngularVelocity();
        double worldAngularAcceleration = body.getAngularAcceleration();

        assertVectorClose(firstFrame.getCoordinateFrame().getPos(body), 0.125, -0.25, 1e-12);
        body.setReferenceFrame(secondFrame.getCoordinateFrame());
        assertSame(secondFrame.getCoordinateFrame(), body.getReferenceFrame());
        assertVectorClose(body.getPosition(), worldPosition.x, worldPosition.y, 1e-4);
        assertVectorClose(body.getVelocity(), worldVelocity.x, worldVelocity.y, 1e-10);
        assertVectorClose(body.getAcceleration(), worldAcceleration.x, worldAcceleration.y, 1e-9);
        assertEquals(worldHeading, body.getHeading().getTheta(), 1e-12);
        assertEquals(worldAngularVelocity, body.getAngularVelocity(), 1e-12);
        assertEquals(worldAngularAcceleration, body.getAngularAcceleration(), 1e-12);
        assertEquals(ReferenceFrame.universe().getPos(body).x, body.getPosition().x, 1e-4);
    }

    @Test
    void concurrentFrameReadsKeepReusableTransformScratchIsolatedPerThread() throws InterruptedException {
        PhysicalBody firstRoot = new PhysicalBody(TEST_IDS, 1000);
        PhysicalBody firstBody = new PhysicalBody(TEST_IDS, 1);
        firstBody.setReferenceFrame(firstRoot.getCoordinateFrame());
        firstBody.setLocalPosition(3, 4);
        firstBody.setLocalVelocity(5, -6);
        firstBody.setLocalAcceleration(0.7, 0.8);

        PhysicalBody secondRoot = new PhysicalBody(TEST_IDS, 1000);
        PhysicalBody secondParent = new PhysicalBody(TEST_IDS, 10);
        secondParent.setReferenceFrame(secondRoot.getCoordinateFrame());
        secondParent.setLocalPosition(10, 20);
        secondParent.setLocalVelocity(2, 3);
        secondParent.setLocalAcceleration(1, -1);
        PhysicalBody secondBody = new PhysicalBody(TEST_IDS, 1);
        secondBody.setReferenceFrame(secondParent.getCoordinateFrame());
        secondBody.setLocalPosition(-2, 5);
        secondBody.setLocalVelocity(4, -1);
        secondBody.setLocalAcceleration(3, 2);

        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Thread firstReader = new Thread(new FrameReader(firstRoot.getCoordinateFrame(), firstBody, 3, 4, 5, -6, 0.7, 0.8, ready, start, failure));
        Thread secondReader = new Thread(new FrameReader(secondRoot.getCoordinateFrame(), secondBody, 8, 25, 6, 2, 4, 1, ready, start, failure));
        firstReader.start();
        secondReader.start();
        assertTrue(ready.await(5, TimeUnit.SECONDS));
        start.countDown();
        firstReader.join(10000);
        secondReader.join(10000);
        assertFalse(firstReader.isAlive());
        assertFalse(secondReader.isAlive());
        assertNull(failure.get());
    }

    private static final class FrameReader implements Runnable {
        private final ReferenceFrame frame;
        private final PhysicalBody body;
        private final double positionX;
        private final double positionY;
        private final double velocityX;
        private final double velocityY;
        private final double accelerationX;
        private final double accelerationY;
        private final CountDownLatch ready;
        private final CountDownLatch start;
        private final AtomicReference<Throwable> failure;

        private FrameReader(ReferenceFrame frame, PhysicalBody body, double positionX, double positionY, double velocityX, double velocityY, double accelerationX, double accelerationY, CountDownLatch ready, CountDownLatch start, AtomicReference<Throwable> failure) {
            this.frame = frame;
            this.body = body;
            this.positionX = positionX;
            this.positionY = positionY;
            this.velocityX = velocityX;
            this.velocityY = velocityY;
            this.accelerationX = accelerationX;
            this.accelerationY = accelerationY;
            this.ready = ready;
            this.start = start;
            this.failure = failure;
        }

        @Override
        public void run() {
            ready.countDown();
            try {
                start.await();
                for (int iteration = 0; iteration < 3000; iteration++) {
                    assertClose(frame.getPos(body), positionX, positionY);
                    assertClose(frame.getVel(body), velocityX, velocityY);
                    assertClose(frame.getAccel(body), accelerationX, accelerationY);
                }
            } catch (Throwable problem) {
                failure.compareAndSet(null, problem);
            }
        }

        private static void assertClose(Vec2 actual, double x, double y) {
            if (Math.abs(actual.x - x) > 1e-10 || Math.abs(actual.y - y) > 1e-10) {
                throw new AssertionError("Unexpected concurrent frame transform: " + actual);
            }
        }
    }

    private static void assertVector(Vec2 actual, double x, double y) {
        assertEquals(x, actual.x);
        assertEquals(y, actual.y);
    }

    private static void assertVectorClose(Vec2 actual, double x, double y, double tolerance) {
        assertEquals(x, actual.x, tolerance);
        assertEquals(y, actual.y, tolerance);
    }
}
