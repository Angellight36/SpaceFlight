package com.angellight.spacegame.physics;

// TODO [DAMAGE-REWORK] Review this code when reworking damage and collision results.

import java.util.List;

import com.angellight.spacegame.geometry.Circle;
import com.angellight.spacegame.geometry.ConvexPolygon;
import com.angellight.spacegame.geometry.Geometry;
import com.angellight.spacegame.geometry.OrientedBox;
import com.angellight.spacegame.geometry.Point;

/** Finds signed separation and supporting features of two convex shapes in a shared relative frame. */
public final class ConvexContact {
    private ConvexContact() { }

    /**
     * Returns the signed gap along the separating axis, from shapes placed in a common frame.
     *
     * @param first first convex proxy in its local coordinates
     * @param angleA first proxy's orientation in the common frame, in radians
     * @param xA x coordinate of the first proxy's origin in meters
     * @param yA y coordinate of the first proxy's origin in meters
     * @param second second convex proxy in its local coordinates
     * @param angleB second proxy's orientation in the common frame, in radians
     * @param xB x coordinate of the second proxy's origin in meters
     * @param yB y coordinate of the second proxy's origin in meters
     * @return signed gap in meters, negative for overlap and positive for separation
     */
    public static double separation(Geometry first, double angleA, double xA, double yA, Geometry second, double angleB, double xB, double yB) {
        return -find(first, angleA, xA, yA, second, angleB, xB, yB).depth();
    }

    /**
     * Finds the best separating axis and contact features for two posed convex shapes in the same
     * coordinate frame. The returned normal points from the first shape toward the second.
     */
    static Hit find(Geometry first, double angleA, double xA, double yA, Geometry second, double angleB, double xB, double yB) {
        Shape a = new Shape(first, angleA, xA, yA);
        Shape b = new Shape(second, angleB, xB, yB);
        Axis best = new Axis(a, b);
        best.edges(a);
        best.edges(b);
        if (a.vertices == null) {
            best.vertex(a, b);
        }
        if (b.vertices == null) {
            best.vertex(b, a);
        }
        if (a.vertices == null && b.vertices == null) {
            best.test(xB - xA, yB - yA);
        }

        double tx = -best.ny;
        double ty = best.nx;
        Range firstFace = a.face(best.nx, best.ny, best.planeA);
        Range secondFace = b.face(-best.nx, -best.ny, -best.planeB);
        double overlapStart = Math.max(firstFace.min, -secondFace.max);
        double overlapEnd = Math.min(firstFace.max, -secondFace.min);
        double tangent = 0.5 * (overlapStart + overlapEnd);
        if (overlapStart > overlapEnd) {
            // The normal rotates with the reference face. Use the opposing support
            // feature to project the contact onto that face in an existing overlap.
            if (best.reference == a) {
                tangent = -0.5 * (secondFace.min + secondFace.max);
            }
            else if (best.reference == b) {
                tangent = 0.5 * (firstFace.min + firstFace.max);
            }
        }
        return new Hit(best.depth, best.nx, best.ny, best.planeA, best.planeB, tangent * tx, tangent * ty);
    }

    /** The support planes use the A-to-B normal; the tangent point is shared by both features. */
    record Hit(double depth, double nx, double ny, double planeA, double planeB, double tangentX, double tangentY) { }

    private record Range(double min, double max) { }

    private static final class Axis {
        private final Shape a;
        private final Shape b;
        private double depth = Double.POSITIVE_INFINITY;
        private double nx;
        private double ny;
        private double planeA;
        private double planeB;
        private Shape reference;

        Axis(Shape a, Shape b) {
            this.a = a;
            this.b = b;
        }

        void edges(Shape shape) {
            if (shape.vertices == null) {
                return;
            }
            double[] points = shape.vertices;
            for (int i = 0; i < points.length; i += 2) {
                int next = (i + 2) % points.length;
                test(points[i + 1] - points[next + 1], points[next] - points[i], shape);
            }
        }

        void vertex(Shape circle, Shape polygon) {
            if (polygon.vertices == null) {
                return;
            }
            double best = Double.POSITIVE_INFINITY;
            double x = 0;
            double y = 0;
            for (int i = 0; i < polygon.vertices.length; i += 2) {
                double dx = polygon.vertices[i] - circle.x;
                double dy = polygon.vertices[i + 1] - circle.y;
                double distance = Math.hypot(dx, dy);
                if (distance < best) {
                    best = distance;
                    x = dx;
                    y = dy;
                }
            }
            if (best > 0) {
                test(x, y, null);
            }
        }

        void test(double x, double y) {
            test(x, y, null);
        }

        void test(double x, double y, Shape reference) {
            double length = Math.hypot(x, y);
            double ux = length == 0 ? 1 : x / length;
            double uy = length == 0 ? 0 : y / length;
            Range ra = a.project(ux, uy);
            Range rb = b.project(ux, uy);
            double positive = ra.max - rb.min;
            double negative = rb.max - ra.min;
            double overlap = Math.min(positive, negative);
            if (overlap >= depth) {
                return;
            }
            depth = overlap;
            this.reference = reference;
            if (positive <= negative) {
                nx = ux;
                ny = uy;
                planeA = ra.max;
                planeB = rb.min;
            } else {
                nx = -ux;
                ny = -uy;
                planeA = -ra.min;
                planeB = -rb.max;
            }
        }
    }

    private static final class Shape {
        private final double x;
        private final double y;
        private final double radius;
        private final double[] vertices;

        Shape(Geometry geometry, double angle, double x, double y) {
            this.x = x;
            this.y = y;
            if (geometry instanceof Circle circle) {
                radius = circle.radius();
                vertices = null;
                return;
            }
            List<Point> points;
            if (geometry instanceof ConvexPolygon polygon) {
                points = polygon.vertices();
            }
            else if (geometry instanceof OrientedBox box) {
                points = box.vertices();
            }
            else {
                throw new IllegalArgumentException("Collision requires a convex proxy");
            }
            radius = geometry.boundingRadius();
            vertices = new double[points.size() * 2];
            double c = Math.cos(angle);
            double s = Math.sin(angle);
            int i = 0;
            for (Point p : points) {
                vertices[i++] = x + c * p.x() - s * p.y();
                vertices[i++] = y + s * p.x() + c * p.y();
            }
        }

        Range project(double nx, double ny) {
            if (vertices == null) {
                double center = nx * x + ny * y;
                return new Range(center - radius, center + radius);
            }
            double min = Double.POSITIVE_INFINITY;
            double max = Double.NEGATIVE_INFINITY;
            for (int i = 0; i < vertices.length; i += 2) {
                double projection = nx * vertices[i] + ny * vertices[i + 1];
                min = Math.min(min, projection);
                max = Math.max(max, projection);
            }
            return new Range(min, max);
        }

        Range face(double nx, double ny, double support) {
            double center = -ny * x + nx * y;
            if (vertices == null) {
                return new Range(center, center);
            }
            double min = Double.POSITIVE_INFINITY;
            double max = Double.NEGATIVE_INFINITY;
            double tolerance = Math.max(16 * Math.ulp(support), 1e-8 * radius);
            for (int i = 0; i < vertices.length; i += 2) {
                if (nx * vertices[i] + ny * vertices[i + 1] < support - tolerance) {
                    continue;
                }
                double tangent = -ny * vertices[i] + nx * vertices[i + 1];
                min = Math.min(min, tangent);
                max = Math.max(max, tangent);
            }
            return new Range(min, max);
        }
    }
}
