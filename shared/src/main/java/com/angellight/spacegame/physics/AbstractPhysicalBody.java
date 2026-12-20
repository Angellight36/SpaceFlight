package com.angellight.spacegame.physics;

import java.util.Objects;
import com.angellight.engine.geometry.PositionView;
import com.angellight.spacegame.ID;
import com.angellight.spacegame.IDGenerator;
import com.angellight.spacegame.IdentityRegistry;
import com.angellight.spacegame.geometry.Geometry;
import com.angellight.spacegame.geometry.GeometryMassProperties;
import com.angellight.spacegame.math.InertiaTensor;
import com.angellight.spacegame.math.Quaternion;
import com.angellight.spacegame.math.Vec3;
import com.angellight.spacegame.math.VectorMath;

/** Shared rigid-body state and load accumulation. State is relative to the immediate parent. */
public abstract class AbstractPhysicalBody implements PhysicalBody, OrbitalBody {
    private final ID id;
    private final IDGenerator identification;
    private final FrameHierarchy hierarchy = new FrameHierarchy();
    private IdentityRegistry identities;
    private final Vec3 position = new Vec3(0, 0, 0);
    private final Vec3 velocity = new Vec3(0, 0, 0);
    private final Vec3 acceleration = new Vec3(0, 0, 0);
    private final Quaternion orientation = new Quaternion();
    private final Vec3 loadWork = new Vec3(0, 0, 0), leverWork = new Vec3(0, 0, 0);
    private final Vec3 omega = new Vec3(0, 0, 0);
    private final Vec3 alpha = new Vec3(0, 0, 0);
    private final Vec3 force = new Vec3(0, 0, 0);
    private final Vec3 torque = new Vec3(0, 0, 0);
    private final Vec3 impulse = new Vec3(0, 0, 0);
    private final Vec3 angularImpulse = new Vec3(0, 0, 0);
    private Vec3 center = new Vec3(0, 0, 0);
    private double mass;
    private InertiaTensor inertia = InertiaTensor.diagonal(1, 1, 1);
    private Geometry massGeometry;
    private double restitution;
    private double friction;
    private long stateRevision;
    private long definitionRevision;

    protected AbstractPhysicalBody(IDGenerator identification, double mass) {
        this(identification, mass, identification.nextID());
    }

    protected AbstractPhysicalBody(IDGenerator identification, double mass, long restoredID) {
        this.identification = Objects.requireNonNull(identification, "identification");
        id = new ID(identification.requireIssued(restoredID));
        setMass(mass);
    }

    public final IDGenerator getIdentification() { return identification; }
    @Override public final ID getID() { return id; }
    @Override public final FrameHierarchy getFrameHierarchy() { return hierarchy; }
    public final void bindIdentityRegistry(IdentityRegistry identities) { this.identities = Objects.requireNonNull(identities, "identities"); }

    @Override public final Vec3 getPosition() { return new Vec3(position); }
    @Override public final void getPosition(Vec3 output) { output.set(position); }
    @Override public final void setPosition(Vec3 value) { position.set(value); stateRevision++; }
    @Override public final Quaternion getOrientation() { return new Quaternion(orientation); }
    @Override public final void getOrientation(Quaternion output) { output.set(orientation); }
    @Override public final void setOrientation(Quaternion value) { orientation.set(value); stateRevision++; }
    @Override public final Vec3 getVelocity() { return new Vec3(velocity); }
    @Override public final void getVelocity(Vec3 output) { output.set(velocity); }
    @Override public final void setVelocity(Vec3 value) { velocity.set(value); stateRevision++; }
    @Override public final Vec3 getAcceleration() { return new Vec3(acceleration); }
    @Override public final void getAcceleration(Vec3 output) { output.set(acceleration); }
    @Override public final void setAcceleration(Vec3 value) { acceleration.set(value); stateRevision++; }
    @Override public final Vec3 getAngularVelocity() { return new Vec3(omega); }
    @Override public final void getAngularVelocity(Vec3 output) { output.set(omega); }
    @Override public final void setAngularVelocity(Vec3 value) { omega.set(value); stateRevision++; }
    @Override public final Vec3 getAngularAcceleration() { return new Vec3(alpha); }
    @Override public final void getAngularAcceleration(Vec3 output) { output.set(alpha); }
    @Override public final void setAngularAcceleration(Vec3 value) { alpha.set(value); stateRevision++; }

