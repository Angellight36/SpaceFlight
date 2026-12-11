package com.angellight.spacegame.client.render;

import static org.junit.jupiter.api.Assertions.*;
import java.awt.geom.Rectangle2D;
import org.junit.jupiter.api.Test;
import com.angellight.spacegame.orbit.OrbitalCalculator;
import com.angellight.spacegame.orbit.OrbitPrediction;
import com.angellight.spacegame.snapshot.SnapshotVector;

class OrbitGeometryTest {
    @Test
    void circularSurfaceArcsStayAccurateAtExtremeZoomAndAstronomicalCoordinates() {
        double radius = 500000.5;
        for (double world : new double[] {0, 1e12, -1e12}) {
            for (double angle : new double[] {0, 0.3, 0.7, 1.2, 2.8, 4.3, 5.9}) {
                for (double scale : new double[] {4e-6, 0.025, 64, 276, 1000}) {
                    double rx = radius * Math.cos(angle);
                    double ry = radius * Math.sin(angle);
                    double cameraX = world + rx;
                    double cameraY = -world + ry;
                    SnapshotVector relative = new SnapshotVector(cameraX - world, cameraY + world);
                    double length = relative.length();
                    double speed = Math.sqrt(1e10 / length);
                    OrbitPrediction orbit = OrbitalCalculator.calculate(relative, new SnapshotVector(-relative.y() / length * speed, relative.x() / length * speed), 1e10, radius - 1);
                    SnapshotVector focus = new SnapshotVector(world - cameraX, -world - cameraY);
                    Rectangle2D bounds = viewport(scale);
                    OrbitGeometry.Geometry geometry = OrbitGeometry.build(orbit, focus, bounds, scale);
                    assertFalse(geometry.segments().isEmpty(), "Missing arc at " + angle + "/" + scale + "/" + world);
                    assertFalse(geometry.limited());
                    assertTrue(geometry.segments().size() <= OrbitGeometry.MAX_SEGMENTS);
                    for (OrbitGeometry.Segment line : geometry.segments()) {
                        assertInside(line, bounds);
                        double x = (line.start().x() + line.end().x()) / 2 - focus.x();
                        double y = (line.start().y() + line.end().y()) / 2 - focus.y();
                        assertTrue(Math.abs(Math.hypot(x, y) - length) * scale <= 0.25, "Screen error at " + scale);
                    }
                    if (scale >= 64) {
                        assertTrue(geometry.segments().size() < 30, "Only visible circumference should be generated");
                    }
                }
            }
        }
    }

    @Test
    void ordinaryEllipsesRefineDynamicallyAndSkipOffscreenOrEnclosingCurves() {
        OrbitPrediction ellipse = OrbitalCalculator.calculate(new SnapshotVector(10, 0), new SnapshotVector(0, Math.sqrt(15)), 100, 1);
        OrbitGeometry.Geometry low = OrbitGeometry.build(ellipse, SnapshotVector.ZERO, new Rectangle2D.Double(-50, -50, 100, 100), 1);
        OrbitGeometry.Geometry high = OrbitGeometry.build(ellipse, SnapshotVector.ZERO, new Rectangle2D.Double(-50, -50, 100, 100), 100);
        assertFalse(low.segments().isEmpty());
        assertTrue(high.segments().size() > low.segments().size());
        assertFalse(high.limited());
        assertTrue(OrbitGeometry.build(ellipse, new SnapshotVector(1e8, 0), viewport(1), 1).segments().isEmpty());
        assertTrue(OrbitGeometry.build(ellipse, SnapshotVector.ZERO, new Rectangle2D.Double(-1, -1, 2, 2), 1).segments().isEmpty());
    }

    @Test
    void escapeGeometryUsesOnlyFutureBranchAndStaysFiniteAndClipped() {
        for (double speed : new double[] {Math.sqrt(20), 5, -Math.sqrt(20), -5}) {
            OrbitPrediction orbit = OrbitalCalculator.calculate(new SnapshotVector(10, 0), new SnapshotVector(0, speed), 100, 1);
            for (double scale : new double[] {0.001, 1, 100}) {
                Rectangle2D bounds = viewport(scale);
                OrbitGeometry.Geometry geometry = OrbitGeometry.build(orbit, new SnapshotVector(-10, 0), bounds, scale);
                assertFalse(geometry.segments().isEmpty(), "Missing escape at " + speed + "/" + scale);
                assertFalse(geometry.limited());
                assertTrue(geometry.segments().size() <= OrbitGeometry.MAX_SEGMENTS);
                for (OrbitGeometry.Segment segment : geometry.segments()) {
                    assertInside(segment, bounds);
                    assertTrue(segment.start().y() * speed >= -1e-8, "Must not draw past inbound branch");
                    assertTrue(segment.end().y() * speed >= -1e-8);
                }
            }
        }
    }

