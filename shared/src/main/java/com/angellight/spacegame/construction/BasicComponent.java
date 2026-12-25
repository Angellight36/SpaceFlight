package com.angellight.spacegame.construction;

import com.angellight.spacegame.ID;
import com.angellight.spacegame.IDGenerator;
import com.angellight.spacegame.geometry.Geometry;
import com.angellight.spacegame.math.InertiaTensor;
import com.angellight.spacegame.math.Quaternion;
import com.angellight.spacegame.math.Vec3;
import com.angellight.spacegame.physics.FrameHierarchy;

/** Nonphysical construction component with a reference frame and mass description. */
public final class BasicComponent implements Component {
    private final ID id;
    private final Geometry geometry;
    private final Vec3 center;
    private final double mass;
    private final InertiaTensor inertia;
    private final FrameHierarchy hierarchy = new FrameHierarchy();
    private final Vec3 position = new Vec3(0, 0, 0);
    private final Vec3 velocity = new Vec3(0, 0, 0);
    private final Vec3 acceleration = new Vec3(0, 0, 0);
    private final Vec3 omega = new Vec3(0, 0, 0);
    private final Vec3 alpha = new Vec3(0, 0, 0);
    private final Quaternion orientation = new Quaternion();

    BasicComponent(IDGenerator identification, Geometry geometry, double mass, Vec3 center, InertiaTensor inertia) {
        this(identification, geometry, mass, center, inertia, identification.nextID());
    }

    BasicComponent(IDGenerator identification, Geometry geometry, double mass, Vec3 center, InertiaTensor inertia, long restoredID) {
        id = new ID(identification.requireIssued(restoredID));
        this.geometry = java.util.Objects.requireNonNull(geometry);
        this.mass = mass;
        this.center = new Vec3(center);
        this.inertia = java.util.Objects.requireNonNull(inertia);
    }

    @Override public ID getID() { return id; }
    @Override public FrameHierarchy getFrameHierarchy() { return hierarchy; }
    @Override public Geometry getGeometry() { return geometry; }
    @Override public double getMass() { return mass; }
    @Override public Vec3 getCenterOfMass() { return new Vec3(center); }
    @Override public InertiaTensor getInertiaTensor() { return inertia; }
    @Override public Vec3 getPosition() { return new Vec3(position); }
    @Override public void setPosition(Vec3 value) { position.set(value); }
    @Override public Quaternion getOrientation() { return new Quaternion(orientation); }
    @Override public void setOrientation(Quaternion value) { orientation.set(value); }
    @Override public Vec3 getVelocity() { return new Vec3(velocity); }
    @Override public void setVelocity(Vec3 value) { velocity.set(value); }
    @Override public Vec3 getAcceleration() { return new Vec3(acceleration); }
    @Override public void setAcceleration(Vec3 value) { acceleration.set(value); }
    @Override public Vec3 getAngularVelocity() { return new Vec3(omega); }
    @Override public void setAngularVelocity(Vec3 value) { omega.set(value); }
    @Override public Vec3 getAngularAcceleration() { return new Vec3(alpha); }
    @Override public void setAngularAcceleration(Vec3 value) { alpha.set(value); }
}
