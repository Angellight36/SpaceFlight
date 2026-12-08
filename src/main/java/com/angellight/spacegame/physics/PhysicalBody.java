package com.angellight.spacegame.physics;

import com.angellight.engine.geometry.PositionView;
import com.angellight.spacegame.Identification;
import com.angellight.spacegame.IDGenerator;
import com.angellight.spacegame.math.Angle2D;
import com.angellight.spacegame.math.Vec2;
import com.angellight.spacegame.geometry.Geometry;
import com.angellight.spacegame.geometry.GeometryCodec;
import com.angellight.spacegame.geometry.MassProperties;
import com.angellight.spacegame.geometry.Point;
import com.angellight.spacegame.serialization.SerializationBuffer;
import com.angellight.spacegame.serialization.Storable;
import com.angellight.spacegame.serialization.DataNode;
import com.angellight.spacegame.serialization.SerializationCodec;

/**
 * Owns an entity's physical state in SI units, stored relative to an assigned
 * reference frame and exposed in inertial coordinates to physics consumers.
 * PhysicsRegistry owns integration; force producers add forces during
 * preparation. Standard vector getters return independent mutable snapshots,
 * and
 * setters copy their inputs. Local ref accessors expose live vectors for the
 * integrator. Rendering observes the universe position through a live view without
 * changing the stored state. Float accessors remain available for
 * compatibility.
 * Subclasses may override getGravitationalMass() independently of inertial
 * mass;
 * its inherited default returns getMass().
 * Optional collision geometry and surface coefficients belong to
 * Collider;
 * contact resolution changes position and velocity without changing this body's
 * mass.
 */
