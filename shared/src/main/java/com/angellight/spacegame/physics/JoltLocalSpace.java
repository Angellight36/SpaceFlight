package com.angellight.spacegame.physics;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import com.angellight.spacegame.GameState;
import com.angellight.spacegame.construction.Component;
import com.angellight.spacegame.construction.Connection;
import com.angellight.spacegame.construction.PointConnection;
import com.angellight.spacegame.geometry.Geometry;
import com.angellight.spacegame.math.Quaternion;
import com.angellight.spacegame.math.InertiaTensor;
import com.angellight.spacegame.math.VectorMath;
import com.angellight.spacegame.math.Vec3;
import com.angellight.spacegame.world.CelestialBody;
import com.github.stephengold.joltjni.BodyCreationSettings;
import com.github.stephengold.joltjni.BodyInterface;
import com.github.stephengold.joltjni.BroadPhaseLayerInterfaceTable;
import com.github.stephengold.joltjni.ContactManifold;
import com.github.stephengold.joltjni.CustomContactListener;
import com.github.stephengold.joltjni.FixedConstraintSettings;
import com.github.stephengold.joltjni.HingeConstraintSettings;
import com.github.stephengold.joltjni.JobSystemThreadPool;
import com.github.stephengold.joltjni.Jolt;
import com.github.stephengold.joltjni.MassProperties;
import com.github.stephengold.joltjni.Mat44;
import com.github.stephengold.joltjni.ObjectLayerPairFilterTable;
import com.github.stephengold.joltjni.ObjectVsBroadPhaseLayerFilterTable;
import com.github.stephengold.joltjni.PhysicsSystem;
import com.github.stephengold.joltjni.PointConstraintSettings;
import com.github.stephengold.joltjni.Quat;
import com.github.stephengold.joltjni.RVec3;
import com.github.stephengold.joltjni.ShapeRefC;
import com.github.stephengold.joltjni.TempAllocatorMalloc;
import com.github.stephengold.joltjni.TwoBodyConstraint;
import com.github.stephengold.joltjni.enumerate.EActivation;
import com.github.stephengold.joltjni.enumerate.EAllowedDofs;
import com.github.stephengold.joltjni.enumerate.EConstraintSpace;
import com.github.stephengold.joltjni.enumerate.EMotionType;
import com.github.stephengold.joltjni.enumerate.EOverrideMassProperties;
import com.github.stephengold.joltjni.enumerate.EPhysicsUpdateError;

/** A transient Jolt world with inertial axes and a translating celestial-relative origin. */
final class JoltLocalSpace implements AutoCloseable {
    private static final int COLLIDABLE = 0;
    private static final int DYNAMIC = 1;
    private static final int NO_COLLISION = 2;
    private static final double AXIS_EPSILON = 1e-10;
    private static final Comparator<Binding> DEPTH_ORDER = new Comparator<Binding>() {
        @Override
        public int compare(Binding first, Binding second) {
            return Integer.compare(first.body.getDepth(), second.body.getDepth());
        }
    };

    private final GameState state;
    private final ImmutableReferenceFrame anchor;
    private final Vec3 origin;
    private final Vec3 originOffset = new Vec3(0, 0, 0);
    private final Vec3 drift = new Vec3(0, 0, 0);
    private final int capacity;
    private final PhysicsSystem world;
    private final BodyInterface bodies;
    private final ObjectLayerPairFilterTable filter;
    private final BroadPhaseLayerInterfaceTable layers;
    private final ObjectVsBroadPhaseLayerFilterTable broadFilter;
    private final ContactCounter contacts;
    private final JobSystemThreadPool jobs;
    private final TempAllocatorMalloc temporary;
    private final IdentityHashMap<PhysicalBody, Binding> bindings = new IdentityHashMap<>();
    private final IdentityHashMap<PhysicalBody, Boolean> wanted = new IdentityHashMap<>();
    private final ArrayList<Binding> ordered = new ArrayList<>();
    private final ArrayList<Binding> removed = new ArrayList<>();
    private final Map<Pair, Joint> joints = new HashMap<>();
    private final ArrayList<Pair> removedJoints = new ArrayList<>();
    private final KinematicTransform transform = new KinematicTransform();
    private final KinematicTransform anchorMotion = new KinematicTransform();
    private final SpatialTransform spatial = new SpatialTransform();
    private final Vec3 point = new Vec3(0, 0, 0);
    private final Vec3 velocity = new Vec3(0, 0, 0);
    private final Vec3 acceleration = new Vec3(0, 0, 0);
    private final Vec3 load = new Vec3(0, 0, 0);
    private final Vec3 impulse = new Vec3(0, 0, 0);
    private final Vec3 scratch = new Vec3(0, 0, 0);
    private final Vec3 anchorAcceleration = new Vec3(0, 0, 0);
    private final Vec3 originAcceleration = new Vec3(0, 0, 0);
    private final Vec3 torque = new Vec3(0, 0, 0), angularImpulse = new Vec3(0, 0, 0);
    private final Vec3 rootCenter = new Vec3(0, 0, 0), centerVelocity = new Vec3(0, 0, 0), rootOmega = new Vec3(0, 0, 0);
    private final Vec3 rootAlpha = new Vec3(0, 0, 0), relativeOmega = new Vec3(0, 0, 0), relativeAlpha = new Vec3(0, 0, 0);
    private final Vec3 relativeCenter = new Vec3(0, 0, 0), relativeVelocity = new Vec3(0, 0, 0), relativeAcceleration = new Vec3(0, 0, 0);
    private final Vec3 offset = new Vec3(0, 0, 0), originPosition = new Vec3(0, 0, 0), originVelocity = new Vec3(0, 0, 0), originAccelerationOutput = new Vec3(0, 0, 0);
    private final Vec3 work1 = new Vec3(0, 0, 0), work2 = new Vec3(0, 0, 0), work3 = new Vec3(0, 0, 0);
    private final Quaternion inverseRotation = new Quaternion();
    private final Quaternion rotation = new Quaternion();
    private final Quaternion anchorRotation = new Quaternion();
    private final RVec3 nativePosition = new RVec3();
    private final Quat nativeRotation = new Quat();
    private final com.github.stephengold.joltjni.Vec3 nativeVelocity = new com.github.stephengold.joltjni.Vec3();
    private final com.github.stephengold.joltjni.Vec3 nativeAngular = new com.github.stephengold.joltjni.Vec3();
    private boolean jointsDirty = true;
    private boolean closed;
    private boolean failed;
    private final Vec3 omega = new Vec3(0, 0, 0);
    private final Vec3 alpha = new Vec3(0, 0, 0);
    private long frameNanos;
    private long exportNanos;
    private long nativeNanos;

