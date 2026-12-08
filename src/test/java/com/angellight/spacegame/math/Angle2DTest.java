package com.angellight.spacegame.math;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import org.junit.jupiter.api.Test;

/** Checks synchronized headings, rotation composition, inverse transforms, and numerical boundaries. */
class Angle2DTest {
    private static final double FULL_TURN = 2 * Math.PI;
    private static final double TOLERANCE = 1e-12;

    @Test
    void scalarConstructionAndSettingWrapPositiveAndNegativeTurns() {
        Angle2D reused = new Angle2D();
        assertAngle(reused, 0);
        double[][] cases = {
                { Math.PI / 2, Math.PI / 2 },
                { Math.PI, Math.PI },
                { -Math.PI / 2, 3 * Math.PI / 2 },
                { 3 * FULL_TURN + Math.PI / 3, Math.PI / 3 },
                { -2 * FULL_TURN - Math.PI / 3, 5 * Math.PI / 3 },
                { 4 * FULL_TURN, 0 },
                { -4 * FULL_TURN, 0 }
        };
        for (double[] testCase : cases) {
            assertAngle(new Angle2D(testCase[0]), testCase[1]);
            reused.setAngle(testCase[0]);
            assertAngle(reused, testCase[1]);
        }
    }

    @Test
    void headingChangesNormalizeCoefficientsAndInvalidatePreviouslyReadTheta() {
        Angle2D angle = new Angle2D(3, 4);
        assertAngle(angle, Math.atan2(4, 3));
        assertEquals(0.6, angle.getCos(), TOLERANCE);
        assertEquals(0.8, angle.getSin(), TOLERANCE);

        angle.setHeading(-4, 3);
        assertAngle(angle, Math.atan2(3, -4));
        angle.addHeading(0, -2);
        assertAngle(angle, Math.atan2(4, 3));
        angle.setAngle(3 * Math.PI / 2);
        assertAngle(angle, 3 * Math.PI / 2);
        angle.setHeading(1, 0);
        assertAngle(angle, 0);
    }

    @Test
    void coefficientCopyCompositionAndComponentTransformsReuseStoredRotation() {
        Angle2D first = new Angle2D(0.7);
        Angle2D second = new Angle2D(1.1);
        Angle2D composed = new Angle2D();
        composed.setHeading(first);
        assertEquals(first.getCos(), composed.getCos(), 0);
        assertEquals(first.getSin(), composed.getSin(), 0);
        composed.addHeading(second);
        assertDirection(composed, Math.cos(1.8), Math.sin(1.8), TOLERANCE);

        double x = -12.5;
        double y = 6.75;
        Vec2 rotated = first.rotate(new Vec2(x, y));
        assertEquals(rotated.x, first.rotateX(x, y), 0);
        assertEquals(rotated.y, first.rotateY(x, y), 0);
        Vec2 inverse = first.inverseRotate(rotated);
        assertEquals(inverse.x, first.inverseRotateX(rotated.x, rotated.y), 0);
        assertEquals(inverse.y, first.inverseRotateY(rotated.x, rotated.y), 0);
    }

    @Test
    void scalarAndHeadingAdditionComposeCounterclockwiseAcrossTheWrapBoundary() {
        Angle2D angle = new Angle2D(Math.PI / 6);
        angle.addAngle(Math.PI / 3);
        assertAngle(angle, Math.PI / 2);
        angle.addHeading(0, 1);
        assertAngle(angle, Math.PI);
        angle.addAngle(-5 * Math.PI / 2);
        assertAngle(angle, Math.PI / 2);
        angle.addHeading(0, -1);
        assertDirection(angle, 1, 0, TOLERANCE);
        angle.addAngle(-Math.PI / 2);
        assertAngle(angle, 3 * Math.PI / 2);
        angle.addAngle(Math.PI);
        assertAngle(angle, Math.PI / 2);
    }

    @Test
    void rotationsAndTheirInversesPreserveVectorLengthWithoutMutatingInput() {
        double[][] cases = {
                { 0, 3, 4 },
                { Math.PI / 2, -4, 3 },
                { Math.PI, -3, -4 },
                { -Math.PI / 2, 4, -3 }
        };
        for (double[] testCase : cases) {
            Angle2D angle = new Angle2D(testCase[0]);
            Vec2 original = new Vec2(3, 4);
            Vec2 rotated = angle.rotate(original);
            assertVector(rotated, testCase[1], testCase[2]);
            assertVector(angle.inverseRotate(rotated), 3, 4);
            assertVector(angle.rotate(angle.inverseRotate(original)), 3, 4);
            assertVector(original, 3, 4);
            assertEquals(5, VectorMath.length(rotated), TOLERANCE);
        }
        Angle2D arbitrary = new Angle2D(0.37);
        Vec2 vector = new Vec2(-12.5, 6.75);
        Vec2 restored = arbitrary.inverseRotate(arbitrary.rotate(vector));
        assertVector(restored, -12.5, 6.75);
        assertEquals(VectorMath.length(vector), VectorMath.length(arbitrary.rotate(vector)), TOLERANCE);
        assertAngle(arbitrary, 0.37);
    }

