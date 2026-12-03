package com.angellight.spacegame.physics;

import com.angellight.engine.geometry.PositionView;
import com.angellight.spacegame.Identification;
import com.angellight.spacegame.IDGenerator;
import com.angellight.spacegame.math.Angle2D;
import com.angellight.spacegame.math.Vec2;
import com.angellight.spacegame.serialization.SerializationBuffer;
import com.angellight.spacegame.serialization.Storable;
import com.angellight.spacegame.serialization.DataNode;
import com.angellight.spacegame.serialization.SerializationCodec;

/**
 * Owns an entity's translational state in SI units, independently of its type
 * or geometry. OrbitalBody exposes this same state for initialization.
 * PhysicsRegistry owns integration; force producers add forces during
 * preparation. Standard vector getters return independent mutable snapshots,
 * and
 * setters copy their inputs. Ref accessors expose live vectors for integration.
 * Rendering observes the position through a live double-precision view without
 * changing the stored state. Float accessors remain available for
 * compatibility.
 * Subclasses may override getGravitationalMass() independently of inertial
 * mass;
 * its inherited default returns getMass().
 * Optional collision geometry and surface coefficients belong to
 * CircleCollider;
 * contact resolution changes position and velocity without changing this body's
 * mass.
 */
public class PhysicalBody implements OrbitalBody, Identification, Storable<PhysicalBody> {
    private static final Codec CODEC = new Codec();
    private final long id;
    private final IDGenerator identification;
    private double mass;
    private CircleCollider collider;
    private final Angle2D heading = new Angle2D();
    private final Vec2 position = new Vec2(0, 0);
    private final Vec2 velocity = new Vec2(0, 0);
    private final Vec2 acceleration = new Vec2(0, 0);
    private final Vec2 accumulatedForce = new Vec2(0, 0);
    private final PositionView positionView = new RenderPosition(this);

    private double momentOfInertia = 1.0;
    private double angularVelocity = 0.0;
    private double angularAcceleration = 0.0;
    private double accumulatedTorque = 0.0;

    /**
     * Creates a body at rest at the origin with finite, positive inertial mass in
     * kilograms.
     */
    public PhysicalBody(IDGenerator identification, final double mass) {
        this.identification = java.util.Objects.requireNonNull(identification, "identification");
        id = identification.nextID();
        setMass(mass);
    }

    private PhysicalBody(IDGenerator identification, double mass, long restoredID) {
        this.identification = java.util.Objects.requireNonNull(identification, "identification");
        id = identification.requireIssued(restoredID);
        setMass(mass);
    }

    /** Allocator owning this body's identity. */
    public final IDGenerator getIdentification() { return identification; }

    @Override
    public final long getID() {
        return id;
    }

    /**
     * Returns the optional collision component; a bare physical body starts without
     * one.
     */
    public CircleCollider getCollider() {
        return collider;
    }

    /**
     * Attaches a body-owned circular proxy, or disables collisions with null; mass
     * and rendering are unchanged.
     */
    public void setCollider(final CircleCollider collider) {
        this.collider = collider;
    }

    /**
     * Returns an independent snapshot of the stored heading, initially zero
     * radians.
     */
    public Angle2D getHeading() {
        return new Angle2D(heading.getCos(), heading.getSin());
    }

    /**
     * Copies the heading into the stable owned instance without changing motion.
     */
    public void setHeading(final Angle2D heading) {
        this.heading.setHeading(heading.getCos(), heading.getSin());
    }

    /**
     * Returns the current inertial mass in kilograms, used for integration and
     * barycenters.
     */
    @Override
    public double getMass() {
        return mass;
    }

    public double getMomentOfInertia() {
        return momentOfInertia;
    }

    public void setMomentOfInertia(double momentOfInertia) {
        if (!Double.isFinite(momentOfInertia) || momentOfInertia <= 0) {
            throw new IllegalArgumentException("Moment of inertia must be finite and positive.");
        }
        this.momentOfInertia = momentOfInertia;
    }

    /**
     * Replaces inertial mass in kilograms without interpreting how the owning
     * entity obtained it.
     */
    public void setMass(final double mass) {
        if (!Double.isFinite(mass)) {
            throw new IllegalArgumentException("mass must be finite.");
        }
        if (mass <= 0) {
            throw new IllegalArgumentException("mass must be positive.");
        }
        this.mass = mass;
    }

    public double getAngularVelocity() {
        return angularVelocity;
    }

    public void setAngularVelocity(double angularVelocity) {
        this.angularVelocity = angularVelocity;
    }

    public double getAngularAcceleration() {
        return angularAcceleration;
    }

    public void setAngularAcceleration(double angularAcceleration) {
        this.angularAcceleration = angularAcceleration;
    }

    public double getAccumulatedTorque() {
        return accumulatedTorque;
    }

    public void addTorque(double torque) {
        accumulatedTorque += torque;
    }

    /**
     * Adds a signed mass change in kilograms; invalid changes leave the current
     * mass intact.
     */
    public void adjustMass(final double amount) {
        setMass(mass + amount);
    }

    /** Returns an independent snapshot of the position in meters. */
    @Override
    public Vec2 getPosition() {
        return new Vec2(position.x, position.y);
    }

    /** Replaces position in meters; both components must be finite. */
    public void setPosition(final double x, final double y) {
        position.x = x;
        position.y = y;
    }

    /**
     * Copies position in meters; later changes to the supplied vector do not affect
     * this body.
     */
    public void setPosition(final Vec2 position) {
        setPosition(position.x, position.y);
    }

