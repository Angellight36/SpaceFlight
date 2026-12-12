package com.angellight.spacegame.physics;

import java.util.Objects;

import com.angellight.engine.geometry.PositionView;
import com.angellight.spacegame.ID;
import com.angellight.spacegame.IDGenerator;
import com.angellight.spacegame.IdentityRegistry;
import com.angellight.spacegame.Identification;
import com.angellight.spacegame.geometry.Geometry;
import com.angellight.spacegame.geometry.GeometryMassProperties;
import com.angellight.spacegame.geometry.Point;
import com.angellight.spacegame.math.Angle2D;
import com.angellight.spacegame.math.Vec2;

/** Shared local state, mass properties and force accumulation for physical entities. */
public abstract class AbstractPhysicalBody implements PhysicalBody, OrbitalBody {
    private final ID id;
    private final IDGenerator identification;
    private ID parentID;
    private IdentityRegistry identities;
    private final Vec2 position = new Vec2(0, 0);
    private final Vec2 velocity = new Vec2(0, 0);
    private final Vec2 acceleration = new Vec2(0, 0);
    private final Angle2D orientation = new Angle2D();
    private double angularVelocity;
    private double angularAcceleration;
    private Vec2 centerOfMass = new Vec2(0, 0);
    private double mass;
    private double momentOfInertia = 1;
    private Geometry massGeometry;
    private final Vec2 accumulatedForce = new Vec2(0, 0);
    private double accumulatedTorque;
    private final PositionView positionView = new RenderPosition(this);

    protected AbstractPhysicalBody(IDGenerator identification, double mass) {
        this.identification = Objects.requireNonNull(identification, "identification");
        id = new ID(identification.nextID());
        setMass(mass);
    }

    protected AbstractPhysicalBody(IDGenerator identification, double mass, long restoredID) {
        this.identification = Objects.requireNonNull(identification, "identification");
        id = new ID(identification.requireIssued(restoredID));
        setMass(mass);
    }

    /** {@return the allocator that issued this entity's identity} */
    public final IDGenerator getIdentification() {
        return identification;
    }

    @Override
    public final ID getID() {
        return id;
    }

    @Override
    public final ID getParentID() {
        return parentID;
    }

    @Override
    public final void setParentIDRaw(ID parentID) {
        this.parentID = parentID;
    }

    /** Binds identified frame resolution when this body joins a universe. */
    public final void bindIdentityRegistry(IdentityRegistry identities) {
        this.identities = Objects.requireNonNull(identities, "identities");
    }

    @Override
    public final Vec2 getPosition() {
        return new Vec2(position.x, position.y);
    }

    @Override
    public final void setPosition(Vec2 position) {
        copyFinite(position, this.position, "position");
    }

    @Override
    public final Angle2D getOrientation() {
        return new Angle2D(orientation.getCos(), orientation.getSin());
    }

    @Override
    public final void setOrientation(Angle2D orientation) {
        Objects.requireNonNull(orientation, "orientation");
        if (!Double.isFinite(orientation.getTheta())) {
            throw new IllegalArgumentException("Orientation must be finite");
        }
        this.orientation.setHeading(orientation.getCos(), orientation.getSin());
    }

    @Override
    public final Vec2 getVelocity() {
        return new Vec2(velocity.x, velocity.y);
    }

    @Override
    public final void setVelocity(Vec2 velocity) {
        copyFinite(velocity, this.velocity, "velocity");
    }

    @Override
    public final Vec2 getAcceleration() {
        return new Vec2(acceleration.x, acceleration.y);
    }

    @Override
    public final void setAcceleration(Vec2 acceleration) {
        copyFinite(acceleration, this.acceleration, "acceleration");
    }

    @Override
    public final double getAngularVelocity() {
        return angularVelocity;
    }

    @Override
    public final void setAngularVelocity(double velocity) {
        requireFinite(velocity, "angular velocity");
        angularVelocity = velocity;
    }