    @Override public final double getMass() { return mass; }
    @Override public double getGravitationalMass() { return mass; }

    public final void setMass(double mass) {
        if (!(mass > 0) || !Double.isFinite(mass)) throw new IllegalArgumentException("Mass must be positive and finite");
        if (massGeometry != null) setProperties(massGeometry.massProperties(mass));
        this.mass = mass;
        stateRevision++;
        definitionRevision++;
    }

    @Override public final Vec3 getCenterOfMass() { return new Vec3(center); }
    @Override public final void getCenterOfMass(Vec3 output) { output.set(center); }
    @Override public final InertiaTensor getInertiaTensor() { return inertia; }

    public final void setInertiaTensor(InertiaTensor tensor) {
        inertia = Objects.requireNonNull(tensor, "tensor");
        stateRevision++;
        definitionRevision++;
    }

    protected final void setCenterOfMass(Vec3 value) {
        center = new Vec3(value);
        stateRevision++;
        definitionRevision++;
    }

    public final void setMassGeometry(Geometry geometry) {
        GeometryMassProperties properties = Objects.requireNonNull(geometry, "geometry").massProperties(mass);
        massGeometry = geometry;
        setProperties(properties);
        stateRevision++;
        definitionRevision++;
    }

    private void setProperties(GeometryMassProperties properties) {
        center = properties.centerOfMass().vector();
        inertia = properties.inertia();
    }

    public final Geometry getMassGeometry() { return massGeometry; }
    public final long getStateRevision() { return stateRevision; }
    public final long getDefinitionRevision() { return definitionRevision; }
    final void markStateChanged() { stateRevision++; }

    @Override public final void applyForce(Vec3 local) {
        orientation.rotate(local, loadWork);
        VectorMath.add(force, loadWork, force);
    }

    @Override public final void applyForce(Vec3 local, Vec3 point) {
        applyForce(local);
        VectorMath.subtract(point, center, leverWork);
        Vec3.cross(leverWork, local, leverWork);
        applyTorque(leverWork);
    }

    @Override public final void applyTorque(Vec3 local) {
        orientation.rotate(local, loadWork);
        VectorMath.add(torque, loadWork, torque);
    }

    @Override public final Vec3 getAccumulatedForce() { return new Vec3(force); }
    @Override public final void getAccumulatedForce(Vec3 output) { output.set(force); }
    @Override public final void getAccumulatedTorque(Vec3 output) { output.set(torque); }
    @Override public final Vec3 getAccumulatedTorque() { return new Vec3(torque); }
    @Override public final void clearForces() { force.set(0, 0, 0); torque.set(0, 0, 0); }

    @Override public final void applyImpulse(Vec3 local) {
        orientation.rotate(local, loadWork);
        VectorMath.add(impulse, loadWork, impulse);
    }

    @Override public final void applyImpulse(Vec3 local, Vec3 point) {
        applyImpulse(local);
        VectorMath.subtract(point, center, leverWork);
        Vec3.cross(leverWork, local, leverWork);
        applyAngularImpulse(leverWork);
    }

    @Override public final void applyAngularImpulse(Vec3 local) {
        orientation.rotate(local, loadWork);
        VectorMath.add(angularImpulse, loadWork, angularImpulse);
    }