    @Test
    void workBudgetBoundsExtremeCurvatureWithoutEmittingInaccurateChords() {
        double radius = 1e6;
        OrbitPrediction orbit = OrbitalCalculator.calculate(new SnapshotVector(radius, 0), new SnapshotVector(0, 1), radius, 1);
        Rectangle2D bounds = new Rectangle2D.Double(-2e6, -2e6, 4e6, 4e6);
        OrbitGeometry.Geometry geometry = OrbitGeometry.build(orbit, SnapshotVector.ZERO, bounds, 1e6);
        assertTrue(geometry.limited());
        assertTrue(geometry.segments().size() <= OrbitGeometry.MAX_SEGMENTS);
        for (OrbitGeometry.Segment line : geometry.segments()) {
            double x = (line.start().x() + line.end().x()) / 2;
            double y = (line.start().y() + line.end().y()) / 2;
            assertTrue(Math.abs(Math.hypot(x, y) - radius) * 1e6 <= 0.25);
        }
    }

    @Test
    void eccentricConicsRemainVisibleFromPeriapsisToApoapsisAtCloseZoom() {
        double p = 1e6;
        double eccentricity = 0.8;
        for (double anomaly : new double[] {0, 0.3, 1.5, 2.9, Math.PI, 4.7, 6}) {
            for (double orientation : new double[] {0, 0.9, 3}) {
                double radius = p / (1 + eccentricity * Math.cos(anomaly));
                double cos = Math.cos(anomaly + orientation);
                double sin = Math.sin(anomaly + orientation);
                SnapshotVector position = new SnapshotVector(radius * cos, radius * sin);
                double vx = -Math.sin(anomaly);
                double vy = eccentricity + Math.cos(anomaly);
                SnapshotVector velocity = new SnapshotVector(vx * Math.cos(orientation) - vy * Math.sin(orientation), vx * Math.sin(orientation) + vy * Math.cos(orientation));
                OrbitPrediction orbit = OrbitalCalculator.calculate(position, velocity, p, 1);
                SnapshotVector focus = new SnapshotVector(-position.x(), -position.y());
                OrbitGeometry.Geometry geometry = OrbitGeometry.build(orbit, focus, viewport(1000), 1000);
                assertFalse(geometry.segments().isEmpty(), "Missing eccentric arc " + anomaly + "/" + orientation);
                assertFalse(geometry.limited());
                double nearest = Double.POSITIVE_INFINITY;
                for (OrbitGeometry.Segment line : geometry.segments()) {
                    assertInside(line, viewport(1000));
                    nearest = Math.min(nearest, new java.awt.geom.Line2D.Double(line.start().x(), line.start().y(), line.end().x(), line.end().y()).ptSegDist(0, 0));
                }
                assertTrue(nearest * 1000 <= 0.25, "Current state must lie on the visible conic");
            }
        }
    }

    @Test
    void radialAndInertialPredictionsAreClippedWithoutConicSingularities() {
        Rectangle2D bounds = new Rectangle2D.Double(-20, -20, 40, 40);
        OrbitPrediction radial = OrbitalCalculator.calculate(new SnapshotVector(10, 0), SnapshotVector.ZERO, 100, 1);
        OrbitGeometry.Geometry falling = OrbitGeometry.build(radial, SnapshotVector.ZERO, bounds, 1);
        assertEquals(1, falling.segments().size());
        assertEquals(SnapshotVector.ZERO, falling.segments().get(0).start());
        assertEquals(new SnapshotVector(10, 0), falling.segments().get(0).end());
        OrbitPrediction inertial = OrbitalCalculator.calculate(new SnapshotVector(10, 0), new SnapshotVector(1, 0), 0, 1);
        OrbitGeometry.Geometry straight = OrbitGeometry.build(inertial, SnapshotVector.ZERO, bounds, 1);
        assertEquals(new SnapshotVector(10, 0), straight.segments().get(0).start());
        assertEquals(new SnapshotVector(20, 0), straight.segments().get(0).end());
        OrbitPrediction singular = OrbitalCalculator.calculate(SnapshotVector.ZERO, SnapshotVector.ZERO, 100, 1);
        assertTrue(OrbitGeometry.build(singular, SnapshotVector.ZERO, bounds, 1).segments().isEmpty());
    }

    private static Rectangle2D viewport(double scale) {
        return new Rectangle2D.Double(-400 / scale, -300 / scale, 800 / scale, 600 / scale);
    }

    private static void assertInside(OrbitGeometry.Segment segment, Rectangle2D bounds) {
        for (SnapshotVector point : new SnapshotVector[] {segment.start(), segment.end()}) {
            assertTrue(point.isFinite());
            assertTrue(point.x() >= bounds.getMinX() - 1e-8 && point.x() <= bounds.getMaxX() + 1e-8);
            assertTrue(point.y() >= bounds.getMinY() - 1e-8 && point.y() <= bounds.getMaxY() + 1e-8);
        }
    }
}