    JoltLocalSpace(GameState state, ImmutableReferenceFrame anchor, Vec3 origin, PhysicalBody reference, double seconds, int capacity, int maxPairs, int maxContacts, JobSystemThreadPool jobs, TempAllocatorMalloc temporary) {
        this.state = state;
        this.anchor = anchor;
        this.origin = new Vec3(origin);
        this.capacity = capacity;
        this.jobs = jobs;
        this.temporary = temporary;
        ReferenceFrameTransform.resolveKinematicToRoot(anchor, state.identities, anchorMotion);
        anchorMotion.getRotation(anchorRotation);
        anchorRotation.rotate(origin, originOffset);
        ReferenceFrameTransform.resolveKinematic(reference, anchor, state.identities, transform);
        transform.getTranslation(point);
        transform.getVelocity(velocity);
        Vec3 startOmega = VectorMath.subtract(anchorMotion.getAngularVelocity(), VectorMath.scale(anchorMotion.getAngularAcceleration(), seconds));
        anchorRotation.rotate(point, point);
        anchorRotation.rotate(velocity, velocity);
        drift.set(VectorMath.add(velocity, VectorMath.cross(startOmega, point)));
        ObjectLayerPairFilterTable newFilter = null;
        BroadPhaseLayerInterfaceTable newLayers = null;
        ObjectVsBroadPhaseLayerFilterTable newBroadFilter = null;
        PhysicsSystem newWorld = null;
        ContactCounter newContacts = null;
        try {
            newFilter = new ObjectLayerPairFilterTable(3);
            newFilter.enableCollision(COLLIDABLE, DYNAMIC);
            newFilter.enableCollision(DYNAMIC, DYNAMIC);
            newLayers = new BroadPhaseLayerInterfaceTable(3, 2);
            newLayers.mapObjectToBroadPhaseLayer(COLLIDABLE, 0);
            newLayers.mapObjectToBroadPhaseLayer(DYNAMIC, 0);
            newLayers.mapObjectToBroadPhaseLayer(NO_COLLISION, 1);
            newBroadFilter = new ObjectVsBroadPhaseLayerFilterTable(newLayers, 2, newFilter, 3);
            newContacts = new ContactCounter();
            newWorld = new PhysicsSystem();
            newWorld.init(capacity, 0, maxPairs, maxContacts, newLayers, newBroadFilter, newFilter);
            newWorld.setGravity(0, 0, 0);
            newWorld.setContactListener(newContacts);
            bodies = newWorld.getBodyInterface();
        } catch (RuntimeException | Error exception) {
            if (newWorld != null) newWorld.close();
            if (newContacts != null) newContacts.close();
            if (newBroadFilter != null) newBroadFilter.close();
            if (newLayers != null) newLayers.close();
            if (newFilter != null) newFilter.close();
            throw exception;
        }
        world = newWorld;
        contacts = newContacts;
        broadFilter = newBroadFilter;
        layers = newLayers;
        filter = newFilter;
    }

    ImmutableReferenceFrame anchor() {
        return anchor;
    }

    void origin(Vec3 output) {
        output.set(origin);
    }

    boolean canHold(int count) {
        return count <= capacity;
    }

    boolean contains(PhysicalBody body) {
        return bindings.containsKey(body);
    }

    int memberCount() {
        return ordered.size();
    }

