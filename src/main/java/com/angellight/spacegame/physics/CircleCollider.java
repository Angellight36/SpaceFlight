package com.angellight.spacegame.physics;

import com.angellight.spacegame.geometry.Circle;

/** Convenience collider construction for exact disks. */
public final class CircleCollider extends Collider {
    /**
     * Creates a circular collision proxy with the default friction coefficients.
     *
     * @param radius positive finite circle radius in meters
     * @throws IllegalArgumentException if the radius is not positive and finite
     */
    public CircleCollider(double radius) {
        super(new Circle(radius));
    }

    /**
     * Creates a circular collision proxy with the given radius and the selected surface coefficients.
     *
     * @param radius positive finite circle radius in meters
     * @param staticFriction dimensionless coefficient limiting friction before sliding
     * @param kineticFriction dimensionless coefficient for sliding, at most the static coefficient
     * @throws IllegalArgumentException if the radius is invalid or the friction coefficients supplied are invalid
     */
    public CircleCollider(double radius, double staticFriction, double kineticFriction) {
        super(new Circle(radius), staticFriction, kineticFriction);
    }
}
