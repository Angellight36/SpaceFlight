package com.angellight.spacegame.geometry;

import java.util.List;

/**
 * A convex region bounded by an immutable counterclockwise list of vertices.
 *
 * @param vertices distinct vertices in counterclockwise order on a finite convex boundary of positive area
 */
public record ConvexPolygon(List<Point> vertices) implements Geometry {
    /**
     * Copies and validates the ordered local boundary of a convex polygon.
     *
     * @param vertices distinct vertices in counterclockwise order on a finite convex boundary of positive area
     * @throws IllegalArgumentException if there are fewer than three distinct vertices, a repeated vertex, or the
     *     boundary is invalid
     */
    public ConvexPolygon {
        vertices = List.copyOf(vertices);
        if (vertices.size() < 3) {
            throw new IllegalArgumentException("A polygon needs at least three vertices");
        }
        for (int i = 0; i < vertices.size(); i++) {
            Point point = vertices.get(i);
            for (int j = 0; j < i; j++) {
                Point previous = vertices.get(j);
                if (point.x() == previous.x() && point.y() == previous.y()) {
                    throw new IllegalArgumentException("Polygon vertices cannot repeat");
                }
            }
        }
        boolean positiveArea = false;
        for (int i = 0; i < vertices.size(); i++) {
            Point a = vertices.get(i);
            Point b = vertices.get((i + 1) % vertices.size());
            for (Point p : vertices) {
                double side = side(a, b, p.x(), p.y());
                if (side < 0 || !Double.isFinite(side)) {
                    throw new IllegalArgumentException("Polygon vertices must form a finite counterclockwise convex boundary");
                }
                positiveArea |= side > 0;
            }
        }
        if (!positiveArea) {
            throw new IllegalArgumentException("Polygon area must be positive");
        }
    }

    private static double side(Point a, Point b, double x, double y) {
        return (b.x() - a.x()) * (y - a.y()) - (b.y() - a.y()) * (x - a.x());
    }

    @Override
    public double boundingRadius() {
        double radius = 0;
        for (Point point : vertices) radius = Math.max(radius, Math.hypot(point.x(), point.y()));
        return radius;
    }

    @Override
    public double support(double nx, double ny) {
        double maximum = Double.NEGATIVE_INFINITY;
        for (Point point : vertices) maximum = Math.max(maximum, point.project(nx, ny));
        return maximum;
    }

    @Override
    public boolean contains(double x, double y) {
        if (!Double.isFinite(x) || !Double.isFinite(y)) {
            return false;
        }
        for (int i = 0; i < vertices.size(); i++) {
            if (side(vertices.get(i), vertices.get((i + 1) % vertices.size()), x, y) < 0) {
                return false;
            }
        }
        return true;
    }
}