    @Override
    public final double getAngularAcceleration() {
        return angularAcceleration;
    }

    @Override
    public final void setAngularAcceleration(double acceleration) {
        requireFinite(acceleration, "angular acceleration");
        angularAcceleration = acceleration;
    }

    @Override
    public final double getMass() {
        return mass;
    }

    /** Ordinary physical bodies use inertial mass for gravity. */
    public double getGravitationalMass() {
        return mass;
    }

    public final void setMass(double mass) {
        requirePositiveFinite(mass, "mass");
        if (massGeometry != null) {
            GeometryMassProperties properties = massGeometry.massProperties(mass);
            centerOfMass = new Vec2(properties.centerOfMass().x(), properties.centerOfMass().y());
            momentOfInertia = properties.momentOfInertia();
        }
        this.mass = mass;
    }

    @Override
    public final Vec2 getCenterOfMass() {
        return new Vec2(centerOfMass.x, centerOfMass.y);
    }

    @Override
    public final double getMomentOfInertia() {
        return momentOfInertia;
    }

    public final void setMomentOfInertia(double momentOfInertia) {
        requirePositiveFinite(momentOfInertia, "moment of inertia");
        this.momentOfInertia = momentOfInertia;
    }

    public final void setMassGeometry(Geometry geometry) {
        GeometryMassProperties properties = Objects.requireNonNull(geometry, "geometry").massProperties(mass);
        massGeometry = geometry;
        centerOfMass = new Vec2(properties.centerOfMass().x(), properties.centerOfMass().y());
        momentOfInertia = properties.momentOfInertia();
    }

    protected final void setCenterOfMass(Vec2 centerOfMass) {
        Objects.requireNonNull(centerOfMass, "centerOfMass");
        requireFinite(centerOfMass.x, "centerOfMass.x");
        requireFinite(centerOfMass.y, "centerOfMass.y");
        this.centerOfMass = new Vec2(centerOfMass.x, centerOfMass.y);
    }

    public final Geometry getMassGeometry() {
        return massGeometry;
    }

    @Override
    public final void applyForce(Vec2 force) {
        applyForce(force, getCenterOfMass());
    }

    @Override
    public final void applyForce(Vec2 force, Vec2 applicationPosition) {
        Objects.requireNonNull(force, "force");
        Objects.requireNonNull(applicationPosition, "applicationPosition");
        requireFinite(force.x, "force.x");
        requireFinite(force.y, "force.y");
        requireFinite(applicationPosition.x, "position.x");
        requireFinite(applicationPosition.y, "position.y");
        Vec2 parentForce = new Vec2(orientation.rotateX(force.x, force.y), orientation.rotateY(force.x, force.y));
        accumulatedForce.x += parentForce.x;
        accumulatedForce.y += parentForce.y;
        Vec2 center = getCenterOfMass();
        accumulatedTorque += (applicationPosition.x - center.x) * force.y - (applicationPosition.y - center.y) * force.x;
    }

    @Override
    public final void applyTorque(double torque) {
        requireFinite(torque, "torque");
        accumulatedTorque += torque;
    }

    @Override
    public final Vec2 getAccumulatedForce() {
        return new Vec2(accumulatedForce.x, accumulatedForce.y);
    }

    @Override
    public final double getAccumulatedTorque() {
        return accumulatedTorque;
    }

    @Override
    public final void clearForces() {
        accumulatedForce.x = 0;
        accumulatedForce.y = 0;
        accumulatedTorque = 0;
    }

    /** {@return the center of mass in parent-relative coordinates} */
    public final Vec2 getUniversePosition() {
        return getUniverseState().origin();
    }

    /** {@return the center of mass in the universe root axes} */
    public final Vec2 getUniverseCenterOfMassPosition() {
        ReferenceFrameTransform.State state = getUniverseState();
        Vec2 offset = rotate(new Angle2D(state.orientation()), getCenterOfMass());
        return new Vec2(state.origin().x + offset.x, state.origin().y + offset.y);
    }