public class PhysicalBody implements OrbitalBody, Identification, Storable<PhysicalBody> {
    private static final Codec CODEC = new Codec();
    private final long id;
    private final IDGenerator identification;
    private ReferenceFrame referenceFrame = ReferenceFrame.universe();
    private final ReferenceFrame coordinateFrame;
    private long pendingReferenceFrameID = -1;
    private double mass;
    private Collider collider;
    private StructuralIntegrity structuralIntegrity;
    private Geometry massGeometry;
    private Point centerOfMass = Point.ORIGIN;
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
        coordinateFrame = new ReferenceFrame(this);
        setMass(mass);
    }

    private PhysicalBody(IDGenerator identification, double mass, long restoredID) {
        this.identification = java.util.Objects.requireNonNull(identification, "identification");
        id = identification.requireIssued(restoredID);
        coordinateFrame = new ReferenceFrame(this);
        setMass(mass);
    }

    /** Returns this body's coordinate system for child bodies and frame conversions. */
    public ReferenceFrame getCoordinateFrame() {
        return coordinateFrame;
    }

    /** Returns the body-owned frame, which may be null during body construction. */
    ReferenceFrame getCoordinateFrameIfReady() {
        return coordinateFrame;
    }

    /** Returns the frame in which this body's stored physical state is expressed. */
    public ReferenceFrame getReferenceFrame() {
        return referenceFrame;
    }

    /**
     * Changes the body's parent frame while preserving its complete inertial
     * position, velocity, acceleration, orientation and angular motion.
     */
    public void setReferenceFrame(ReferenceFrame nextFrame) {
        java.util.Objects.requireNonNull(nextFrame, "nextFrame");
        ReferenceFrame next = nextFrame.canonicalFrame();
        if (next == ReferenceFrame.universe()) {
            next = ReferenceFrame.universe();
        }
        for (ReferenceFrame cursor = next; cursor != null; cursor = cursor.getParent()) {
            if (cursor.getOwner() == this) {
                throw new IllegalArgumentException("A body cannot be assigned to its own reference-frame subtree");
            }
            PhysicalBody parentBody = cursor.getOwner();
            if (parentBody != null && parentBody.getIdentification() != identification) {
                throw new IllegalArgumentException("Reference frames must belong to the same GameState");
            }
        }

        ReferenceFrame previous = referenceFrame;
        Vec2 nextPosition = previous.transformPositionTo(next, position);
        Vec2 nextVelocity = previous.transformVelocityTo(next, position, velocity);
        Vec2 nextAcceleration = previous.transformAccelerationTo(next, position, velocity, acceleration);
        Vec2 nextDirection = previous.transformDirectionTo(next, new Vec2(heading.getCos(), heading.getSin()));
        double nextAngularVelocity = previous.getUniverseAngularVelocity() + angularVelocity - next.getUniverseAngularVelocity();
        double nextAngularAcceleration = previous.getUniverseAngularAcceleration() + angularAcceleration - next.getUniverseAngularAcceleration();
        referenceFrame = next;
        pendingReferenceFrameID = -1;
        ReferenceFrame.invalidateHierarchy();
        position.x = nextPosition.x;
        position.y = nextPosition.y;
        velocity.x = nextVelocity.x;
        velocity.y = nextVelocity.y;
        acceleration.x = nextAcceleration.x;
        acceleration.y = nextAcceleration.y;
        heading.setHeading(nextDirection.x, nextDirection.y);
        angularVelocity = nextAngularVelocity;
        angularAcceleration = nextAngularAcceleration;
    }

    /** Restores a saved parent without transforming the already serialized local physical state. */
    private void restoreReferenceFrame(ReferenceFrame frame) {
        referenceFrame = frame;
        ReferenceFrame.invalidateHierarchy();
    }

    /** Resolves saved parent-frame IDs after all registered physical bodies exist. */
    public static void resolveReferenceFrames(Iterable<PhysicalBody> bodies) {
        java.util.Map<Long, PhysicalBody> byID = new java.util.HashMap<>();
        for (PhysicalBody body : bodies) {
            if (byID.put(body.getID(), body) != null) {
                throw new IllegalArgumentException("Duplicate physical body ID " + body.getID());
            }
        }
        for (PhysicalBody body : bodies) {
            if (body.pendingReferenceFrameID < 0) {
                continue;
            }
            PhysicalBody parent = byID.get(body.pendingReferenceFrameID);
            if (parent == null) {
                throw new IllegalArgumentException("Missing reference-frame owner " + body.pendingReferenceFrameID + " for body " + body.getID());
            }
            if (parent == body) {
                throw new IllegalArgumentException("A body cannot reference its own coordinate frame");
            }
            if (parent.getIdentification() != body.getIdentification()) {
                throw new IllegalArgumentException("Reference frames cannot cross GameState identity allocators");
            }
            body.restoreReferenceFrame(parent.coordinateFrame);
        }
        for (PhysicalBody body : bodies) body.coordinateFrame.validateHierarchy();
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
    public Collider getCollider() {
        return collider;
    }

    /**
     * Attaches a body-owned collider, or disables collisions with null; mass
     * and rendering are unchanged.
     */
    public void setCollider(final Collider collider) {
        if (collider == this.collider) {
            return;
        }
        if (collider != null) {
            collider.attach(this);
        }
        if (this.collider != null) {
            this.collider.detach();
        }
        this.collider = collider;
    }

    /**
     * Returns an independent snapshot of the stored heading, initially zero
     * radians.
     */
    public Angle2D getHeading() {
        if (referenceFrame == ReferenceFrame.universe()) {
            return new Angle2D(heading.getCos(), heading.getSin());
        }
        Angle2D worldHeading = new Angle2D();
        referenceFrame.transformHeadingTo(ReferenceFrame.universe(), heading, worldHeading);
        return worldHeading;
    }

    /**
     * Copies the heading into the stable owned instance without changing motion.
     */
    public void setHeading(final Angle2D heading) {
        if (referenceFrame == ReferenceFrame.universe()) {
            this.heading.setHeading(heading.getCos(), heading.getSin());
            return;
        }
        ReferenceFrame.universe().transformHeadingTo(referenceFrame, heading, this.heading);
    }

    /** Sets orientation relative to the assigned parent frame. */
    public void setLocalHeading(double radians) {
        heading.setAngle(radians);
    }

    /**
     * Returns the current inertial mass in kilograms, used for integration and
     * barycenters.
     */
    @Override
    public double getMass() {
        return mass;
    }

    /** Returns this component's optional structural integrity state, or null when damage is disabled. */
    public StructuralIntegrity getStructuralIntegrity() {
        return structuralIntegrity;
    }

    /** Configures this body as one damageable structural component. */
    public void setStructuralIntegrity(StructuralIntegrity structuralIntegrity) {
        this.structuralIntegrity = java.util.Objects.requireNonNull(structuralIntegrity, "structuralIntegrity");
    }

    /** Returns the body's moment of inertia about its center of mass, in kg m². */
    public double getMomentOfInertia() {
        return momentOfInertia;
    }

    /** Defines the uniformly occupied mass region independently of the collision proxy. Position remains the world center of mass. */
    public void setMassGeometry(Geometry geometry) {
        MassProperties properties = java.util.Objects.requireNonNull(geometry, "geometry").massProperties(mass);
        massGeometry = geometry;
        centerOfMass = properties.centerOfMass();
        momentOfInertia = properties.momentOfInertia();
    }

    /** Returns the local mass geometry, or null when inertia was set without geometry. */
    public Geometry getMassGeometry() {
        return massGeometry;
    }

    /** Returns the center of mass in the body's local shape coordinates. */
    public Point getCenterOfMass() {
        return centerOfMass;
    }

    /** Allows an explicit inertia override; the center of mass and geometry placement remain unchanged. */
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
        if (massGeometry != null) {
            setMomentOfInertia((momentOfInertia / this.mass) * mass);
        }
        this.mass = mass;
    }

    /** Returns angular velocity in radians per second relative to the universe frame. */
    public double getAngularVelocity() {
        if (referenceFrame == ReferenceFrame.universe()) {
            return angularVelocity;
        }
        return referenceFrame.getUniverseAngularVelocity() + angularVelocity;
    }

    /** Sets angular velocity in radians per second relative to the universe frame. */
    public void setAngularVelocity(double angularVelocity) {
        if (referenceFrame == ReferenceFrame.universe()) {
            this.angularVelocity = angularVelocity;
            return;
        }
        this.angularVelocity = angularVelocity - referenceFrame.getUniverseAngularVelocity();
    }

    /** Returns angular velocity relative to the assigned parent frame. */
    public double getLocalAngularVelocity() { return angularVelocity; }

    /** Sets angular velocity relative to the assigned parent frame. */
    public void setLocalAngularVelocity(double angularVelocity) { this.angularVelocity = angularVelocity; }

    /** Returns angular acceleration in radians per second squared relative to the universe frame. */
    public double getAngularAcceleration() {
        if (referenceFrame == ReferenceFrame.universe()) {
            return angularAcceleration;
        }
        return referenceFrame.getUniverseAngularAcceleration() + angularAcceleration;
    }

    /** Sets angular acceleration in radians per second squared relative to the universe frame. */
    public void setAngularAcceleration(double angularAcceleration) {
        if (referenceFrame == ReferenceFrame.universe()) {
            this.angularAcceleration = angularAcceleration;
            return;
        }
        this.angularAcceleration = angularAcceleration - referenceFrame.getUniverseAngularAcceleration();
    }

    /** Returns angular acceleration relative to the assigned parent frame. */
    public double getLocalAngularAcceleration() { return angularAcceleration; }

    /** Sets angular acceleration relative to the assigned parent frame. */
    public void setLocalAngularAcceleration(double angularAcceleration) { this.angularAcceleration = angularAcceleration; }

    /** Returns the currently accumulated torque about the center of mass, in newton meters. */
    public double getAccumulatedTorque() {
        return accumulatedTorque;
    }

    /** Replaces the prepared torque while temporarily sampling collision forces. */
    void setAccumulatedTorque(double torque) {
        accumulatedTorque = torque;
    }

    /** Adds signed torque in newton meters for the current force-preparation interval. */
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
        if (referenceFrame == ReferenceFrame.universe()) {
            return new Vec2(position.x, position.y);
        }
        return referenceFrame.toWorld(position);
    }

    /** Replaces position in meters; both components must be finite. */
    public void setPosition(final double x, final double y) {
        if (referenceFrame == ReferenceFrame.universe()) {
            position.x = x;
            position.y = y;
            return;
        }
        Vec2 local = referenceFrame.toLocal(new Vec2(x, y));
        position.x = local.x;
        position.y = local.y;
    }

    /** Returns body position relative to its assigned parent frame. */
    public Vec2 getLocalPosition() { return new Vec2(position.x, position.y); }

    /** Replaces body position relative to its assigned parent frame. */
    public void setLocalPosition(double x, double y) {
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
        if (referenceFrame == ReferenceFrame.universe()) {
            return new Vec2(velocity.x, velocity.y);
        }
        return referenceFrame.transformVelocityTo(ReferenceFrame.universe(), position, velocity);
    }

    /** Replaces velocity in meters per second; both components must be finite. */
    public void setVelocity(final double x, final double y) {
        if (referenceFrame == ReferenceFrame.universe()) {
            velocity.x = x;
            velocity.y = y;
            return;
        }
        Vec2 local = ReferenceFrame.universe().transformVelocityTo(referenceFrame, getPosition(), new Vec2(x, y));
        velocity.x = local.x;
        velocity.y = local.y;
    }

    /** Returns velocity relative to the assigned parent frame. */
    public Vec2 getLocalVelocity() { return new Vec2(velocity.x, velocity.y); }

    /** Replaces velocity relative to the assigned parent frame. */
    public void setLocalVelocity(double x, double y) {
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
        if (referenceFrame == ReferenceFrame.universe()) {
            return new Vec2(acceleration.x, acceleration.y);
        }
        return referenceFrame.transformAccelerationTo(ReferenceFrame.universe(), position, velocity, acceleration);
    }

    /** Replaces the stored acceleration in meters per second squared. */
    public void setAcceleration(final double x, final double y) {
        if (referenceFrame == ReferenceFrame.universe()) {
            acceleration.x = x;
            acceleration.y = y;
            return;
        }
        Vec2 local = ReferenceFrame.universe().transformAccelerationTo(referenceFrame, getPosition(), getVelocity(), new Vec2(x, y));
        acceleration.x = local.x;
        acceleration.y = local.y;
    }

    /** Returns acceleration relative to the assigned parent frame. */
    public Vec2 getLocalAcceleration() { return new Vec2(acceleration.x, acceleration.y); }

    /** Replaces acceleration relative to the assigned parent frame. */
    public void setLocalAcceleration(double x, double y) {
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

    /** Adds the world-axis force in newtons without retaining the supplied mutable vector. */
    public void addForce(final Vec2 force) {
        addForce(force.x, force.y);
    }

    /** Applies a world-axis force at a world-axis displacement from the center of mass. */
    public void addForce(final Vec2 force, final Vec2 offset) {
        final double torque = offset.x * force.y - offset.y * force.x;
        addForce(force);
        accumulatedTorque += torque;
    }

    /** Applies an instantaneous world-axis impulse and its center-of-mass torque impulse. */
    public void applyImpulse(Vec2 impulse, Vec2 offset) {
        java.util.Objects.requireNonNull(impulse, "impulse");
        java.util.Objects.requireNonNull(offset, "offset");
        if (!Double.isFinite(impulse.x) || !Double.isFinite(impulse.y) || !Double.isFinite(offset.x) || !Double.isFinite(offset.y)) {
            throw new IllegalArgumentException("Impulse and offset must be finite");
        }
        Vec2 nextVelocity = getVelocity();
        nextVelocity.x += impulse.x / mass;
        nextVelocity.y += impulse.y / mass;
        setVelocity(nextVelocity);
        setAngularVelocity(getAngularVelocity() + (offset.x * impulse.y - offset.y * impulse.x) / momentOfInertia);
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
            return (float) body.getUniversePosition().x;
        }

        @Override
        public float getY() {
            return (float) body.getUniversePosition().y;
        }

        @Override
        public double getXDouble() {
            return body.getUniversePosition().x;
        }

        @Override
        public double getYDouble() {
            return body.getUniversePosition().y;
        }
    }

    /**
     * Returns the live mutable heading, which remains the same instance across
     * setHeading calls.
     */
    public Angle2D getHeadingRef() {
        return this.heading;
    }

    /** Returns the body's inertial position; the result does not alias stored local state. */
    public Vec2 getUniversePosition() { return getPosition(); }

    /** Sets the body's inertial position. */
    public void setUniversePosition(Vec2 position) { setPosition(position); }

    /** Returns the body's inertial velocity. */
    public Vec2 getUniverseVelocity() { return getVelocity(); }

    /** Sets the body's inertial velocity. */
    public void setUniverseVelocity(Vec2 velocity) { setVelocity(velocity); }

    /** Returns the body's inertial acceleration. */
    public Vec2 getUniverseAcceleration() { return getAcceleration(); }

    /** Sets the body's inertial acceleration. */
    public void setUniverseAcceleration(Vec2 acceleration) { setAcceleration(acceleration); }

    /** Returns the body's inertial orientation, independent of its parent frame. */
    public Angle2D getUniverseHeading() { return getHeading(); }

    /** Sets the body's inertial orientation. */
    public void setUniverseHeading(Angle2D heading) { setHeading(heading); }

    /** Returns the live acceleration stored relative to the parent frame. */
    public Vec2 getAccelerationRef() {
        return this.acceleration;
    }

    /** Returns the live velocity stored relative to the parent frame. */
    public Vec2 getVelocityRef() {
        return this.velocity;
    }

    /** Returns the live position stored relative to the parent frame. */
    public Vec2 getPositionRef() {
        return this.position;
    }

    /** Returns the live position vector stored relative to the assigned parent frame. */
    public Vec2 getLocalPositionRef() { return position; }

    /** Returns the live velocity vector stored relative to the assigned parent frame. */
    public Vec2 getLocalVelocityRef() { return velocity; }

    /** Returns the live acceleration vector stored relative to the assigned parent frame. */
    public Vec2 getLocalAccelerationRef() { return acceleration; }

    /** Returns the live heading stored relative to the assigned parent frame. */
    public Angle2D getLocalHeadingRef() { return heading; }

    /** Returns the live mutable accumulated force in world axes, in newtons. */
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
            data.put("ReferenceFrameID", object.referenceFrame.getOwnerID());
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
            if (object.massGeometry != null) {
                data.put("MassGeometry", GeometryCodec.INSTANCE.serialize(object.massGeometry));
            }
            data.put("AngularVelocity", object.angularVelocity);
            data.put("AngularAcceleration", object.angularAcceleration);
            data.put("AccumulatedTorque", object.accumulatedTorque);
            if (object.structuralIntegrity != null) {
                data.put("StructuralIntegrity", object.structuralIntegrity.serialize());
            }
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
                body.setCollider(collider.asObject(Collider.class));
            }
            body.setHeading(data.get("Heading").asObject(Angle2D.class));
            body.setPosition(data.get("Position").asObject(Vec2.class));
            body.setVelocity(data.get("Velocity").asObject(Vec2.class));
            body.setAcceleration(data.get("Acceleration").asObject(Vec2.class));
            if (data.children().containsKey("ReferenceFrameID")) {
                body.pendingReferenceFrameID = data.get("ReferenceFrameID").asLong();
            }
            Vec2 force = data.get("AccumulatedForce").asObject(Vec2.class);
            body.accumulatedForce.x = force.x;
            body.accumulatedForce.y = force.y;
            if (data.children().containsKey("MassGeometry")) {
                body.setMassGeometry(data.get("MassGeometry").asObject(Geometry.class));
            }
            body.setMomentOfInertia(data.get("MomentOfInertia").asDouble());
            body.angularVelocity = data.get("AngularVelocity").asDouble();
            body.angularAcceleration = data.get("AngularAcceleration").asDouble();
            body.accumulatedTorque = data.get("AccumulatedTorque").asDouble();
            if (data.children().containsKey("StructuralIntegrity")) {
                body.structuralIntegrity = StructuralIntegrity.deserialize(data.get("StructuralIntegrity"));
            }
            return body;
        }
    }
}
