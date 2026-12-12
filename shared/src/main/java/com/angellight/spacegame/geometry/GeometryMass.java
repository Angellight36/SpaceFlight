package com.angellight.spacegame.geometry;

import java.util.ArrayList;
import java.util.List;

/** Integrates the exterior boundary of a union of exact disks and convex polygons. */
final class GeometryMass {
    private static final double TURN = 2 * Math.PI;
    // Positive half of the eight-point Gauss rule.
    private static final double[] NODES = {0.1834346424956498, 0.5255324099163290, 0.7966664774136267, 0.9602898564975363};
    private static final double[] WEIGHTS = {0.3626837833783620, 0.3137066458778873, 0.2223810344533745, 0.1012285362903763};

    private GeometryMass() { }

    /**
     * Integrates area, centroid and unit polar inertia over the union boundary, then scales
     * the inertia to the supplied mass. All dimensions are expressed in geometry units.
     */
    static GeometryMassProperties measure(Geometry geometry, double mass) {
        GeometryMassProperties.validateMass(mass);
        // Center the integration coordinates near the occupied region.
        double x = 0.5 * geometry.support(1, 0) - 0.5 * geometry.support(-1, 0);
        double y = 0.5 * geometry.support(0, 1) - 0.5 * geometry.support(0, -1);
        List<Region> regions = new ArrayList<>();
        flatten(geometry, -x, -y, 0, regions);
        Integral sum = new Integral();
        for (int i = 0; i < regions.size(); i++) {
            for (Boundary boundary : regions.get(i).boundary()) {
                List<Double> cuts = new ArrayList<>();
                cuts.add(0d);
                cuts.add(1d);
                for (int j = 0; j < regions.size(); j++) {
                    if (i == j) {
                        continue;
                    }
                    for (Boundary other : regions.get(j).boundary()) boundary.intersect(other, cuts);
                }
                cuts.sort(null);
                double start = 0;
                for (double end : cuts) {
                    if (end - start <= 8 * Math.ulp(1d)) {
                        continue;
                    }
                    if (exposed(boundary, (start + end) * 0.5, regions, i)) {
                        integrate(boundary, start, end, sum);
                    }
                    start = end;
                }
            }
        }
        double cx = sum.firstX / sum.area;
        double cy = sum.firstY / sum.area;
        double unitInertia = sum.polar / sum.area - cx * cx - cy * cy;
        return new GeometryMassProperties(sum.area, new Point(x + cx, y + cy), mass * unitInertia);
    }

    /** Converts supported compound shapes into transformed disk or polygon regions. */
    private static void flatten(Geometry geometry, double x, double y, double angle, List<Region> result) {
        if (geometry instanceof Circle circle) {
            result.add(new Disk(new Arc(x, y, circle.radius())));
        } else if (geometry instanceof CompoundGeometry compound) {
            for (var part : compound.parts()) {
                Point origin = place(new Point(part.x(), part.y()), x, y, angle);
                flatten(part.geometry(), origin.x(), origin.y(), angle + part.angle(), result);
            }
        } else if (geometry instanceof ConvexPolygon polygon) {
            addPolygon(polygon.vertices(), x, y, angle, result);
        } else if (geometry instanceof OrientedBox box) {
            addPolygon(box.vertices(), x, y, angle, result);
        } else {
            throw new UnsupportedOperationException("Uniform-density mass properties are not implemented for " + geometry.getClass().getName());
        }
    }

    private static void addPolygon(List<Point> vertices, double x, double y, double angle, List<Region> result) {
        List<Edge> edges = new ArrayList<>();
        Point a = place(vertices.get(vertices.size() - 1), x, y, angle);
        for (Point vertex : vertices) {
            Point b = place(vertex, x, y, angle);
            edges.add(new Edge(a, b.x() - a.x(), b.y() - a.y()));
            a = b;
        }
        result.add(new Polygon(edges));
    }

    /** Applies a local rotation and translation while flattening compound geometry. */
    private static Point place(Point point, double x, double y, double angle) {
        double cos = Math.cos(angle);
        double sin = Math.sin(angle);
        return new Point(x + cos * point.x() - sin * point.y(), y + sin * point.x() + cos * point.y());
    }

