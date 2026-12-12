package com.angellight.spacegame.collision;

import java.util.Objects;

import com.angellight.spacegame.math.Vec2;

/**
 * One pair of corresponding surface points from a collision query.
 * Points are expressed in each body's local coordinates. The unit normal is expressed in the first body's local axes
 * and points in the direction that the second body moves relative to the first to reduce penetration. At exact
 * contact, the two points coincide after transforming them into a common frame.
 */
public record Contact(Vec2 firstPoint, Vec2 secondPoint, Vec2 normal, double penetrationDepth) {
    /** Copies point and normal values and validates the geometric contact contract. */
    public Contact {
        firstPoint = copyFinite(firstPoint, "firstPoint");
        secondPoint = copyFinite(secondPoint, "secondPoint");
        normal = copyFinite(normal, "normal");
        double normalLength = Math.hypot(normal.x, normal.y);
        if (Math.abs(normalLength - 1) > 1e-8) {
            throw new IllegalArgumentException("Contact normal must be a unit vector");
        }
        if (!Double.isFinite(penetrationDepth) || penetrationDepth < 0) {
            throw new IllegalArgumentException("Contact penetration depth must be finite and nonnegative");
        }
    }

    @Override
    public Vec2 firstPoint() {
        return new Vec2(firstPoint);
    }

    @Override
    public Vec2 secondPoint() {
        return new Vec2(secondPoint);
    }

    @Override
    public Vec2 normal() {
        return new Vec2(normal);
    }

    private static Vec2 copyFinite(Vec2 vector, String property) {
        Objects.requireNonNull(vector, property);
        return new Vec2(vector.x, vector.y);
    }
}
