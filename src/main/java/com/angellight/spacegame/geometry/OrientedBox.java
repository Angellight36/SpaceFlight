package com.angellight.spacegame.geometry;

import java.util.List;
import java.util.Objects;

/** A rectangle with an optional offset and heading in its enclosing local frame. */
public final class OrientedBox implements Geometry {
    private final double halfWidth;
    private final double halfHeight;
    private final double x;
    private final double y;
    private final double angle;
    private final double cos;
    private final double sin;
    private final List<Point> vertices;
    private final double boundingRadius;

    public OrientedBox(double halfWidth, double halfHeight, double x, double y, double angle) {
        if (!(halfWidth > 0) || !(halfHeight > 0) || !Double.isFinite(halfWidth) || !Double.isFinite(halfHeight)) {
            throw new IllegalArgumentException("Box half dimensions must be positive and finite");
        }
        if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(angle)) {
            throw new IllegalArgumentException("Box pose must be finite");
        }
        this.halfWidth = halfWidth;
        this.halfHeight = halfHeight;
        this.x = x;
        this.y = y;
        this.angle = angle;
        cos = Math.cos(angle);
        sin = Math.sin(angle);
        vertices = List.of(corner(-halfWidth, -halfHeight), corner(halfWidth, -halfHeight), corner(halfWidth, halfHeight), corner(-halfWidth, halfHeight));
        double radius = 0;
        for (Point point : vertices) radius = Math.max(radius, Math.hypot(point.x(), point.y()));
        boundingRadius = radius;
    }

    public OrientedBox(double halfWidth, double halfHeight) {
        this(halfWidth, halfHeight, 0, 0, 0);
    }

    public double halfWidth() { return halfWidth; }
    public double halfHeight() { return halfHeight; }
    public double x() { return x; }
    public double y() { return y; }
    public double angle() { return angle; }

    /** Returns the rectangle's cached counterclockwise corners in its enclosing local frame. */
    public List<Point> vertices() { return vertices; }

    private Point corner(double u, double v) {
        return new Point(x + cos * u - sin * v, y + sin * u + cos * v);
    }

    @Override
    public double boundingRadius() { return boundingRadius; }

    @Override
    public double support(double nx, double ny) {
        return x * nx + y * ny + halfWidth * Math.abs(cos * nx + sin * ny) + halfHeight * Math.abs(-sin * nx + cos * ny);
    }

    @Override
    public boolean contains(double px, double py) {
        double dx = px - x;
        double dy = py - y;
        return Math.abs(cos * dx + sin * dy) <= halfWidth && Math.abs(-sin * dx + cos * dy) <= halfHeight;
    }

    @Override
    public MassProperties massProperties(double mass) {
        MassProperties.validateMass(mass);
        return new MassProperties(4 * halfWidth * halfHeight, new Point(x, y), mass * (halfWidth * halfWidth + halfHeight * halfHeight) / 3);
    }

    @Override
    public boolean equals(Object other) {
        if (!(other instanceof OrientedBox box)) {
            return false;
        }
        return Double.compare(halfWidth, box.halfWidth) == 0 && Double.compare(halfHeight, box.halfHeight) == 0 && Double.compare(x, box.x) == 0 && Double.compare(y, box.y) == 0 && Double.compare(angle, box.angle) == 0;
    }

    @Override
    public int hashCode() { return Objects.hash(halfWidth, halfHeight, x, y, angle); }
}