    /**
     * Tests whether a boundary sample belongs to the exterior of the union rather than an
     * overlapped interior or a duplicate coincident edge.
     */
    private static boolean exposed(Boundary boundary, double t, List<Region> regions, int source) {
        Sample sample = boundary.sample(t);
        double length = Math.hypot(sample.dx, sample.dy);
        double nx = sample.dy / length;
        double ny = -sample.dx / length;
        for (int j = 0; j < regions.size(); j++) {
            if (j == source) {
                continue;
            }
            Region other = regions.get(j);
            double tolerance = 32 * Math.ulp(Math.max(other.scale(), Math.max(Math.abs(sample.x), Math.abs(sample.y))));
            Side side = other.side(sample.x, sample.y);
            if (side.depth > tolerance) {
                return false;
            }
            if (side.depth < -tolerance) {
                continue;
            }
            double alignment = nx * side.nx + ny * side.ny;
            // Opposite faces partition interior. Identical exterior faces count once.
            if (alignment < -0.5 || (alignment > 0.5 && j < source)) {
                return false;
            }
        }
        return true;
    }

    /** Adds Green-theorem area moments over one exposed boundary interval by Gaussian quadrature. */
    private static void integrate(Boundary boundary, double start, double end, Integral sum) {
        // Line integrands are polynomials. Short arc segments maintain precision
        // when integrating the cubic coordinate terms over circular boundaries.
        int segments = boundary instanceof Arc ? (int) Math.ceil(8 * (end - start)) : 1;
        for (int i = 0; i < segments; i++) {
            double half = (end - start) / (2 * segments);
            double center = start + (2 * i + 1) * half;
            for (int n = 0; n < NODES.length; n++) {
                sum.add(boundary.sample(center - half * NODES[n]), half * WEIGHTS[n]);
                sum.add(boundary.sample(center + half * NODES[n]), half * WEIGHTS[n]);
            }
        }
    }

    /** Returns the signed 2D cross product used by boundary moment integration. */
    private static double cross(double ax, double ay, double bx, double by) {
        return ax * by - ay * bx;
    }

    /** Adds only interior boundary parameters, leaving the segment endpoints unique. */
    private static void cut(List<Double> cuts, double fraction) {
        if (fraction > 0 && fraction < 1) {
            cuts.add(fraction);
        }
    }

    /** Boundary position and derivative used by the Green-theorem integrands. */
    private record Sample(double x, double y, double dx, double dy) { }

    /** Signed interior depth and outward normal for one region at a sampled point. */
    private record Side(double depth, double nx, double ny) { }

    /** Common boundary and signed-side operations for a disk or convex polygon region. */
    private interface Region {
        List<? extends Boundary> boundary();
        Side side(double x, double y);
        double scale();
    }

    /** A circular region represented by its analytic arc boundary. */
    private record Disk(Arc arc) implements Region {
        @Override public List<Arc> boundary() { return List.of(arc); }

        @Override
        public Side side(double x, double y) {
            double dx = x - arc.x;
            double dy = y - arc.y;
            double distance = Math.hypot(dx, dy);
            if (distance == 0) {
                return new Side(arc.radius, 1, 0);
            }
            return new Side(arc.radius - distance, dx / distance, dy / distance);
        }

        @Override public double scale() { return arc.radius; }
    }

    /** A convex polygon region whose signed depth is the minimum oriented edge distance. */
    private record Polygon(List<Edge> boundary) implements Region {
        @Override
        public Side side(double x, double y) {
            double depth = Double.POSITIVE_INFINITY;
            double nx = 0;
            double ny = 0;
            for (Edge edge : boundary) {
                double length = edge.length();
                double candidate = cross(edge.dx, edge.dy, x - edge.a.x(), y - edge.a.y()) / length;
                if (candidate >= depth) {
                    continue;
                }
                depth = candidate;
                nx = edge.dy / length;
                ny = -edge.dx / length;
            }
            return new Side(depth, nx, ny);
        }

        @Override
        public double scale() {
            double largest = 0;
            for (Edge edge : boundary) largest = Math.max(largest, edge.length());
            return largest;
        }
    }

