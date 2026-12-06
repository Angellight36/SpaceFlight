package com.angellight.spacegame.geometry;

import java.util.List;
import java.util.Objects;

/** Union of occupied regions with independent local placements. */
public record CompoundGeometry(List<Part> parts) implements Geometry {
    public CompoundGeometry {
        parts = List.copyOf(parts);
        if (parts.isEmpty()) {
            throw new IllegalArgumentException("A compound needs at least one part");
        }
    }

    @Override
    public double boundingRadius() {
        double radius = 0;
        for (Part part : parts) radius = Math.max(radius, Math.hypot(part.x, part.y) + part.geometry.boundingRadius());
        return radius;
    }

    @Override
    public double support(double nx, double ny) {
        double maximum = Double.NEGATIVE_INFINITY;
        for (Part part : parts) {
            double cos = Math.cos(part.angle);
            double sin = Math.sin(part.angle);
            maximum = Math.max(maximum, part.x * nx + part.y * ny + part.geometry.support(cos * nx + sin * ny, -sin * nx + cos * ny));
        }
        return maximum;
    }

    @Override
    public boolean contains(double x, double y) {
        for (Part part : parts) {
            double cos = Math.cos(part.angle);
            double sin = Math.sin(part.angle);
            if (part.geometry.contains(cos * (x - part.x) + sin * (y - part.y), -sin * (x - part.x) + cos * (y - part.y))) {
                return true;
            }
        }
        return false;
    }

    /** Returns a conservative box that can serve as one collider, aligned with this geometry's local axes. */
    public OrientedBox boundingBox() {
        double upperX = support(1, 0);
        double lowerX = -support(-1, 0);
        double upperY = support(0, 1);
        double lowerY = -support(0, -1);
        return new OrientedBox((upperX - lowerX) * 0.5, (upperY - lowerY) * 0.5, (upperX + lowerX) * 0.5, (upperY + lowerY) * 0.5, 0);
    }

    /** Places a child geometry relative to its enclosing compound. */
    public record Part(Geometry geometry, double x, double y, double angle) {
        public Part {
            Objects.requireNonNull(geometry, "geometry");
            if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(angle)) {
                throw new IllegalArgumentException("Geometry pose must be finite");
            }
        }

        /** Converts a child point to the enclosing local frame. */
        public Point transform(Point point) {
            double cos = Math.cos(angle);
            double sin = Math.sin(angle);
            return new Point(x + cos * point.x() - sin * point.y(), y + sin * point.x() + cos * point.y());
        }
    }
}
