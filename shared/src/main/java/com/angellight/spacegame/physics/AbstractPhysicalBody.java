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
    private final FrameHierarchy frameHierarchy = new FrameHierarchy();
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
    private final Vec2 accumulatedImpulse = new Vec2(0, 0);
    private double accumulatedAngularImpulse;
    private final Vec2 accumulatedDisplacement = new Vec2(0, 0);
    private double accumulatedAngularDisplacement;
    private double restitutionCoefficient;
    private double frictionCoefficient;
    private long stateRevision;
    private long definitionRevision;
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
    public final FrameHierarchy getFrameHierarchy() {
        return frameHierarchy;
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
    public final void getPosition(Vec2 output) {
        output.x = position.x;
        output.y = position.y;
    }

    @Override
    public final void setPosition(Vec2 position) {
        copyFinite(position, this.position, "position");
        stateRevision++;
    }

    @Override
    public final Angle2D getOrientation() {
        return new Angle2D(orientation.getCos(), orientation.getSin());
    }

    @Override
    public final void getOrientation(Angle2D output) {
        output.setHeading(orientation);
    }

    @Override
    public final void setOrientation(Angle2D orientation) {
        Objects.requireNonNull(orientation, "orientation");
        if (!Double.isFinite(orientation.getTheta())) {
            throw new IllegalArgumentException("Orientation must be finite");
        }
        this.orientation.setHeading(orientation.getCos(), orientation.getSin());
        stateRevision++;
    }

    @Override
    public final Vec2 getVelocity() {
        return new Vec2(velocity.x, velocity.y);
    }

    @Override
    public final void getVelocity(Vec2 output) {
        output.x = velocity.x;
        output.y = velocity.y;
    }

    @Override
    public final void setVelocity(Vec2 velocity) {
        copyFinite(velocity, this.velocity, "velocity");
        stateRevision++;
    }

    @Override
    public final Vec2 getAcceleration() {
        return new Vec2(acceleration.x, acceleration.y);
    }

    @Override
    public final void getAcceleration(Vec2 output) {
        output.x = acceleration.x;
        output.y = acceleration.y;
    }

    @Override
    public final void setAcceleration(Vec2 acceleration) {
        copyFinite(acceleration, this.acceleration, "acceleration");
        stateRevision++;
    }

    @Override
    public final double getAngularVelocity() {
        return angularVelocity;
    }

    @Override
    public final void setAngularVelocity(double velocity) {
        requireFinite(velocity, "angular velocity");
        angularVelocity = velocity;
        stateRevision++;
    }

    @Override
    public final double getAngularAcceleration() {
        return angularAcceleration;
    }

    @Override
    public final void setAngularAcceleration(double acceleration) {
        requireFinite(acceleration, "angular acceleration");
        angularAcceleration = acceleration;
        stateRevision++;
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
        stateRevision++;
        definitionRevision++;
    }

    @Override
    public final Vec2 getCenterOfMass() {
        return new Vec2(centerOfMass.x, centerOfMass.y);
    }

    @Override
    public final void getCenterOfMass(Vec2 output) {
        output.x = centerOfMass.x;
        output.y = centerOfMass.y;
    }

    @Override
    public final double getMomentOfInertia() {
        return momentOfInertia;
    }

    public final void setMomentOfInertia(double momentOfInertia) {
        requirePositiveFinite(momentOfInertia, "moment of inertia");
        this.momentOfInertia = momentOfInertia;
        stateRevision++;
        definitionRevision++;
    }

    public final void setMassGeometry(Geometry geometry) {
        GeometryMassProperties properties = Objects.requireNonNull(geometry, "geometry").massProperties(mass);
        massGeometry = geometry;
        centerOfMass = new Vec2(properties.centerOfMass().x(), properties.centerOfMass().y());
        momentOfInertia = properties.momentOfInertia();
        stateRevision++;
        definitionRevision++;
    }

    /** {@return the revision used to detect external state changes at the native-physics boundary} */
    public final long getStateRevision() {
        return stateRevision;
    }

    /** {@return the revision of mass, shape-center and material properties} */
    public final long getDefinitionRevision() {
        return definitionRevision;
    }

    /** Marks a reference-frame change that may have changed this body's root-space pose. */
    final void markStateChanged() {
        stateRevision++;
    }

    protected final void setCenterOfMass(Vec2 centerOfMass) {
        Objects.requireNonNull(centerOfMass, "centerOfMass");
        requireFinite(centerOfMass.x, "centerOfMass.x");
        requireFinite(centerOfMass.y, "centerOfMass.y");
        this.centerOfMass = new Vec2(centerOfMass.x, centerOfMass.y);
        stateRevision++;
        definitionRevision++;
    }

    public final Geometry getMassGeometry() {
        return massGeometry;
    }

    @Override
    public final void applyForce(Vec2 force) {
        Objects.requireNonNull(force, "force");
        requireFinite(force.x, "force.x");
        requireFinite(force.y, "force.y");
        accumulatedForce.x += orientation.rotateX(force.x, force.y);
        accumulatedForce.y += orientation.rotateY(force.x, force.y);
    }

    @Override
    public final void applyForce(Vec2 force, Vec2 applicationPosition) {
        Objects.requireNonNull(force, "force");
        Objects.requireNonNull(applicationPosition, "applicationPosition");
        requireFinite(force.x, "force.x");
        requireFinite(force.y, "force.y");
        requireFinite(applicationPosition.x, "position.x");
        requireFinite(applicationPosition.y, "position.y");
        accumulatedForce.x += orientation.rotateX(force.x, force.y);
        accumulatedForce.y += orientation.rotateY(force.x, force.y);
        accumulatedTorque += (applicationPosition.x - centerOfMass.x) * force.y - (applicationPosition.y - centerOfMass.y) * force.x;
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
    public final void getAccumulatedForce(Vec2 output) {
        output.x = accumulatedForce.x;
        output.y = accumulatedForce.y;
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

    @Override
    public final void applyImpulse(Vec2 impulse) {
        Objects.requireNonNull(impulse, "impulse");
        requireFinite(impulse.x, "impulse.x");
        requireFinite(impulse.y, "impulse.y");
        accumulatedImpulse.x += orientation.rotateX(impulse.x, impulse.y);
        accumulatedImpulse.y += orientation.rotateY(impulse.x, impulse.y);
    }

    @Override
    public final void applyImpulse(Vec2 impulse, Vec2 applicationPosition) {
        Objects.requireNonNull(impulse, "impulse");
        Objects.requireNonNull(applicationPosition, "applicationPosition");
        requireFinite(impulse.x, "impulse.x");
        requireFinite(impulse.y, "impulse.y");
        requireFinite(applicationPosition.x, "position.x");
        requireFinite(applicationPosition.y, "position.y");
        accumulatedImpulse.x += orientation.rotateX(impulse.x, impulse.y);
        accumulatedImpulse.y += orientation.rotateY(impulse.x, impulse.y);
        accumulatedAngularImpulse += (applicationPosition.x - centerOfMass.x) * impulse.y - (applicationPosition.y - centerOfMass.y) * impulse.x;
    }

    @Override
    public final void applyAngularImpulse(double angularImpulse) {
        requireFinite(angularImpulse, "angularImpulse");
        accumulatedAngularImpulse += angularImpulse;
    }

    @Override
    public final Vec2 getAccumulatedImpulse() {
        return new Vec2(accumulatedImpulse.x, accumulatedImpulse.y);
    }

    @Override
    public final void getAccumulatedImpulse(Vec2 output) {
        output.x = accumulatedImpulse.x;
        output.y = accumulatedImpulse.y;
    }

    @Override
    public final double getAccumulatedAngularImpulse() {
        return accumulatedAngularImpulse;
    }

    @Override
    public final void clearImpulses() {
        accumulatedImpulse.x = 0;
        accumulatedImpulse.y = 0;
        accumulatedAngularImpulse = 0;
    }

    @Override
    public final void applyDisplacement(Vec2 parentRelativeTranslation, double angularDisplacement) {
        Objects.requireNonNull(parentRelativeTranslation, "parentRelativeTranslation");
        requireFinite(parentRelativeTranslation.x, "displacement.x");
        requireFinite(parentRelativeTranslation.y, "displacement.y");
        requireFinite(angularDisplacement, "angularDisplacement");
        accumulatedDisplacement.x += parentRelativeTranslation.x;
        accumulatedDisplacement.y += parentRelativeTranslation.y;
        accumulatedAngularDisplacement += angularDisplacement;
    }

    @Override
    public final Vec2 getAccumulatedDisplacement() {
        return new Vec2(accumulatedDisplacement.x, accumulatedDisplacement.y);
    }

    @Override
    public final double getAccumulatedAngularDisplacement() {
        return accumulatedAngularDisplacement;
    }

    @Override
    public final void clearDisplacements() {
        accumulatedDisplacement.x = 0;
        accumulatedDisplacement.y = 0;
        accumulatedAngularDisplacement = 0;
    }

    @Override
    public final double getRestitutionCoefficient() {
        return restitutionCoefficient;
    }

    @Override
    public final void setRestitutionCoefficient(double coefficient) {
        requireFinite(coefficient, "restitutionCoefficient");
        if (coefficient < 0 || coefficient > 1) {
            throw new IllegalArgumentException("Restitution coefficient must be between zero and one");
        }
        restitutionCoefficient = coefficient;
        definitionRevision++;
    }

    @Override
    public final double getFrictionCoefficient() {
        return frictionCoefficient;
    }

    @Override
    public final void setFrictionCoefficient(double coefficient) {
        requireFinite(coefficient, "frictionCoefficient");
        if (coefficient < 0) {
            throw new IllegalArgumentException("Friction coefficient cannot be negative");
        }
        frictionCoefficient = coefficient;
        definitionRevision++;
    }

    /** {@return the body origin in the root's coordinates} */
    public final Vec2 getUniversePosition() {
        if (isUnboundBody()) {
            return getPosition();
        }
        Vec2 output = new Vec2(0, 0);
        universePose().getTranslation(output);
        return output;
    }

    /** {@return the center of mass in the universe root axes} */
    public final Vec2 getUniverseCenterOfMassPosition() {
        if (isUnboundBody()) {
            return getCenterOfMassPosition();
        }
        Vec2 output = new Vec2(0, 0);
        universePose().transformPosition(centerOfMass, output);
        return output;
    }

    @Override
    public final Vec2 getOrbitalPosition() {
        return getUniverseCenterOfMassPosition();
    }

    /** {@return the origin's velocity in the root's coordinates} */
    public final Vec2 getUniverseVelocity() {
        if (isUnboundBody()) {
            return getVelocity();
        }
        Vec2 output = new Vec2(0, 0);
        universeMotion().getVelocity(output);
        return output;
    }

    /** {@return center-of-mass velocity in universe root axes} */
    public final Vec2 getUniverseCenterOfMassVelocity() {
        if (isUnboundBody()) {
            return getCenterOfMassVelocity();
        }
        Vec2 output = new Vec2(0, 0);
        universeMotion().transformVelocity(centerOfMass, output, output);
        return output;
    }

    @Override
    public final Vec2 getOrbitalVelocity() {
        return getUniverseCenterOfMassVelocity();
    }

    @Override
    public final void setOrbitalVelocity(Vec2 velocity) {
        Objects.requireNonNull(velocity, "velocity");
        Vec2 localCenterVelocity = new Vec2(velocity);
        if (!isUnboundBody() && getParentID() != null) {
            ImmutableReferenceFrame parent = identities.require(getParentID(), ImmutableReferenceFrame.class);
            KinematicTransform parentToRoot = new KinematicTransform();
            ReferenceFrameTransform.resolveKinematicToRoot(parent, identities, parentToRoot);
            Vec2 carrierVelocity = new Vec2(0, 0);
            parentToRoot.transformVelocity(getCenterOfMassPosition(), carrierVelocity, carrierVelocity);
            localCenterVelocity.x -= carrierVelocity.x;
            localCenterVelocity.y -= carrierVelocity.y;
            parentToRoot.inverseTransformDirection(localCenterVelocity, localCenterVelocity);
        }
        Vec2 centerOffset = orientation.rotate(centerOfMass);
        setVelocity(new Vec2(localCenterVelocity.x + angularVelocity * centerOffset.y, localCenterVelocity.y - angularVelocity * centerOffset.x));
    }

    /** {@return the origin's acceleration in the root's coordinates} */
    public final Vec2 getUniverseAcceleration() {
        if (isUnboundBody()) {
            return getAcceleration();
        }
        Vec2 output = new Vec2(0, 0);
        universeMotion().getAcceleration(output);
        return output;
    }

    /** {@return center-of-mass acceleration in universe root axes} */
    public final Vec2 getUniverseCenterOfMassAcceleration() {
        if (isUnboundBody()) {
            return getCenterOfMassAcceleration();
        }
        Vec2 output = new Vec2(0, 0);
        universeMotion().transformAcceleration(centerOfMass, output, output, output);
        return output;
    }

    /** {@return this body's orientation relative to the universe root axes} */
    public final Angle2D getUniverseHeading() {
        if (isUnboundBody()) {
            return getOrientation();
        }
        Angle2D heading = new Angle2D();
        universePose().getRotation(heading);
        return heading;
    }

    public final PositionView getPositionView() {
        return positionView;
    }

    private boolean isUnboundBody() {
        if (identities == null && getParentID() != null) {
            throw new IllegalStateException("Body must be registered before resolving its parent-relative state");
        }
        return identities == null;
    }

    private SpatialTransform universePose() {
        SpatialTransform transform = new SpatialTransform();
        ReferenceFrameTransform.resolveSpatialToRoot(this, identities, transform);
        return transform;
    }

    private KinematicTransform universeMotion() {
        KinematicTransform transform = new KinematicTransform();
        ReferenceFrameTransform.resolveKinematicToRoot(this, identities, transform);
        return transform;
    }

    private static void copyFinite(Vec2 source, Vec2 destination, String property) {
        Objects.requireNonNull(source, property);
        if (!Double.isFinite(source.x)) {
            throw new IllegalArgumentException(property + ".x must be finite");
        }
        if (!Double.isFinite(source.y)) {
            throw new IllegalArgumentException(property + ".y must be finite");
        }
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
