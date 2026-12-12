package com.angellight.spacegame.construction;

import java.util.Objects;

import com.angellight.spacegame.ID;
import com.angellight.spacegame.IDGenerator;
import com.angellight.spacegame.geometry.Geometry;
import com.angellight.spacegame.math.Angle2D;
import com.angellight.spacegame.math.Vec2;
import com.angellight.spacegame.physics.FrameHierarchy;

/** Minimal construction component holding one local shape, mass record and reference frame. */
public final class BasicComponent implements Component {
    private final ID id;
    private final Geometry geometry;
    private final Vec2 centerOfMass;
    private final double mass;
    private final double momentOfInertia;
    private final FrameHierarchy frameHierarchy = new FrameHierarchy();
    private final Vec2 position = new Vec2(0, 0);
    private final Vec2 velocity = new Vec2(0, 0);
    private final Vec2 acceleration = new Vec2(0, 0);
    private final Angle2D orientation = new Angle2D(0);
    private double angularVelocity;
    private double angularAcceleration;

    BasicComponent(IDGenerator identification, Geometry geometry, double mass, Vec2 centerOfMass, double momentOfInertia) {
        Objects.requireNonNull(identification, "identification");
        this.geometry = Objects.requireNonNull(geometry, "geometry");
        requirePositiveFinite(mass, "mass");
        requirePositiveFinite(momentOfInertia, "momentOfInertia");
        this.centerOfMass = copyFinite(centerOfMass, "centerOfMass");
        this.mass = mass;
        this.momentOfInertia = momentOfInertia;
        id = new ID(identification.nextID());
    }

    @Override
    public ID getID() {
        return id;
    }

    @Override
    public FrameHierarchy getFrameHierarchy() {
        return frameHierarchy;
    }

    @Override
    public Vec2 getPosition() {
        return copy(position);
    }

    @Override
    public void getPosition(Vec2 output) {
        output.x = position.x;
        output.y = position.y;
    }

    @Override
    public void setPosition(Vec2 position) {
        copyFinite(position, this.position, "position");
    }

    @Override
    public Angle2D getOrientation() {
        return new Angle2D(orientation.getCos(), orientation.getSin());
    }

    @Override
    public void getOrientation(Angle2D output) {
        output.setHeading(orientation);
    }

    @Override
    public void setOrientation(Angle2D orientation) {
        Objects.requireNonNull(orientation, "orientation");
        requireFinite(orientation.getTheta(), "orientation");
        this.orientation.setHeading(orientation.getCos(), orientation.getSin());
    }

    @Override
    public Vec2 getVelocity() {
        return copy(velocity);
    }

    @Override
    public void getVelocity(Vec2 output) {
        output.x = velocity.x;
        output.y = velocity.y;
    }

    @Override
    public void setVelocity(Vec2 velocity) {
        copyFinite(velocity, this.velocity, "velocity");
    }

    @Override
    public Vec2 getAcceleration() {
        return copy(acceleration);
    }

    @Override
    public void getAcceleration(Vec2 output) {
        output.x = acceleration.x;
        output.y = acceleration.y;
    }

    @Override
    public void setAcceleration(Vec2 acceleration) {
        copyFinite(acceleration, this.acceleration, "acceleration");
    }

    @Override
    public double getAngularVelocity() {
        return angularVelocity;
    }

    @Override
    public void setAngularVelocity(double velocity) {
        requireFinite(velocity, "angularVelocity");
        angularVelocity = velocity;
    }

    @Override
    public double getAngularAcceleration() {
        return angularAcceleration;
    }

    @Override
    public void setAngularAcceleration(double acceleration) {
        requireFinite(acceleration, "angularAcceleration");
        angularAcceleration = acceleration;
    }

    @Override
    public Geometry getGeometry() {
        return geometry;
    }

    @Override
    public double getMass() {
        return mass;
    }

    @Override
    public Vec2 getCenterOfMass() {
        return copy(centerOfMass);
    }

    @Override
    public double getMomentOfInertia() {
        return momentOfInertia;
    }

    private static Vec2 copy(Vec2 value) {
        return new Vec2(value.x, value.y);
    }

    private static Vec2 copyFinite(Vec2 value, String property) {
        Objects.requireNonNull(value, property);
        requireFinite(value.x, property + ".x");
        requireFinite(value.y, property + ".y");
        return copy(value);
    }

    private static void copyFinite(Vec2 source, Vec2 destination, String property) {
        Vec2 copy = copyFinite(source, property);
        destination.x = copy.x;
        destination.y = copy.y;
    }

    private static void requirePositiveFinite(double value, String property) {
        if (!Double.isFinite(value) || value <= 0) {
            throw new IllegalArgumentException(property + " must be positive and finite");
        }
    }

    private static void requireFinite(double value, String property) {
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException(property + " must be finite");
        }
    }
}