    void connectionsChanged() {
        jointsDirty = true;
    }

    void hierarchyChanged() {
        ordered.sort(DEPTH_ORDER);
    }

    /** Updates membership without disturbing constraints whose endpoints remain in this world. */
    void setMembers(List<PhysicalBody> members, List<CelestialBody> proxies) {
        wanted.clear();
        for (PhysicalBody body : members) wanted.put(body, Boolean.TRUE);
        for (CelestialBody body : proxies) wanted.put(body, Boolean.TRUE);
        removed.clear();
        for (Binding binding : ordered) {
            if (!wanted.containsKey(binding.body)) removed.add(binding);
        }
        for (Binding binding : removed) removeBinding(binding);
        for (PhysicalBody body : members) addBinding(body);
        for (CelestialBody body : proxies) addBinding(body);
        ordered.sort(DEPTH_ORDER);
        jointsDirty = true;
    }

    private void addBinding(PhysicalBody body) {
        if (bindings.containsKey(body)) return;
        Binding binding = new Binding(body);
        bindings.put(body, binding);
        ordered.add(binding);
    }

    private void removeBinding(Binding binding) {
        removeJointsFor(binding.body.getID().getValue());
        destroyBody(binding);
        bindings.remove(binding.body);
        ordered.remove(binding);
    }

    /** Resolves frame acceleration before celestial motion and submits loads in local axes. */
    void prepare(double seconds) {
        requireOpen();
        updateAnchor(seconds);
        for (Binding binding : ordered) {
            updateDefinition(binding);
            if (binding.id == Jolt.cInvalidBodyId) createBody(binding);
            if (!binding.dynamic) continue;
            long revision = revision(binding.body);
            if (binding.revision != revision) {
                resetBody(binding);
                binding.revision = revision;
            }
            binding.previousVelocity.set(binding.velocity);
            binding.previousOmega.set(binding.omega);
            submitLoads(binding);
        }
        if (jointsDirty) syncJoints();
    }

    private void updateAnchor(double velocityAdvance) {
        long start = JoltPhysicsSpace.PROFILE ? System.nanoTime() : 0;
        ReferenceFrameTransform.resolveKinematicToRoot(anchor, state.identities, anchorMotion);
        anchorMotion.getRotation(anchorRotation);
        anchorMotion.getAcceleration(anchorAcceleration);
        anchorMotion.getAngularAcceleration(alpha);
        omega.set(VectorMath.subtract(anchorMotion.getAngularVelocity(), VectorMath.scale(alpha, velocityAdvance)));
        anchorRotation.inverseRotate(originOffset, origin);
        originAcceleration.set(anchorAcceleration);
        if (JoltPhysicsSpace.PROFILE) frameNanos += System.nanoTime() - start;
    }

    /** Advances the native world and exports parent-relative origin state in depth order. */
    void advance(double seconds) {
        requireOpen();
        originOffset.x += drift.x * seconds;
        originOffset.y += drift.y * seconds;
        originOffset.z += drift.z * seconds;
        updateAnchor(0);
        for (Binding binding : ordered) {
            if (!binding.dynamic) moveKinematic(binding, (float) seconds);
        }
        contacts.reset();
        long start = JoltPhysicsSpace.PROFILE ? System.nanoTime() : 0;
        // Two collision steps reduce contact drift for touching, rotating constructions.
        int error = world.update((float) seconds, 2, temporary, jobs);
        if (JoltPhysicsSpace.PROFILE) nativeNanos = System.nanoTime() - start;
        if (error != EPhysicsUpdateError.None) {
            failed = true;
            throw new IllegalStateException("Jolt update failed with error flags " + error + " in space anchored to " + anchor.getID());
        }
        start = JoltPhysicsSpace.PROFILE ? System.nanoTime() : 0;
        for (Binding binding : ordered) {
            if (binding.dynamic) {
                // Split the translating-frame acceleration around Jolt's position integration.
                if (originAcceleration.length() != 0) {
                    bodies.addImpulse(binding.id, checked(-0.5 * binding.mass * originAcceleration.x * seconds), checked(-0.5 * binding.mass * originAcceleration.y * seconds), checked(-0.5 * binding.mass * originAcceleration.z * seconds));
                }
                export(binding, seconds);
            }
        }
        for (Binding binding : ordered) {
            if (binding.dynamic) {
                binding.body.clearForces();
                binding.body.clearImpulses();
            }
        }
        if (JoltPhysicsSpace.PROFILE) exportNanos = System.nanoTime() - start;
    }

    long nativeNanos() {
        return nativeNanos;
    }

    long exportNanos() {
        return exportNanos;
    }

    long takeFrameNanos() {
        long result = frameNanos;
        frameNanos = 0;
        return result;
    }

