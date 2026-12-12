package com.angellight.spacegame.client.render;

import java.awt.geom.Rectangle2D;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import com.angellight.spacegame.orbit.OrbitalElements;
import com.angellight.spacegame.orbit.OrbitPrediction;
import com.angellight.spacegame.orbit.OrbitType;
import com.angellight.spacegame.snapshot.SnapshotVector;

/** Clips exact focus-form conics before adaptive tessellation, producing bounded double geometry in the supplied axes. */
public final class OrbitGeometry {
    /** Target screen-space error in pixels for adaptive orbit tessellation. */
    public static final double MAX_ERROR_PIXELS = 0.25;
    /** Maximum number of emitted line segments in one geometry build. */
    public static final int MAX_SEGMENTS = 4096;
    private static final double TURN = 2 * Math.PI;
    private static final int MAX_DEPTH = 48;

    private OrbitGeometry() {
    }

    /**
     * A line segment in the supplied coordinate system, never a live simulation vector.
     *
     * @param start segment's first point in the view bounds' coordinate system
     * @param end segment's second point in the same coordinate system
     */
    public record Segment(SnapshotVector start, SnapshotVector end) {
    }

    /**
     * Limited means the finite work/precision budget prevented a complete, error-bounded representation.
     *
     * @param segments immutable sequence of clipped trajectory segments
     * @param limited whether the geometry builder reached its tessellation budget
     */
    public record Geometry(List<Segment> segments, boolean limited) {
        /**
         * Freezes the generated segment list for rendering.
         *
         * @param segments immutable sequence of clipped trajectory segments
         * @param limited whether the geometry builder reached its tessellation budget
         */
        public Geometry {
            segments = List.copyOf(segments);
        }
    }

    /**
     * Bounds, focus and prediction vectors must share axes; scale is pixels per unit after the final rendering transform.
     *
     * @param orbit immutable instantaneous prediction supplying the conic or inertial trajectory
     * @param focus position of the reference focus in the same axes as the view bounds
     * @param bounds visible rectangle in the coordinate system used to generate segments
     * @param pixelsPerUnit positive scale from prediction coordinates to viewport pixels
     * @return visible line segments and whether the geometry budget limited the result
     */
    public static Geometry build(OrbitPrediction orbit, SnapshotVector focus, Rectangle2D bounds, double pixelsPerUnit) {
        Builder builder = new Builder(orbit, focus, bounds, pixelsPerUnit);
        if (!focus.isFinite() || bounds.isEmpty() || !Double.isFinite(pixelsPerUnit) || pixelsPerUnit <= 0) {
            return builder.result();
        }
        if (orbit.type() == OrbitType.INERTIAL) {
            SnapshotVector r = orbit.relativePosition();
            builder.ray(new SnapshotVector(focus.x() + r.x(), focus.y() + r.y()), orbit.relativeVelocity(), 0, Double.POSITIVE_INFINITY);
        } else if (orbit.elements().isPresent()) {
            if (orbit.type() == OrbitType.RADIAL) {
                builder.radial();
            }
            else {
                builder.conic();
            }
        }
        return builder.result();
    }

    private static final class Builder {
        private final OrbitPrediction orbit;
        private final SnapshotVector focus;
        private final Rectangle2D bounds;
        private final double scale;
        private final List<Segment> segments = new ArrayList<>();
        private boolean limited;
        private int evaluations;

        /** Stores the shared coordinate frame and screen scale used by clipping and tessellation. */
        private Builder(OrbitPrediction orbit, SnapshotVector focus, Rectangle2D bounds, double scale) {
            this.orbit = orbit;
            this.focus = focus;
            this.bounds = bounds;
            this.scale = scale;
        }

        /** Returns an immutable copy of the bounded segments accumulated by this builder. */
        private Geometry result() {
            return new Geometry(segments, limited);
        }

        /** Clips the future branch of an elliptic, parabolic, or hyperbolic conic to the viewport. */
        private void conic() {
            OrbitalElements elements = orbit.elements().orElseThrow();
            double p = elements.semiLatusRectum();
            if (!(p > 0)) {
                return;
            }
            double magnitude = Math.max(p, Math.max(Math.abs(focus.x()), Math.abs(focus.y())));
            if (Math.ulp(magnitude) * scale > MAX_ERROR_PIXELS / 2) {
                limited = true;
            }
            List<Double> angles = new ArrayList<>();
            for (int i = 0; i <= 4; i++) angles.add(i * Math.PI / 2);
            edge(angles, (bounds.getMinX() - focus.x()) / p, true);
            edge(angles, (bounds.getMaxX() - focus.x()) / p, true);
            edge(angles, (bounds.getMinY() - focus.y()) / p, false);
            edge(angles, (bounds.getMaxY() - focus.y()) / p, false);
            if (!elements.bound()) {
                SnapshotVector e = elements.eccentricityVector();
                double direction = Math.atan2(e.y(), e.x());
                double limit = Math.acos(-1 / Math.max(1, elements.eccentricity()));
                angles.add(normalize(direction - limit));
                angles.add(normalize(direction + limit));
                angles.add(normalize(Math.atan2(orbit.relativePosition().y(), orbit.relativePosition().x())));
            }
            Collections.sort(angles);
            for (int i = 1; i < angles.size(); i++) {
                double a = angles.get(i - 1);
                double b = angles.get(i);
                if (b <= a) {
                    continue;
                }
                double middle = a + (b - a) / 2;
                SnapshotVector point = point(middle, 1);
                if (point != null && inside(point) && future(middle)) {
                    arc(a, b, 0);
                }
            }
        }