    /** Returns an independent velocity snapshot in meters per second. */
    @Override
    public Vec2 getVelocity() {
        return new Vec2(velocity.x, velocity.y);
    }

    /** Replaces velocity in meters per second; both components must be finite. */
    public void setVelocity(final double x, final double y) {
        velocity.x = x;
        velocity.y = y;
    }

    /** Copies velocity in meters per second. */
    @Override
    public void setVelocity(final Vec2 velocity) {
        setVelocity(velocity.x, velocity.y);
    }

    /**
     * Returns the last force/mass acceleration before contact impulses, in meters
     * per second squared.
     */
    public Vec2 getAcceleration() {
        return new Vec2(acceleration.x, acceleration.y);
    }

    /** Replaces the stored acceleration in meters per second squared. */
    public void setAcceleration(final double x, final double y) {
        acceleration.x = x;
        acceleration.y = y;
    }

    /** Copies the stored acceleration in meters per second squared. */
    public void setAcceleration(final Vec2 acceleration) {
        setAcceleration(acceleration.x, acceleration.y);
    }

    /**
     * Returns an independent snapshot of the current tick's combined forces in
     * newtons.
     */
    public Vec2 getAccumulatedForce() {
        return new Vec2(accumulatedForce.x, accumulatedForce.y);
    }

    /**
     * Adds a force in newtons without changing acceleration, velocity, or position.
     */
    public void addForce(final double x, final double y) {
        accumulatedForce.x += x;
        accumulatedForce.y += y;
    }

    public void addForce(final Vec2 force) {
        addForce(force.x, force.y);
    }

    public void addForce(final Vec2 force, final Vec2 offset) {
        final double torque = offset.x * force.y - offset.y * force.x;
        addForce(force);
        accumulatedTorque += torque;
    }

    /**
     * Clears prepared forces. PhysicsRegistry clears them after each body's
     * velocity integration phase.
     */
    public void clearForces() {
        accumulatedForce.x = 0;
        accumulatedForce.y = 0;
        this.accumulatedTorque = 0;
    }

    /**
     * Returns a live read-only position. Rendering uses its double accessors;
     * simulation snapshots remain available through getPosition().
     */
    public PositionView getPositionView() {
        return positionView;
    }

    private static final class RenderPosition implements PositionView {
        private final PhysicalBody body;

        private RenderPosition(final PhysicalBody body) {
            this.body = body;
        }

        @Override
        public float getX() {
            return (float) body.position.x;
        }

        @Override
        public float getY() {
            return (float) body.position.y;
        }

        @Override
        public double getXDouble() {
            return body.position.x;
        }

        @Override
        public double getYDouble() {
            return body.position.y;
        }
    }

    /**
     * Returns the live mutable heading, which remains the same instance across
     * setHeading calls.
     */
    public Angle2D getHeadingRef() {
        return this.heading;
    }

    public Vec2 getAccelerationRef() {
        return this.acceleration;
    }

    public Vec2 getVelocityRef() {
        return this.velocity;
    }

    public Vec2 getPositionRef() {
        return this.position;
    }

    public Vec2 getAccumulatedForceRef() {
        return this.accumulatedForce;
    }

    @Override
    public SerializationCodec<PhysicalBody> getCodec() {
        return CODEC;
    }

    /** Serializes the full physical state; unsupported subclasses must supply their own codec. */
    public static final class Codec implements SerializationCodec<PhysicalBody> {
        @Override
        public SerializationBuffer serialize(PhysicalBody object) {
            if (object.getClass() != PhysicalBody.class) {
                throw new IllegalArgumentException("Cannot serialize custom PhysicalBody subtype without its own codec: " + object.getClass().getName());
            }
            SerializationBuffer data = new SerializationBuffer();
            data.put("ID", object.id);
            data.put("Mass", object.mass);
            if (object.collider == null) {
                data.putNull("Collider");
            } else {
                data.put("Collider", object.collider);
            }
            data.put("Heading", object.heading);
            data.put("Position", object.position);
            data.put("Velocity", object.velocity);
            data.put("Acceleration", object.acceleration);
            data.put("AccumulatedForce", object.accumulatedForce);
            data.put("MomentOfInertia", object.momentOfInertia);
            data.put("AngularVelocity", object.angularVelocity);
            data.put("AngularAcceleration", object.angularAcceleration);
            data.put("AccumulatedTorque", object.accumulatedTorque);
            return data;
        }

        @Override
        public PhysicalBody deserialize(DataNode data) {
            long id = data.get("ID").asLong();
            IDGenerator identification = data.context().requireService(IDGenerator.class);
            PhysicalBody body = new PhysicalBody(identification, data.get("Mass").asDouble(), id);
            data.context().define(id, body);
            DataNode collider = data.get("Collider");
            if (!collider.isNull()) {
                body.collider = collider.asObject(CircleCollider.class);
            }
            body.setHeading(data.get("Heading").asObject(Angle2D.class));
            body.setPosition(data.get("Position").asObject(Vec2.class));
            body.setVelocity(data.get("Velocity").asObject(Vec2.class));
            body.setAcceleration(data.get("Acceleration").asObject(Vec2.class));
            Vec2 force = data.get("AccumulatedForce").asObject(Vec2.class);
            body.accumulatedForce.x = force.x;
            body.accumulatedForce.y = force.y;
            body.setMomentOfInertia(data.get("MomentOfInertia").asDouble());
            body.angularVelocity = data.get("AngularVelocity").asDouble();
            body.angularAcceleration = data.get("AngularAcceleration").asDouble();
            body.accumulatedTorque = data.get("AccumulatedTorque").asDouble();
            return body;
        }
    }
}