    private void updateDefinition(Binding binding) {
        long revision = revisionOfDefinition(binding.body);
        boolean dynamic = binding.body instanceof Component && state.physics.contains(binding.body);
        boolean collidable = binding.body instanceof com.angellight.spacegame.collision.Collidable participant && state.collidables.contains(participant);
        if (binding.definitionRevision == revision && binding.dynamic == dynamic && binding.collidable == collidable) return;
        binding.body.getCenterOfMass(scratch);
        Geometry geometry = binding.body instanceof com.angellight.spacegame.collision.Collidable participant && collidable
                ? participant.getCollider().getGeometry() : ((Component) binding.body).getGeometry();
        double mass = binding.body.getMass();
        InertiaTensor inertia = binding.body.getInertiaTensor();
        boolean recreate = binding.id != Jolt.cInvalidBodyId && (binding.dynamic != dynamic || binding.collidable != collidable
                || binding.geometry != geometry || binding.mass != mass || !inertia.equals(binding.inertia)
                || VectorMath.distance(binding.center, scratch) != 0);
        if (recreate) {
            removeJointsFor(binding.body.getID().getValue());
            destroyBody(binding);
            jointsDirty = true;
        }
        binding.dynamic = dynamic;
        binding.collidable = collidable;
        binding.geometry = geometry;
        binding.mass = mass;
        binding.inertia = inertia;
        binding.center.set(scratch);
        double friction = binding.body.getFrictionCoefficient();
        double restitution = binding.body.getRestitutionCoefficient();
        if (binding.id != Jolt.cInvalidBodyId) {
            if (binding.friction != friction) bodies.setFriction(binding.id, checked(friction));
            if (binding.restitution != restitution) bodies.setRestitution(binding.id, checked(restitution));
        }
        binding.friction = friction;
        binding.restitution = restitution;
        binding.definitionRevision = revision;
    }

    private void createBody(Binding binding) {
        ShapeRefC shape = JoltShapeFactory.create(binding.geometry, binding.center);
        int id = Jolt.cInvalidBodyId;
        try {
            readFrame(binding);
            int layer = binding.dynamic ? binding.collidable ? DYNAMIC : NO_COLLISION : COLLIDABLE;
            EMotionType motion = binding.dynamic ? EMotionType.Dynamic : EMotionType.Kinematic;
            try (BodyCreationSettings settings = new BodyCreationSettings(shape, nativePosition, nativeRotation, motion, layer)) {
                settings.setAllowedDofs(EAllowedDofs.All);
                settings.setFriction(checked(binding.friction));
                settings.setRestitution(checked(binding.restitution));
                if (binding.dynamic) {
                    settings.setAllowSleeping(false);
                    settings.setLinearDamping(0);
                    settings.setAngularDamping(0);
                    settings.setApplyGyroscopicForce(true);
                    settings.setMaxLinearVelocity(1e8f);
                    settings.setMaxAngularVelocity(1e6f);
                    settings.setLinearVelocity(nativeVelocity);
                    settings.setAngularVelocity(nativeAngular);
                    try (MassProperties properties = new MassProperties(); Mat44 inertia = new Mat44()) {
                        properties.setMass(checked(binding.mass));
                        InertiaTensor t = binding.inertia;
                        inertia.setElement(0, 0, checked(t.xx())); inertia.setElement(1, 1, checked(t.yy())); inertia.setElement(2, 2, checked(t.zz()));
                        inertia.setElement(0, 1, checked(t.xy())); inertia.setElement(1, 0, checked(t.xy()));
                        inertia.setElement(0, 2, checked(t.xz())); inertia.setElement(2, 0, checked(t.xz()));
                        inertia.setElement(1, 2, checked(t.yz())); inertia.setElement(2, 1, checked(t.yz()));
                        inertia.setElement(3, 3, 1);
                        properties.setInertia(inertia);
                        settings.setMassPropertiesOverride(properties);
                        settings.setOverrideMassProperties(EOverrideMassProperties.MassAndInertiaProvided);
                        id = bodies.createAndAddBody(settings, EActivation.Activate);
                    }
                } else id = bodies.createAndAddBody(settings, EActivation.Activate);
            }
            if (id == Jolt.cInvalidBodyId) throw new IllegalStateException("Jolt body capacity exhausted for " + binding.body.getID());
            binding.id = id;
            binding.shape = shape;
            binding.revision = revision(binding.body);
            jointsDirty = true;
        } catch (RuntimeException | Error exception) {
            if (id != Jolt.cInvalidBodyId) { bodies.removeBody(id); bodies.destroyBody(id); }
            shape.close();
            throw exception;
        }
    }