    /** Parameterized line or arc boundary used to split the exterior union into integrable spans. */
    private interface Boundary {
        Sample sample(double t);
        void intersect(Boundary other, List<Double> cuts);
    }

    /** Finite oriented line segment in the translated integration plane. */
    private record Edge(Point a, double dx, double dy) implements Boundary {
        @Override public Sample sample(double t) { return new Sample(a.x() + t * dx, a.y() + t * dy, dx, dy); }

        double length() { return Math.hypot(dx, dy); }

        @Override
        public void intersect(Boundary other, List<Double> cuts) {
            if (other instanceof Edge edge) {
                double x = edge.a.x() - a.x();
                double y = edge.a.y() - a.y();
                double determinant = cross(dx, dy, edge.dx, edge.dy);
                double threshold = 16 * Math.ulp(length() * edge.length());
                if (Math.abs(determinant) <= threshold) {
                    double offset = cross(x, y, dx, dy);
                    if (Math.abs(offset) > 16 * Math.ulp(Math.hypot(x, y) * length())) {
                        return;
                    }
                    double squared = dx * dx + dy * dy;
                    cut(cuts, (dx * x + dy * y) / squared);
                    cut(cuts, (dx * (x + edge.dx) + dy * (y + edge.dy)) / squared);
                } else {
                    double u = cross(x, y, dx, dy) / determinant;
                    if (u >= 0 && u <= 1) {
                        cut(cuts, cross(x, y, edge.dx, edge.dy) / determinant);
                    }
                }
            } else {
                for (double t : circleHits((Arc) other)) cut(cuts, t);
            }
        }

        double[] circleHits(Arc arc) {
            double length = length();
            double ux = dx / length;
            double uy = dy / length;
            double x = arc.x - a.x();
            double y = arc.y - a.y();
            double perpendicular = Math.abs(cross(ux, uy, x, y));
            if (perpendicular > arc.radius) {
                return new double[0];
            }
            double center = ux * x + uy * y;
            double half = Math.sqrt((arc.radius - perpendicular) * (arc.radius + perpendicular));
            return new double[] {(center - half) / length, (center + half) / length};
        }
    }

    /** Full circle boundary parameterized over one turn for intersection and integration. */
    private record Arc(double x, double y, double radius) implements Boundary {
        @Override
        public Sample sample(double t) {
            double cos = Math.cos(TURN * t);
            double sin = Math.sin(TURN * t);
            return new Sample(x + radius * cos, y + radius * sin, -TURN * radius * sin, TURN * radius * cos);
        }

        @Override
        public void intersect(Boundary other, List<Double> cuts) {
            if (other instanceof Edge edge) {
                for (double t : edge.circleHits(this)) {
                    if (t < 0 || t > 1) {
                        continue;
                    }
                    Sample hit = edge.sample(t);
                    atAngle(cuts, Math.atan2(hit.y - y, hit.x - x));
                }
                return;
            }
            Arc arc = (Arc) other;
            double dx = arc.x - x;
            double dy = arc.y - y;
            double distance = Math.hypot(dx, dy);
            if (distance == 0 || distance > radius + arc.radius || distance < Math.abs(radius - arc.radius)) {
                return;
            }
            double cosine = (distance + (radius - arc.radius) / distance * (radius + arc.radius)) / (2 * radius);
            double half = Math.acos(Math.max(-1, Math.min(1, cosine)));
            double center = Math.atan2(dy, dx);
            atAngle(cuts, center - half);
            atAngle(cuts, center + half);
        }

    /** Adds a circle parameter for an intersection angle when it lies on the arc domain. */
    private static void atAngle(List<Double> cuts, double angle) {
            double fraction = angle / TURN;
            cut(cuts, fraction - Math.floor(fraction));
        }
    }

    private static final class Integral {
        private double area;
        private double firstX;
        private double firstY;
        private double polar;

        void add(Sample sample, double weight) {
            double x = sample.x;
            double y = sample.y;
            double dx = sample.dx * weight;
            double dy = sample.dy * weight;
            area += (x * dy - y * dx) * 0.5;
            firstX += x * x * dy * 0.5;
            firstY -= y * y * dx * 0.5;
            polar += (x * x * x * dy - y * y * y * dx) / 3;
        }
    }
}