        // The exact conic satisfies |q| + e.q = p. Solve each rectangle edge
        // in units of p, rejecting the extra branch introduced by squaring.
        /** Solves exact conic/viewport-edge intersections in semi-latus-rectum units. */
        private void edge(List<Double> angles, double fixed, boolean vertical) {
            SnapshotVector e = orbit.elements().orElseThrow().eccentricityVector();
            double ef = vertical ? e.x() : e.y();
            double ev = vertical ? e.y() : e.x();
            double rhs = Math.fma(-ef, fixed, 1);
            double a = Math.fma(-ev, ev, 1);
            double b = 2 * ev * rhs;
            double c = Math.fma(fixed, fixed, -rhs * rhs);
            double normalizer = Math.max(Math.abs(a), Math.max(Math.abs(b), Math.abs(c)));
            if (!Double.isFinite(normalizer) || normalizer == 0) {
                return;
            }
            a /= normalizer;
            b /= normalizer;
            c /= normalizer;
            if (a == 0) {
                if (b != 0) {
                    root(angles, fixed, -c / b, vertical);
                }
                return;
            }
            double discriminant = Math.fma(b, b, -4 * a * c);
            double tolerance = 16 * Math.ulp(Math.abs(b * b) + Math.abs(4 * a * c));
            if (discriminant < -tolerance) {
                return;
            }
            double q = -0.5 * (b + Math.copySign(Math.sqrt(Math.max(0, discriminant)), b));
            if (q == 0) {
                root(angles, fixed, -b / (2 * a), vertical);
            }
            else {
                root(angles, fixed, q / a, vertical);
                root(angles, fixed, c / q, vertical);
            }
        }

        /** Validates a squared edge-equation root and records its in-view true-anomaly angle. */
        private void root(List<Double> angles, double fixed, double variable, boolean vertical) {
            if (!Double.isFinite(variable)) {
                return;
            }
            OrbitalElements elements = orbit.elements().orElseThrow();
            SnapshotVector e = elements.eccentricityVector();
            double x = vertical ? fixed : variable;
            double y = vertical ? variable : fixed;
            if (Math.fma(-e.x(), x, Math.fma(-e.y(), y, 1)) < 0) {
                return;
            }
            double coordinate = Math.fma(elements.semiLatusRectum(), variable, vertical ? focus.y() : focus.x());
            double low = vertical ? bounds.getMinY() : bounds.getMinX();
            double high = vertical ? bounds.getMaxY() : bounds.getMaxX();
            double margin = MAX_ERROR_PIXELS / scale;
            if (coordinate >= low - margin && coordinate <= high + margin) {
                angles.add(normalize(Math.atan2(y, x)));
            }
        }

        /** Excludes the past branch of an open conic while retaining all points of a bound orbit. */
        private boolean future(double angle) {
            OrbitalElements e = orbit.elements().orElseThrow();
            if (e.bound()) {
                return true;
            }
            SnapshotVector direction = e.periapsisDirection();
            double start = Math.atan2(Math.fma(direction.x(), orbit.relativePosition().y(), -direction.y() * orbit.relativePosition().x()), Math.fma(direction.x(), orbit.relativePosition().x(), direction.y() * orbit.relativePosition().y()));
            double nu = Math.atan2(Math.fma(direction.x(), Math.sin(angle), -direction.y() * Math.cos(angle)), Math.fma(direction.x(), Math.cos(angle), direction.y() * Math.sin(angle)));
            return e.angularMomentum() >= 0 ? nu >= start - 1e-14 : nu <= start + 1e-14;
        }

        /** Samples a conic point; weight selects the rational control point used for the error bound. */
        private SnapshotVector point(double angle, double weight) {
            OrbitalElements e = orbit.elements().orElseThrow();
            double x = Math.cos(angle);
            double y = Math.sin(angle);
            double d = Math.fma(e.eccentricityVector().x(), x, Math.fma(e.eccentricityVector().y(), y, weight));
            if (!(d > 0)) {
                return null;
            }
            double r = e.semiLatusRectum() / d;
            SnapshotVector point = new SnapshotVector(Math.fma(r, x, focus.x()), Math.fma(r, y, focus.y()));
            return point.isFinite() ? point : null;
        }