    private void readFrame(Binding binding) {
        long start = JoltPhysicsSpace.PROFILE ? System.nanoTime() : 0;
        ReferenceFrameTransform.resolveKinematic(binding.body, anchor, state.identities, transform);
        if (JoltPhysicsSpace.PROFILE) frameNanos += System.nanoTime() - start;
        transform.getTranslation(point);
        anchorRotation.rotate(point, scratch);
        nativePosition.set(scratch.x - originOffset.x, scratch.y - originOffset.y, scratch.z - originOffset.z);
        transform.getRotation(rotation);
        Quaternion.multiply(anchorRotation, rotation, rotation);
        nativeRotation.set(checked(rotation.x()), checked(rotation.y()), checked(rotation.z()), checked(rotation.w()));
        scratch.set(0, 0, 0);
        transform.transformVelocity(binding.center, scratch, velocity);
        anchorRotation.rotate(velocity, velocity);
        anchorRotation.rotate(point, point);
        rotation.rotate(binding.center, scratch);
        VectorMath.add(point, scratch, point);
        Vec3.cross(omega, point, scratch);
        VectorMath.add(velocity, scratch, velocity);
        VectorMath.subtract(velocity, drift, velocity);
        nativeVelocity.set(checked(velocity.x), checked(velocity.y), checked(velocity.z));
        binding.velocity.set(velocity);
        Vec3 relativeOmega = transform.getAngularVelocity();
        anchorRotation.rotate(relativeOmega, relativeOmega);
        binding.omega.set(VectorMath.add(omega, relativeOmega));
        nativeAngular.set(checked(binding.omega.x), checked(binding.omega.y), checked(binding.omega.z));
    }

    private void resetBody(Binding binding) {
        readFrame(binding);
        bodies.setPositionRotationAndVelocity(binding.id, nativePosition, nativeRotation, nativeVelocity, nativeAngular);
        bodies.activateBody(binding.id);
    }

    private void moveKinematic(Binding binding, float seconds) {
        readFrame(binding);
        bodies.moveKinematic(binding.id, nativePosition, nativeRotation, seconds);
    }

    private void submitLoads(Binding binding) {
        PhysicalBody body = binding.body;
        body.getAccumulatedForce(load);
        body.getAccumulatedImpulse(impulse);
        body.getAccumulatedTorque(torque);
        body.getAccumulatedAngularImpulse(angularImpulse);
        ImmutableReferenceFrame parent = ReferenceFrameTransform.parentOf(body, state.identities);
        if (parent != anchor) {
            ReferenceFrameTransform.resolveSpatial(parent, anchor, state.identities, spatial);
            spatial.transformDirection(load, load);
            spatial.transformDirection(impulse, impulse);
            spatial.transformDirection(torque, torque);
            spatial.transformDirection(angularImpulse, angularImpulse);
        }
        anchorRotation.rotate(load, load);
        anchorRotation.rotate(impulse, impulse);
        anchorRotation.rotate(torque, torque);
        anchorRotation.rotate(angularImpulse, angularImpulse);
        load.set(load.x - 0.5 * binding.mass * originAcceleration.x, load.y - 0.5 * binding.mass * originAcceleration.y, load.z - 0.5 * binding.mass * originAcceleration.z);
        if (load.length() != 0) bodies.addForce(binding.id, checked(load.x), checked(load.y), checked(load.z));
        if (torque.length() != 0) bodies.addTorque(binding.id, checked(torque.x), checked(torque.y), checked(torque.z));
        if (impulse.length() != 0) bodies.addImpulse(binding.id, checked(impulse.x), checked(impulse.y), checked(impulse.z));
        if (angularImpulse.length() != 0) bodies.addAngularImpulse(binding.id, checked(angularImpulse.x), checked(angularImpulse.y), checked(angularImpulse.z));
    }