    @Test
    void repeatedSmallRotationsKeepAUnitHeadingAndReverseWithoutDrift() {
        Angle2D angle = new Angle2D();
        for (int i = 0; i < 10_000; i++) {
            angle.addAngle(0.001);
        }
        assertEquals(10 - FULL_TURN, angle.getTheta(), 1e-10);
        assertDirection(angle, Math.cos(10), Math.sin(10), 2e-12);
        for (int i = 0; i < 10_000; i++) {
            angle.addHeading(Math.cos(-0.001), Math.sin(-0.001));
        }
        assertDirection(angle, 1, 0, 2e-12);
        Vec2 restored = angle.inverseRotate(angle.rotate(new Vec2(3, 4)));
        // Allow accumulated roundoff after 20,000 compositions and two transforms.
        assertEquals(3, restored.x, 1e-11);
        assertEquals(4, restored.y, 1e-11);
    }

    @Test
    void invalidInputsAreRejectedWithoutChangingAnExistingRotation() {
        Angle2D angle = new Angle2D(Math.PI / 3);
        for (double invalid : new double[] { Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY }) {
            assertInvalidAngle(angle, invalid, false);
            assertAngle(angle, Math.PI / 3);
            assertInvalidAngle(angle, invalid, true);
            assertAngle(angle, Math.PI / 3);
        }
        double[][] invalidHeadings = {
                { 0, 0 }, { -0.0, 0 }, { Double.NaN, 1 }, { 1, Double.NaN },
                { Double.POSITIVE_INFINITY, 1 }, { 1, Double.POSITIVE_INFINITY },
                { Double.NEGATIVE_INFINITY, 0 }, { 0, Double.NEGATIVE_INFINITY }
        };
        for (double[] heading : invalidHeadings) {
            assertInvalidHeading(angle, heading[0], heading[1], false);
            assertAngle(angle, Math.PI / 3);
            assertInvalidHeading(angle, heading[0], heading[1], true);
            assertAngle(angle, Math.PI / 3);
        }
    }

    @Test
    void largeFiniteAnglesAgreeWhenSetOrAddedFromZero() {
        for (double radians : new double[] { 1e12, -1e12, 1e6, -1e6, Double.MAX_VALUE, -Double.MAX_VALUE }) {
            Angle2D set = new Angle2D(radians);
            Angle2D added = new Angle2D();
            added.addAngle(radians);
            assertEquals(set.getCos(), added.getCos(), TOLERANCE, "set/add cosine mismatch at " + radians);
            assertEquals(set.getSin(), added.getSin(), TOLERANCE, "set/add sine mismatch at " + radians);
        }
    }

    @Test
    void veryLargeFiniteHeadingComponentsNormalizeWithoutOverflow() {
        Angle2D angle = new Angle2D(Double.MAX_VALUE, Double.MAX_VALUE);
        double diagonal = 1 / Math.sqrt(2);
        assertDirection(angle, diagonal, diagonal, TOLERANCE);
        assertAngle(angle, Math.PI / 4);
    }

    @Test
    void verySmallFiniteHeadingComponentsNormalizeWithoutUnderflow() {
        Angle2D angle = new Angle2D(Double.MIN_VALUE, Double.MIN_VALUE);
        double diagonal = 1 / Math.sqrt(2);
        assertDirection(angle, diagonal, diagonal, TOLERANCE);
        assertAngle(angle, Math.PI / 4);
    }

    private static void assertAngle(Angle2D angle, double expectedTheta) {
        assertDirection(angle, Math.cos(expectedTheta), Math.sin(expectedTheta), TOLERANCE);
        // Compare orientations across the 0 / 2*pi boundary using circular distance.
        double difference = Math.abs(angle.getTheta() - expectedTheta);
        difference = Math.min(difference, FULL_TURN - difference);
        assertEquals(0, difference, TOLERANCE);
    }

    private static void assertDirection(Angle2D angle, double expectedCos, double expectedSin, double tolerance) {
        assertEquals(expectedCos, angle.getCos(), tolerance);
        assertEquals(expectedSin, angle.getSin(), tolerance);
        assertEquals(1, Math.hypot(angle.getCos(), angle.getSin()), tolerance);
        double theta = angle.getTheta();
        assertTrue(theta >= 0 && theta < FULL_TURN, "theta must be wrapped into [0, 2*pi)");
        assertEquals(Math.cos(theta), angle.getCos(), tolerance);
        assertEquals(Math.sin(theta), angle.getSin(), tolerance);
    }

    private static void assertVector(Vec2 actual, double x, double y) {
        assertEquals(x, actual.x, TOLERANCE);
        assertEquals(y, actual.y, TOLERANCE);
    }

    private static void assertInvalidAngle(Angle2D angle, double radians, boolean add) {
        try {
            if (add) {
                angle.addAngle(radians);
            }
            else {
                angle.setAngle(radians);
            }
            fail("Accepted non-finite angle: " + radians);
        } catch (IllegalArgumentException expected) {
            // Rejected input must leave the existing orientation intact.
        }
    }

    private static void assertInvalidHeading(Angle2D angle, double cos, double sin, boolean add) {
        try {
            if (add) {
                angle.addHeading(cos, sin);
            }
            else {
                angle.setHeading(cos, sin);
            }
            fail("Accepted invalid heading: " + cos + ", " + sin);
        } catch (IllegalArgumentException expected) {
            // Rejected input must leave the existing orientation intact.
        }
    }
}
