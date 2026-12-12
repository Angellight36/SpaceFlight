package com.angellight.spacegame.construction;

import java.util.Objects;

import com.angellight.spacegame.IDGenerator;
import com.angellight.spacegame.collision.Collidable;
import com.angellight.spacegame.collision.Collider;
import com.angellight.spacegame.geometry.Geometry;
import com.angellight.spacegame.math.Vec2;
import com.angellight.spacegame.physics.AbstractPhysicalBody;

/** Minimal construction component that reuses the existing physical-body state and force behavior. */
public final class PhysicalComponent extends AbstractPhysicalBody implements Component, Collidable, Collider {
    private final Geometry geometry;

    PhysicalComponent(IDGenerator identification, Geometry geometry, double mass, Vec2 centerOfMass, double momentOfInertia) {
        super(identification, mass);
        this.geometry = Objects.requireNonNull(geometry, "geometry");
        setCenterOfMass(centerOfMass);
        setMomentOfInertia(momentOfInertia);
    }

    @Override
    public Geometry getGeometry() {
        return geometry;
    }

    @Override
    public Collider getCollider() {
        return this;
    }
}