    private void export(Binding binding, double seconds) {
        bodies.getPositionAndRotation(binding.id, nativePosition, nativeRotation);
        bodies.getLinearAndAngularVelocity(binding.id, nativeVelocity, nativeAngular);
        rotation.set(nativeRotation.getX(), nativeRotation.getY(), nativeRotation.getZ(), nativeRotation.getW());
        rotation.rotate(binding.center, offset);
        rootCenter.set(nativePosition.xx() + originOffset.x + offset.x, nativePosition.yy() + originOffset.y + offset.y, nativePosition.zz() + originOffset.z + offset.z);
        centerVelocity.set(nativeVelocity.getX() + drift.x, nativeVelocity.getY() + drift.y, nativeVelocity.getZ() + drift.z);
        rootOmega.set(nativeAngular.getX(), nativeAngular.getY(), nativeAngular.getZ());
        VectorMath.subtract(rootOmega, binding.previousOmega, rootAlpha);
        VectorMath.scale(rootAlpha, 1 / seconds, rootAlpha);
        work1.set(nativeVelocity.getX(), nativeVelocity.getY(), nativeVelocity.getZ());
        VectorMath.subtract(work1, binding.previousVelocity, relativeAcceleration);
        VectorMath.scale(relativeAcceleration, 1 / seconds, relativeAcceleration);
        VectorMath.subtract(rootOmega, omega, relativeOmega);
        Vec3.cross(omega, relativeOmega, work1);
        VectorMath.subtract(rootAlpha, alpha, relativeAlpha);
        VectorMath.subtract(relativeAlpha, work1, relativeAlpha);
        anchorRotation.inverseRotate(relativeOmega, relativeOmega);
        anchorRotation.inverseRotate(relativeAlpha, relativeAlpha);
        anchorRotation.inverseRotate(rootCenter, relativeCenter);
        Vec3.cross(omega, rootCenter, work1);
        VectorMath.subtract(centerVelocity, work1, relativeVelocity);
        anchorRotation.inverseRotate(relativeVelocity, relativeVelocity);
        anchorRotation.rotate(relativeVelocity, work1);
        Vec3.cross(omega, work1, work2);
        VectorMath.scale(work2, 2, work2);
        VectorMath.subtract(relativeAcceleration, work2, relativeAcceleration);
        Vec3.cross(alpha, rootCenter, work2);
        VectorMath.subtract(relativeAcceleration, work2, relativeAcceleration);
        Vec3.cross(omega, rootCenter, work2);
        Vec3.cross(omega, work2, work3);
        VectorMath.subtract(relativeAcceleration, work3, relativeAcceleration);
        anchorRotation.inverseRotate(relativeAcceleration, relativeAcceleration);
        anchorRotation.inverse(inverseRotation);
        Quaternion.multiply(inverseRotation, rotation, rotation);
        ImmutableReferenceFrame parent = ReferenceFrameTransform.parentOf(binding.body, state.identities);
        if (parent != anchor) {
            long start = JoltPhysicsSpace.PROFILE ? System.nanoTime() : 0;
            ReferenceFrameTransform.resolveKinematic(anchor, parent, state.identities, transform);
            if (JoltPhysicsSpace.PROFILE) frameNanos += System.nanoTime() - start;
            transform.transformAngularAcceleration(relativeOmega, relativeAlpha, work1);
            transform.transformAngularVelocity(relativeOmega, work2);
            relativeAlpha.set(work1);
            relativeOmega.set(work2);
            transform.transformAcceleration(relativeCenter, relativeVelocity, relativeAcceleration, relativeAcceleration);
            transform.transformVelocity(relativeCenter, relativeVelocity, relativeVelocity);
            transform.transformPosition(relativeCenter, relativeCenter);
            transform.transformOrientation(rotation, rotation);
        }
        rotation.rotate(binding.center, offset);
        VectorMath.subtract(relativeCenter, offset, originPosition);
        Vec3.cross(relativeOmega, offset, work1);
        VectorMath.subtract(relativeVelocity, work1, originVelocity);
        Vec3.cross(relativeAlpha, offset, work1);
        Vec3.cross(relativeOmega, offset, work2);
        Vec3.cross(relativeOmega, work2, work3);
        VectorMath.subtract(relativeAcceleration, work1, originAccelerationOutput);
        VectorMath.subtract(originAccelerationOutput, work3, originAccelerationOutput);
        binding.body.setPosition(originPosition);
        binding.body.setOrientation(rotation);
        binding.body.setVelocity(originVelocity);
        binding.body.setAcceleration(originAccelerationOutput);
        binding.body.setAngularVelocity(relativeOmega);
        binding.body.setAngularAcceleration(relativeAlpha);
        binding.velocity.set(nativeVelocity.getX(), nativeVelocity.getY(), nativeVelocity.getZ());
        binding.omega.set(rootOmega);
        binding.revision = revision(binding.body);
    }

    private void syncJoints() {
        Map<Pair, ArrayList<PointConnection>> desired = new HashMap<>();
        for (Connection connection : state.construction.getConnections()) {
            if (!(connection instanceof PointConnection pointConnection)) continue;
            long first = connection.getFirstComponentID().getValue();
            long second = connection.getSecondComponentID().getValue();
            Pair pair = Pair.of(first, second);
            Binding a = bindingFor(first), b = bindingFor(second);
            if (a == null || b == null || a.id == Jolt.cInvalidBodyId || b.id == Jolt.cInvalidBodyId) continue;
            ArrayList<PointConnection> group = desired.get(pair);
            if (group == null) { group = new ArrayList<>(); desired.put(pair, group); }
            group.add(pointConnection);
        }
        for (var entry : desired.entrySet()) {
            Pair pair = entry.getKey();
            entry.setValue(constraintBasis(bindingFor(pair.first), bindingFor(pair.second), entry.getValue()));
        }
        removedJoints.clear();
        for (Map.Entry<Pair, Joint> entry : joints.entrySet()) {
            List<PointConnection> group = desired.get(entry.getKey());
            if (group == null || !entry.getValue().connections.equals(group)) removedJoints.add(entry.getKey());
        }
        for (Pair pair : removedJoints) removeJoint(pair);
        for (Map.Entry<Pair, ArrayList<PointConnection>> entry : desired.entrySet()) {
            if (joints.containsKey(entry.getKey())) continue;
            Pair pair = entry.getKey();
            TwoBodyConstraint constraint = createJoint(bindingFor(pair.first), bindingFor(pair.second), entry.getValue());
            if (constraint == null || !constraint.hasAssignedNativeObject()) throw new IllegalStateException("Jolt could not create constraint " + pair);
            try {
                constraint.setNumPositionStepsOverride(16);
                constraint.setNumVelocityStepsOverride(16);
                world.addConstraint(constraint);
                joints.put(pair, new Joint(constraint, entry.getValue()));
            } catch (RuntimeException | Error exception) { constraint.close(); throw exception; }
        }
        jointsDirty = false;
    }

