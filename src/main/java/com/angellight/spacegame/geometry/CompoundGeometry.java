package com.angellight.spacegame.geometry;

import java.util.List;
import java.util.Objects;

/**
 * Union of occupied regions with independent local placements.
 *
 * @param parts nonempty list of placed child shapes in the compound's local coordinates
 */
public record CompoundGeometry(List<Part> parts) implements Geometry {
    /**
     * Creates a composite shape with an immutable copy of its placed parts.
     *
     * @param parts nonempty list of placed child shapes in the compound's local coordinates
     * @throws IllegalArgumentException if the part list is empty
     */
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

    /** {@return a conservative box that can serve as one collider, aligned with this geometry's local axes} */
    public OrientedBox boundingBox() {
        double upperX = support(1, 0);
        double lowerX = -support(-1, 0);
        double upperY = support(0, 1);
        double lowerY = -support(0, -1);
        return new OrientedBox((upperX - lowerX) * 0.5, (upperY - lowerY) * 0.5, (upperX + lowerX) * 0.5, (upperY + lowerY) * 0.5, 0);
    }

    /**
     * Places a child geometry relative to its enclosing compound.
     *
     * @param geometry child shape expressed in its own local frame
     * @param x offset in meters of the child's x origin within the compound
     * @param y offset in meters of the child's y origin within the compound
     * @param angle child's rotation in radians relative to the compound axes
     */
    public record Part(Geometry geometry, double x, double y, double angle) {
        /**
         * Associates a child geometry with a finite composition pose.
         *
         * @param geometry child shape expressed in its own local frame
         * @param x offset in meters of the child's x origin within the compound
         * @param y offset in meters of the child's y origin within the compound
         * @param angle child's rotation in radians relative to the compound axes
         * @throws IllegalArgumentException if a placement coordinate or angle is nonfinite
         */
        public Part {
            Objects.requireNonNull(geometry, "geometry");
            if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(angle)) {
                throw new IllegalArgumentException("Geometry pose must be finite");
            }
        }

        /**
         * Converts a child point to the enclosing local frame.
         *
         * @param point point expressed in the child geometry's local frame
         * @return transformed point in the enclosing geometry's local coordinates
         */
        public Point transform(Point point) {
            double cos = Math.cos(angle);
            double sin = Math.sin(angle);
            return new Point(x + cos * point.x() - sin * point.y(), y + sin * point.x() + cos * point.y());
        }
    }
}