    @Override
    public final Vec2 getOrbitalPosition() {
        return getUniverseCenterOfMassPosition();
    }

    /** {@return center-of-mass velocity expressed in the universe root axes} */
    public final Vec2 getUniverseVelocity() {
        return getUniverseState().velocity();
    }

    /** {@return center-of-mass velocity in universe root axes} */
    public final Vec2 getUniverseCenterOfMassVelocity() {
        ReferenceFrameTransform.State state = getUniverseState();
        Vec2 offset = rotate(new Angle2D(state.orientation()), getCenterOfMass());
        return new Vec2(state.velocity().x - state.angularVelocity() * offset.y, state.velocity().y + state.angularVelocity() * offset.x);
    }

    @Override
    public final Vec2 getOrbitalVelocity() {
        return getUniverseCenterOfMassVelocity();
    }

    @Override
    public final void setOrbitalVelocity(Vec2 velocity) {
        Objects.requireNonNull(velocity, "velocity");
        ReferenceFrameTransform.State state = getUniverseState();
        Vec2 centerOffset = rotate(new Angle2D(state.orientation()), getCenterOfMass());
        Vec2 originVelocity = new Vec2(velocity.x + state.angularVelocity() * centerOffset.y,
                velocity.y - state.angularVelocity() * centerOffset.x);
        if (parentID == null) {
            setVelocity(originVelocity);
            return;
        }
        if (identities == null) {
            throw new IllegalStateException("Body must be registered before setting its inertial velocity");
        }
        java.util.List<ImmutableReferenceFrame> path = ReferenceFrameTransform.pathToRoot(this, identities);
        ImmutableReferenceFrame root = path.get(path.size() - 1);
        ImmutableReferenceFrame parent = identities.require(parentID, ImmutableReferenceFrame.class);
        Vec2 localVelocity = ReferenceFrameTransform.transformVelocity(root, parent, getUniversePosition(), originVelocity, identities);
        setVelocity(localVelocity);
    }

    /** {@return center-of-mass acceleration expressed in the universe root axes} */
    public final Vec2 getUniverseAcceleration() {
        return getUniverseState().acceleration();
    }

    /** {@return center-of-mass acceleration in universe root axes} */
    public final Vec2 getUniverseCenterOfMassAcceleration() {
        ReferenceFrameTransform.State state = getUniverseState();
        Vec2 offset = rotate(new Angle2D(state.orientation()), getCenterOfMass());
        double omega = state.angularVelocity();
        double alpha = state.angularAcceleration();
        return new Vec2(state.acceleration().x - alpha * offset.y - omega * omega * offset.x,
                state.acceleration().y + alpha * offset.x - omega * omega * offset.y);
    }

    /** {@return this body's orientation relative to the universe root axes} */
    public final Angle2D getUniverseHeading() {
        return new Angle2D(getUniverseState().orientation());
    }

    public final PositionView getPositionView() {
        return positionView;
    }

    private ReferenceFrameTransform.State getUniverseState() {
        if (identities == null) {
            if (parentID != null) {
                throw new IllegalStateException("Body must be registered before resolving its parent-relative state");
            }
            return new ReferenceFrameTransform.State(position, velocity, acceleration, orientation.getTheta(), angularVelocity, angularAcceleration);
        }
        return ReferenceFrameTransform.capture(this, identities);
    }

    private static Vec2 rotate(Angle2D angle, Vec2 vector) {
        return new Vec2(angle.rotateX(vector.x, vector.y), angle.rotateY(vector.x, vector.y));
    }

    private static void copyFinite(Vec2 source, Vec2 destination, String property) {
        Objects.requireNonNull(source, property);
        requireFinite(source.x, property + ".x");
        requireFinite(source.y, property + ".y");
        destination.x = source.x;
        destination.y = source.y;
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

    private static final class RenderPosition implements PositionView {
        private final AbstractPhysicalBody body;

        private RenderPosition(AbstractPhysicalBody body) {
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
}