    private Binding bindingFor(long id) {
        Component component = state.construction.getComponent(new com.angellight.spacegame.ID(id));
        return component instanceof PhysicalBody body ? bindings.get(body) : null;
    }

    private static ArrayList<PointConnection> constraintBasis(Binding first, Binding second, List<PointConnection> connections) {
        ArrayList<PointConnection> basis = new ArrayList<>(3);
        PointConnection origin = connections.get(0);
        basis.add(origin);
        Vec3 a = attachment(origin, first.body);
        Vec3 b = attachment(origin, second.body);
        Vec3 axisA = null;
        Vec3 axisB = null;
        for (int index = 1; index < connections.size(); index++) {
            PointConnection point = connections.get(index);
            Vec3 da = VectorMath.subtract(attachment(point, first.body), a);
            Vec3 db = VectorMath.subtract(attachment(point, second.body), b);
            if (da.length() <= AXIS_EPSILON || db.length() <= AXIS_EPSILON) continue;
            if (axisA == null) {
                axisA = VectorMath.normalize(da);
                axisB = VectorMath.normalize(db);
                basis.add(point);
            } else if (VectorMath.cross(axisA, da).length() > AXIS_EPSILON && VectorMath.cross(axisB, db).length() > AXIS_EPSILON) {
                basis.add(point);
                break;
            }
        }
        return basis;
    }

    private TwoBodyConstraint createJoint(Binding first, Binding second, List<PointConnection> connections) {
        Vec3 a = attachment(connections.get(0), first.body);
        Vec3 b = attachment(connections.get(0), second.body);
        Vec3 axisA = null, axisB = null, normalA = null, normalB = null;
        for (int index = 1; index < connections.size(); index++) {
            Vec3 da = VectorMath.subtract(attachment(connections.get(index), first.body), a);
            Vec3 db = VectorMath.subtract(attachment(connections.get(index), second.body), b);
            if (da.length() <= AXIS_EPSILON || db.length() <= AXIS_EPSILON) continue;
            if (axisA == null) {
                axisA = VectorMath.normalize(da);
                axisB = VectorMath.normalize(db);
            } else {
                Vec3 na = VectorMath.subtract(da, VectorMath.scale(axisA, da.dot(axisA)));
                Vec3 nb = VectorMath.subtract(db, VectorMath.scale(axisB, db.dot(axisB)));
                if (na.length() > AXIS_EPSILON && nb.length() > AXIS_EPSILON) {
                    normalA = VectorMath.normalize(na);
                    normalB = VectorMath.normalize(nb);
                    break;
                }
            }
        }
        Vec3 pa = VectorMath.subtract(a, first.center), pb = VectorMath.subtract(b, second.center);
        if (normalA != null) {
            try (FixedConstraintSettings settings = new FixedConstraintSettings()) {
                settings.setSpace(EConstraintSpace.LocalToBodyCom);
                settings.setAutoDetectPoint(false);
                settings.setPoint1(pa.x, pa.y, pa.z); settings.setPoint2(pb.x, pb.y, pb.z);
                settings.setAxisX1(checked(axisA.x), checked(axisA.y), checked(axisA.z));
                settings.setAxisY1(checked(normalA.x), checked(normalA.y), checked(normalA.z));
                settings.setAxisX2(checked(axisB.x), checked(axisB.y), checked(axisB.z));
                settings.setAxisY2(checked(normalB.x), checked(normalB.y), checked(normalB.z));
                return bodies.createConstraint(settings, first.id, second.id);
            }
        }
        if (axisA != null) {
            Vec3 na = perpendicular(axisA), nb = perpendicular(axisB);
            try (HingeConstraintSettings settings = new HingeConstraintSettings()) {
                settings.setSpace(EConstraintSpace.LocalToBodyCom);
                settings.setPoint1(pa.x, pa.y, pa.z); settings.setPoint2(pb.x, pb.y, pb.z);
                settings.setHingeAxis1(checked(axisA.x), checked(axisA.y), checked(axisA.z));
                settings.setHingeAxis2(checked(axisB.x), checked(axisB.y), checked(axisB.z));
                settings.setNormalAxis1(checked(na.x), checked(na.y), checked(na.z));
                settings.setNormalAxis2(checked(nb.x), checked(nb.y), checked(nb.z));
                return bodies.createConstraint(settings, first.id, second.id);
            }
        }
        try (PointConstraintSettings settings = new PointConstraintSettings()) {
            settings.setSpace(EConstraintSpace.LocalToBodyCom);
            settings.setPoint1(pa.x, pa.y, pa.z); settings.setPoint2(pb.x, pb.y, pb.z);
            return bodies.createConstraint(settings, first.id, second.id);
        }
    }

    private static Vec3 perpendicular(Vec3 axis) {
        Vec3 basis = Math.abs(axis.x) < 0.8 ? new Vec3(1, 0, 0) : new Vec3(0, 1, 0);
        return VectorMath.normalize(VectorMath.cross(axis, basis));
    }