        /** Subdivides a rational conic arc until its pixel-space chord error meets the configured bound. */
        private void arc(double a, double b, int depth) {
            if (segments.size() >= MAX_SEGMENTS || ++evaluations > MAX_SEGMENTS * 4) {
                limited = true;
                return;
            }
            double middle = a + (b - a) / 2;
            SnapshotVector start = point(a, 1);
            SnapshotVector end = point(b, 1);
            // Exact rational quadratic control point. Positive weights put the
            // entire arc inside its control triangle, bounding chord error.
            SnapshotVector control = point(middle, Math.cos((b - a) / 2));
            if (start != null && end != null && control != null && distanceToSegment(control, start, end) * scale <= MAX_ERROR_PIXELS / 2) {
                line(start, end);
            } else if (depth >= MAX_DEPTH || middle == a || middle == b) {
                limited = true;
            } else {
                arc(a, middle, depth + 1);
                arc(middle, b, depth + 1);
            }
        }

        /** Tests the exact sampled point against the same bounds used to clip the orbit. */
        private boolean inside(SnapshotVector point) {
            return point.x() >= bounds.getMinX() && point.x() <= bounds.getMaxX() && point.y() >= bounds.getMinY() && point.y() <= bounds.getMaxY();
        }

        /** Builds only the physically valid inward or outward branch of a radial trajectory. */
        private void radial() {
            OrbitalElements e = orbit.elements().orElseThrow();
            SnapshotVector r = orbit.relativePosition();
            double radius = r.length();
            SnapshotVector direction = new SnapshotVector(r.x() / radius, r.y() / radius);
            double vr = Math.fma(orbit.relativeVelocity().x(), direction.x(), orbit.relativeVelocity().y() * direction.y());
            if (e.bound() && e.apoapsis().isPresent()) {
                ray(focus, direction, 0, e.apoapsis().getAsDouble());
            }
            else if (vr < 0) {
                ray(focus, direction, 0, radius);
            }
            else {
                ray(focus, direction, radius, Double.POSITIVE_INFINITY);
            }
        }

        /** Clips a finite segment to the viewport before storing it. */
        private void line(SnapshotVector start, SnapshotVector end) {
            ray(start, new SnapshotVector(end.x() - start.x(), end.y() - start.y()), 0, 1);
        }

        /** Clips a directed line interval to both viewport slabs and appends one bounded segment. */
        private void ray(SnapshotVector start, SnapshotVector direction, double minimum, double maximum) {
            if (!start.isFinite() || !direction.isFinite() || direction.length() == 0) {
                return;
            }
            double[] interval = {minimum, maximum};
            if (!slab(start.x(), direction.x(), bounds.getMinX(), bounds.getMaxX(), interval)) {
                return;
            }
            if (!slab(start.y(), direction.y(), bounds.getMinY(), bounds.getMaxY(), interval)) {
                return;
            }
            if (!Double.isFinite(interval[0]) || !Double.isFinite(interval[1])) {
                return;
            }
            SnapshotVector a = new SnapshotVector(Math.fma(direction.x(), interval[0], start.x()), Math.fma(direction.y(), interval[0], start.y()));
            SnapshotVector b = new SnapshotVector(Math.fma(direction.x(), interval[1], start.x()), Math.fma(direction.y(), interval[1], start.y()));
            if (a.isFinite() && b.isFinite() && segments.size() < MAX_SEGMENTS) {
                segments.add(new Segment(a, b));
            }
            else {
                limited = true;
            }
        }

        /** Intersects a ray parameter interval with one axis-aligned viewport slab in place. */
        private boolean slab(double origin, double direction, double low, double high, double[] interval) {
            if (direction == 0) {
                return origin >= low && origin <= high;
            }
            double a = (low - origin) / direction;
            double b = (high - origin) / direction;
            interval[0] = Math.max(interval[0], Math.min(a, b));
            interval[1] = Math.min(interval[1], Math.max(a, b));
            return interval[0] <= interval[1];
        }
    }

    /** Measures the rational control point's distance from its chord for adaptive tessellation. */
    private static double distanceToSegment(SnapshotVector p, SnapshotVector a, SnapshotVector b) {
        double dx = b.x() - a.x();
        double dy = b.y() - a.y();
        double length = Math.hypot(dx, dy);
        if (length == 0) {
            return Math.hypot(p.x() - a.x(), p.y() - a.y());
        }
        double ux = dx / length;
        double uy = dy / length;
        double projection = Math.max(0, Math.min(length, Math.fma(p.x() - a.x(), ux, (p.y() - a.y()) * uy)));
        return Math.hypot(Math.fma(-projection, ux, p.x() - a.x()), Math.fma(-projection, uy, p.y() - a.y()));
    }

    /** Normalizes an anomaly to the half-open interval [0, 2π). */
    private static double normalize(double angle) {
        double result = angle % TURN;
        return result < 0 ? result + TURN : result;
    }
}