    @Override public final Vec3 getAccumulatedImpulse() { return new Vec3(impulse); }
    @Override public final void getAccumulatedImpulse(Vec3 output) { output.set(impulse); }
    @Override public final void getAccumulatedAngularImpulse(Vec3 output) { output.set(angularImpulse); }
    @Override public final Vec3 getAccumulatedAngularImpulse() { return new Vec3(angularImpulse); }
    @Override public final void clearImpulses() { impulse.set(0, 0, 0); angularImpulse.set(0, 0, 0); }

    @Override public final double getRestitutionCoefficient() { return restitution; }
    @Override public final void setRestitutionCoefficient(double value) {
        if (!Double.isFinite(value) || value < 0 || value > 1) throw new IllegalArgumentException("Restitution must be between zero and one");
        restitution = value;
        definitionRevision++;
    }
    @Override public final double getFrictionCoefficient() { return friction; }
    @Override public final void setFrictionCoefficient(double value) {
        if (!Double.isFinite(value) || value < 0) throw new IllegalArgumentException("Friction must be nonnegative and finite");
        friction = value;
        definitionRevision++;
    }

    public final Vec3 getUniversePosition() { return isUnbound() ? getPosition() : ReferenceFrameTransform.capture(this, identities).origin(); }
    public final Vec3 getUniverseVelocity() { return isUnbound() ? getVelocity() : ReferenceFrameTransform.capture(this, identities).velocity(); }
    public final Vec3 getUniverseAcceleration() { return isUnbound() ? getAcceleration() : ReferenceFrameTransform.capture(this, identities).acceleration(); }
    public final Quaternion getUniverseOrientation() { return isUnbound() ? getOrientation() : ReferenceFrameTransform.capture(this, identities).orientation(); }
    public final Vec3 getUniverseCenterOfMassPosition() {
        if (isUnbound()) return getCenterOfMassPosition();
        Vec3 output = new Vec3(0, 0, 0);
        pose().transformPosition(center, output);
        return output;
    }
    public final Vec3 getUniverseCenterOfMassVelocity() {
        if (isUnbound()) return getCenterOfMassVelocity();
        Vec3 output = new Vec3(0, 0, 0);
        motion().transformVelocity(center, output, output);
        return output;
    }
    public final Vec3 getUniverseCenterOfMassAcceleration() {
        if (isUnbound()) return getCenterOfMassAcceleration();
        Vec3 output = new Vec3(0, 0, 0);
        motion().transformAcceleration(center, output, output, output);
        return output;
    }
    @Override public final Vec3 getOrbitalPosition() { return getUniverseCenterOfMassPosition(); }
    @Override public final Vec3 getOrbitalVelocity() { return getUniverseCenterOfMassVelocity(); }

    @Override public final void setOrbitalVelocity(Vec3 value) {
        Vec3 centerVelocity = new Vec3(value);
        if (!isUnbound() && getParentID() != null) {
            ImmutableReferenceFrame parent = identities.require(getParentID(), ImmutableReferenceFrame.class);
            KinematicTransform transform = new KinematicTransform();
            ReferenceFrameTransform.resolveKinematicToRoot(parent, identities, transform);
            Vec3 carrier = new Vec3(0, 0, 0);
            transform.transformVelocity(getCenterOfMassPosition(), carrier, carrier);
            centerVelocity = VectorMath.subtract(centerVelocity, carrier);
            transform.inverseTransformDirection(centerVelocity, centerVelocity);
        }
        setVelocity(VectorMath.subtract(centerVelocity, VectorMath.cross(omega, orientation.rotate(center))));
    }

    private boolean isUnbound() {
        if (identities == null && getParentID() != null) throw new IllegalStateException("Register the body before resolving its frame");
        return identities == null;
    }
    private SpatialTransform pose() {
        SpatialTransform result = new SpatialTransform();
        ReferenceFrameTransform.resolveSpatialToRoot(this, identities, result);
        return result;
    }
    private KinematicTransform motion() {
        KinematicTransform result = new KinematicTransform();
        ReferenceFrameTransform.resolveKinematicToRoot(this, identities, result);
        return result;
    }
}
