package com.angellight.spacegame.physics;

import com.angellight.spacegame.geometry.Circle;

/** Convenience collider construction for exact disks. */
public final class CircleCollider extends Collider {
    public CircleCollider(double radius) {
        super(new Circle(radius));
    }

    public CircleCollider(double radius, double staticFriction, double kineticFriction) {
        super(new Circle(radius), staticFriction, kineticFriction);
    }
}