    private static Vec3 attachment(PointConnection connection, PhysicalBody body) {
        return connection.getFirstComponentID().equals(body.getID()) ? connection.getFirstAttachmentPoint() : connection.getSecondAttachmentPoint();
    }

    private void removeJointsFor(long id) {
        removedJoints.clear();
        for (Pair pair : joints.keySet()) if (pair.first == id || pair.second == id) removedJoints.add(pair);
        for (Pair pair : removedJoints) removeJoint(pair);
        jointsDirty = true;
    }

    private void removeJoint(Pair pair) {
        Joint joint = joints.remove(pair);
        if (joint != null) {
            world.removeConstraint(joint.constraint);
            joint.constraint.close();
        }
    }

    private void destroyBody(Binding binding) {
        if (binding.id == Jolt.cInvalidBodyId) return;
        bodies.removeBody(binding.id);
        bodies.destroyBody(binding.id);
        binding.shape.close();
        binding.id = Jolt.cInvalidBodyId;
        binding.shape = null;
    }

    int constraintCount() {
        return joints.size();
    }

    Object constraintIdentity(long first, long second) {
        Joint joint = joints.get(Pair.of(first, second));
        return joint == null ? null : joint.constraint;
    }

    int bodyCount() {
        return ordered.size();
    }

    int contactCount() {
        return contacts.count.get();
    }

    double penetration() {
        return Double.longBitsToDouble(contacts.maximum.get());
    }

    double nativeConstraintError() {
        double maximum = 0;
        RVec3 first = new RVec3();
        RVec3 second = new RVec3();
        for (Joint joint : joints.values()) {
            joint.constraint.getBody1PivotLocation(first);
            joint.constraint.getBody2PivotLocation(second);
            maximum = Math.max(maximum, Math.hypot(Math.hypot(first.xx() - second.xx(), first.yy() - second.yy()), first.zz() - second.zz()));
        }
        return maximum;
    }

    private static long revision(PhysicalBody body) {
        if (body instanceof AbstractPhysicalBody physical) return physical.getStateRevision();
        throw new IllegalArgumentException("Jolt requires a SpaceFlight physical body");
    }

    private static long revisionOfDefinition(PhysicalBody body) {
        if (body instanceof AbstractPhysicalBody physical) return physical.getDefinitionRevision();
        throw new IllegalArgumentException("Jolt requires a SpaceFlight physical body");
    }

    private static float checked(double value) {
        if (!Double.isFinite(value) || Math.abs(value) > Float.MAX_VALUE) throw new IllegalArgumentException("Value outside Jolt float range: " + value);
        return (float) value;
    }

    private void requireOpen() {
        if (closed || failed) throw new IllegalStateException("Jolt space is closed or failed");
    }

    @Override
    public void close() {
        if (closed) return;
        closed = true;
        for (Joint joint : joints.values()) {
            world.removeConstraint(joint.constraint);
            joint.constraint.close();
        }
        joints.clear();
        for (Binding binding : ordered) destroyBody(binding);
        ordered.clear();
        bindings.clear();
        world.close();
        contacts.close();
        broadFilter.close();
        layers.close();
        filter.close();
    }

    private static final class Binding {
        private final PhysicalBody body;
        private int id = Jolt.cInvalidBodyId;
        private ShapeRefC shape;
        private Geometry geometry;
        private boolean dynamic;
        private boolean collidable;
        private long revision = Long.MIN_VALUE;
        private long definitionRevision = Long.MIN_VALUE;
        private double mass;
        private InertiaTensor inertia;
        private final Vec3 center = new Vec3(0, 0, 0);
        private double friction;
        private double restitution;
        private final Vec3 velocity = new Vec3(0, 0, 0);
        private final Vec3 omega = new Vec3(0, 0, 0);
        private final Vec3 previousVelocity = new Vec3(0, 0, 0);
        private final Vec3 previousOmega = new Vec3(0, 0, 0);

        private Binding(PhysicalBody body) {
            this.body = body;
        }
    }

    private record Pair(long first, long second) {
        private static Pair of(long first, long second) {
            return first < second ? new Pair(first, second) : new Pair(second, first);
        }
    }

    private record Joint(TwoBodyConstraint constraint, List<PointConnection> connections) { }

    private static final class ContactCounter extends CustomContactListener {
        private final AtomicInteger count = new AtomicInteger();
        private final AtomicLong maximum = new AtomicLong();

        @Override
        public void onContactAdded(long first, long second, long manifold, long settings) {
            record(manifold);
        }

        @Override
        public void onContactPersisted(long first, long second, long manifold, long settings) {
            record(manifold);
        }

        private void record(long address) {
            count.incrementAndGet();
            double penetration = Math.max(0, new ContactManifold(address).getPenetrationDepth());
            long candidate = Double.doubleToRawLongBits(penetration);
            long current;
            do {
                current = maximum.get();
                if (Double.longBitsToDouble(current) >= penetration) return;
            } while (!maximum.compareAndSet(current, candidate));
        }

        private void reset() {
            count.set(0);
            maximum.set(0);
        }
    }
}
