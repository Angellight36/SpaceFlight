package com.angellight.spacegame.construction;

import java.util.Objects;

import com.angellight.spacegame.IDGenerator;
import com.angellight.spacegame.collision.Collidable;
import com.angellight.spacegame.collision.Collider;
import com.angellight.spacegame.geometry.Geometry;
import com.angellight.spacegame.math.Vec3;
import com.angellight.spacegame.math.InertiaTensor;
import com.angellight.spacegame.physics.AbstractPhysicalBody;

/** Minimal construction component that reuses the existing physical-body state and force behavior. */
public class PhysicalComponent extends AbstractPhysicalBody implements Component, Collidable, Collider {
    private final Geometry geometry;

    PhysicalComponent(IDGenerator identification, Geometry geometry, double mass, Vec3 centerOfMass, InertiaTensor momentOfInertia) {
        this(identification, geometry, mass, centerOfMass, momentOfInertia, identification.nextID());
    }

    PhysicalComponent(IDGenerator identification, Geometry geometry, double mass, Vec3 centerOfMass, InertiaTensor momentOfInertia, long restoredID) {
        super(identification, mass, restoredID);
        this.geometry = Objects.requireNonNull(geometry, "geometry");
        setCenterOfMass(centerOfMass);
        setInertiaTensor(momentOfInertia);
    }

    void setCenterOfMassForLoad(Vec3 center) { setCenterOfMass(center); }

    @Override
    public Geometry getGeometry() {
        return geometry;
    }

    @Override
    public Collider getCollider() {
        return this;
    }
}
