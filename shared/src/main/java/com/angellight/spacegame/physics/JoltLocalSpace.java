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
import com.angellight.spacegame.math.Angle2D;
import com.angellight.spacegame.math.Vec2;
import com.angellight.spacegame.world.CelestialBody;
import com.github.stephengold.joltjni.BodyCreationSettings;
import com.github.stephengold.joltjni.BodyInterface;
import com.github.stephengold.joltjni.BroadPhaseLayerInterfaceTable;
import com.github.stephengold.joltjni.ContactManifold;
import com.github.stephengold.joltjni.CustomContactListener;
import com.github.stephengold.joltjni.FixedConstraintSettings;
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
import com.github.stephengold.joltjni.Vec3;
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
    private final Vec2 origin;
    private final Vec2 originOffset = new Vec2(0, 0);
    private final Vec2 drift = new Vec2(0, 0);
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
    private final Vec2 point = new Vec2(0, 0);
    private final Vec2 velocity = new Vec2(0, 0);
    private final Vec2 acceleration = new Vec2(0, 0);
    private final Vec2 load = new Vec2(0, 0);
    private final Vec2 impulse = new Vec2(0, 0);
    private final Vec2 scratch = new Vec2(0, 0);
    private final Vec2 anchorAcceleration = new Vec2(0, 0);
    private final Vec2 originAcceleration = new Vec2(0, 0);
    private final Angle2D angle = new Angle2D();
    private final Angle2D rotation = new Angle2D();
    private final RVec3 nativePosition = new RVec3();
    private final Quat nativeRotation = new Quat();
    private final Vec3 nativeVelocity = new Vec3();
    private final Vec3 nativeAngular = new Vec3();
    private boolean jointsDirty = true;
    private boolean closed;
    private boolean failed;
    private double omega;
    private double alpha;
    private long frameNanos;
    private long exportNanos;
    private long nativeNanos;

    JoltLocalSpace(GameState state, ImmutableReferenceFrame anchor, Vec2 origin, PhysicalBody reference, double seconds, int capacity, int maxPairs, int maxContacts, JobSystemThreadPool jobs, TempAllocatorMalloc temporary) {
        this.state = state;
        this.anchor = anchor;
        this.origin = new Vec2(origin);
        this.capacity = capacity;
        this.jobs = jobs;
        this.temporary = temporary;
        ReferenceFrameTransform.resolveKinematicToRoot(anchor, state.identities, anchorMotion);
        anchorMotion.getRotation(rotation);
        originOffset.x = rotation.rotateX(origin.x, origin.y);
        originOffset.y = rotation.rotateY(origin.x, origin.y);
        ReferenceFrameTransform.resolveKinematic(reference, anchor, state.identities, transform);
        transform.getTranslation(point);
        transform.getVelocity(velocity);
        double startOmega = anchorMotion.getAngularVelocity() - anchorMotion.getAngularAcceleration() * seconds;
        double vx = velocity.x - startOmega * point.y;
        double vy = velocity.y + startOmega * point.x;
        drift.x = rotation.rotateX(vx, vy);
        drift.y = rotation.rotateY(vx, vy);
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

    void origin(Vec2 output) {
        output.x = origin.x;
        output.y = origin.y;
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
            binding.previousVx = binding.vx;
            binding.previousVy = binding.vy;
            binding.previousOmega = binding.omega;
            submitLoads(binding);
        }
        if (jointsDirty) syncJoints();
    }

    private void updateAnchor(double velocityAdvance) {
        long start = JoltPhysicsSpace.PROFILE ? System.nanoTime() : 0;
        ReferenceFrameTransform.resolveKinematicToRoot(anchor, state.identities, anchorMotion);
        anchorMotion.getRotation(rotation);
        anchorMotion.getAcceleration(scratch);
        anchorAcceleration.x = scratch.x;
        anchorAcceleration.y = scratch.y;
        alpha = anchorMotion.getAngularAcceleration();
        // Celestial forces have already advanced velocities, while poses still describe the start of the step.
        omega = anchorMotion.getAngularVelocity() - alpha * velocityAdvance;
        origin.x = rotation.inverseRotateX(originOffset.x, originOffset.y);
        origin.y = rotation.inverseRotateY(originOffset.x, originOffset.y);
        originAcceleration.x = anchorAcceleration.x;
        originAcceleration.y = anchorAcceleration.y;
        if (JoltPhysicsSpace.PROFILE) frameNanos += System.nanoTime() - start;
    }

    /** Advances the native world and exports parent-relative origin state in depth order. */
    void advance(double seconds) {
        requireOpen();
        originOffset.x += drift.x * seconds;
        originOffset.y += drift.y * seconds;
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
                if (originAcceleration.x != 0 || originAcceleration.y != 0) {
                    bodies.addImpulse(binding.id, checked(-0.5 * binding.mass * originAcceleration.x * seconds), checked(-0.5 * binding.mass * originAcceleration.y * seconds), 0);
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
        boolean collidable = binding.body instanceof com.angellight.spacegame.collision.Collidable participantBody && state.collidables.contains(participantBody);
        if (binding.definitionRevision == revision && binding.dynamic == dynamic && binding.collidable == collidable) return;
        binding.body.getCenterOfMass(scratch);
        Geometry geometry = binding.body instanceof com.angellight.spacegame.collision.Collidable participant && collidable
                ? participant.getCollider().getGeometry() : ((Component) binding.body).getGeometry();
        double mass = binding.body.getMass();
        double moment = binding.body.getMomentOfInertia();
        boolean recreate = binding.id != Jolt.cInvalidBodyId && (binding.dynamic != dynamic || binding.collidable != collidable
                || binding.geometry != geometry || binding.mass != mass || binding.moment != moment
                || binding.comX != scratch.x || binding.comY != scratch.y);
        if (recreate) {
            removeJointsFor(binding.body.getID().getValue());
            destroyBody(binding);
            jointsDirty = true;
        }
        binding.dynamic = dynamic;
        binding.collidable = collidable;
        binding.geometry = geometry;
        binding.mass = mass;
        binding.moment = moment;
        binding.comX = scratch.x;
        binding.comY = scratch.y;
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
        ShapeRefC shape = JoltShapeFactory.create(binding.geometry, new Vec2(binding.comX, binding.comY));
        int id = Jolt.cInvalidBodyId;
        try {
            readFrame(binding);
            int layer = binding.dynamic ? binding.collidable ? DYNAMIC : NO_COLLISION : COLLIDABLE;
            EMotionType motion = binding.dynamic ? EMotionType.Dynamic : EMotionType.Kinematic;
            try (BodyCreationSettings settings = new BodyCreationSettings(shape, nativePosition, nativeRotation, motion, layer)) {
                settings.setAllowedDofs(EAllowedDofs.Plane2D);
                settings.setFriction(checked(binding.friction));
                settings.setRestitution(checked(binding.restitution));
                if (binding.dynamic) {
                    settings.setAllowSleeping(false);
                    settings.setLinearDamping(0);
                    settings.setAngularDamping(0);
                    settings.setMaxLinearVelocity(1e8f);
                    settings.setMaxAngularVelocity(1e6f);
                    settings.setLinearVelocity(nativeVelocity);
                    settings.setAngularVelocity(0, 0, checked(binding.omega));
                    try (MassProperties properties = new MassProperties(); Mat44 inertia = new Mat44()) {
                        properties.setMass(checked(binding.mass));
                        float moment = checked(binding.moment);
                        inertia.setDiagonal3(new Vec3(moment, moment, moment));
                        properties.setInertia(inertia);
                        settings.setMassPropertiesOverride(properties);
                        settings.setOverrideMassProperties(EOverrideMassProperties.MassAndInertiaProvided);
                        id = bodies.createAndAddBody(settings, EActivation.Activate);
                    }
                } else {
                    id = bodies.createAndAddBody(settings, EActivation.Activate);
                }
            }
            if (id == Jolt.cInvalidBodyId) throw new IllegalStateException("Jolt body capacity exhausted for " + binding.body.getID());
            binding.id = id;
            binding.shape = shape;
            binding.revision = revision(binding.body);
            jointsDirty = true;
        } catch (RuntimeException | Error exception) {
            if (id != Jolt.cInvalidBodyId) {
                bodies.removeBody(id);
                bodies.destroyBody(id);
            }
            shape.close();
            throw exception;
        }
    }

    private void readFrame(Binding binding) {
        long start = JoltPhysicsSpace.PROFILE ? System.nanoTime() : 0;
        ReferenceFrameTransform.resolveKinematic(binding.body, anchor, state.identities, transform);
        if (JoltPhysicsSpace.PROFILE) frameNanos += System.nanoTime() - start;
        transform.getTranslation(point);
        transform.getRotation(angle);
        double x = rotation.rotateX(point.x, point.y);
        double y = rotation.rotateY(point.x, point.y);
        nativePosition.set(x - originOffset.x, y - originOffset.y, 0);
        angle.addHeading(rotation);
        setRotation(nativeRotation, angle);
        x += angle.rotateX(binding.comX, binding.comY);
        y += angle.rotateY(binding.comX, binding.comY);
        scratch.x = binding.comX;
        scratch.y = binding.comY;
        velocity.x = 0;
        velocity.y = 0;
        transform.transformVelocity(scratch, velocity, velocity);
        double vx = rotation.rotateX(velocity.x, velocity.y) - omega * y - drift.x;
        double vy = rotation.rotateY(velocity.x, velocity.y) + omega * x - drift.y;
        nativeVelocity.set(checked(vx), checked(vy), 0);
        binding.vx = vx;
        binding.vy = vy;
        binding.omega = transform.getAngularVelocity() + omega;
    }

    private void resetBody(Binding binding) {
        readFrame(binding);
        nativeAngular.set(0, 0, checked(binding.omega));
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
        ImmutableReferenceFrame parent = ReferenceFrameTransform.parentOf(body, state.identities);
        if (parent != anchor && (load.x != 0 || load.y != 0 || impulse.x != 0 || impulse.y != 0)) {
            long start = JoltPhysicsSpace.PROFILE ? System.nanoTime() : 0;
            ReferenceFrameTransform.resolveSpatial(parent, anchor, state.identities, spatial);
            if (JoltPhysicsSpace.PROFILE) frameNanos += System.nanoTime() - start;
            spatial.transformDirection(load, load);
            spatial.transformDirection(impulse, impulse);
        }
        double fx = rotation.rotateX(load.x, load.y) - 0.5 * binding.mass * originAcceleration.x;
        double fy = rotation.rotateY(load.x, load.y) - 0.5 * binding.mass * originAcceleration.y;
        if (fx != 0 || fy != 0) bodies.addForce(binding.id, checked(fx), checked(fy), 0);
        double torque = body.getAccumulatedTorque();
        if (torque != 0) bodies.addTorque(binding.id, 0, 0, checked(torque));
        double ix = rotation.rotateX(impulse.x, impulse.y);
        double iy = rotation.rotateY(impulse.x, impulse.y);
        if (ix != 0 || iy != 0) bodies.addImpulse(binding.id, checked(ix), checked(iy), 0);
        double angularImpulse = body.getAccumulatedAngularImpulse();
        if (angularImpulse != 0) bodies.addAngularImpulse(binding.id, 0, 0, checked(angularImpulse));
    }

    private void export(Binding binding, double seconds) {
        bodies.getPositionAndRotation(binding.id, nativePosition, nativeRotation);
        bodies.getLinearAndAngularVelocity(binding.id, nativeVelocity, nativeAngular);
        double heading = Math.atan2(2 * (nativeRotation.getW() * nativeRotation.getZ() + nativeRotation.getX() * nativeRotation.getY()), 1 - 2 * (nativeRotation.getY() * nativeRotation.getY() + nativeRotation.getZ() * nativeRotation.getZ()));
        angle.setHeading(Math.cos(heading), Math.sin(heading));
        binding.vx = nativeVelocity.getX();
        binding.vy = nativeVelocity.getY();
        binding.omega = nativeAngular.getZ();
        double centerX = nativePosition.xx() + angle.rotateX(binding.comX, binding.comY);
        double centerY = nativePosition.yy() + angle.rotateY(binding.comX, binding.comY);
        double x = centerX + originOffset.x;
        double y = centerY + originOffset.y;
        point.x = rotation.inverseRotateX(x, y);
        point.y = rotation.inverseRotateY(x, y);
        velocity.x = rotation.inverseRotateX(binding.vx + drift.x, binding.vy + drift.y) + omega * point.y;
        velocity.y = rotation.inverseRotateY(binding.vx + drift.x, binding.vy + drift.y) - omega * point.x;
        double ax = (binding.vx - binding.previousVx) / seconds;
        double ay = (binding.vy - binding.previousVy) / seconds;
        acceleration.x = rotation.inverseRotateX(ax, ay) + 2 * omega * velocity.y + alpha * point.y + omega * omega * point.x;
        acceleration.y = rotation.inverseRotateY(ax, ay) - 2 * omega * velocity.x - alpha * point.x + omega * omega * point.y;
        double angularAcceleration = (binding.omega - binding.previousOmega) / seconds - alpha;
        angle.addHeading(rotation.getCos(), -rotation.getSin());
        ImmutableReferenceFrame parent = ReferenceFrameTransform.parentOf(binding.body, state.identities);
        double localOmega = binding.omega - omega;
        double localAlpha = angularAcceleration;
        if (parent != anchor) {
            long start = JoltPhysicsSpace.PROFILE ? System.nanoTime() : 0;
            ReferenceFrameTransform.resolveKinematic(anchor, parent, state.identities, transform);
            if (JoltPhysicsSpace.PROFILE) frameNanos += System.nanoTime() - start;
            transform.transformAcceleration(point, velocity, acceleration, acceleration);
            transform.transformVelocity(point, velocity, velocity);
            transform.transformPosition(point, point);
            transform.transformOrientation(angle, angle);
            localOmega += transform.getAngularVelocity();
            localAlpha += transform.getAngularAcceleration();
        }
        double ox = angle.rotateX(binding.comX, binding.comY);
        double oy = angle.rotateY(binding.comX, binding.comY);
        point.x -= ox;
        point.y -= oy;
        velocity.x += localOmega * oy;
        velocity.y -= localOmega * ox;
        double squared = localOmega * localOmega;
        acceleration.x += localAlpha * oy + squared * ox;
        acceleration.y += -localAlpha * ox + squared * oy;
        binding.body.setPosition(point);
        binding.body.setOrientation(angle);
        binding.body.setVelocity(velocity);
        binding.body.setAcceleration(acceleration);
        binding.body.setAngularVelocity(localOmega);
        binding.body.setAngularAcceleration(localAlpha);
        binding.revision = revision(binding.body);
    }

    private void syncJoints() {
        Map<Pair, ArrayList<PointConnection>> desired = new HashMap<>();
        for (Connection connection : state.construction.getConnections()) {
            if (!(connection instanceof PointConnection pointConnection)) continue;
            long first = connection.getFirstComponentID().getValue();
            long second = connection.getSecondComponentID().getValue();
            Pair pair = Pair.of(first, second);
            Binding a = bindingFor(first);
            Binding b = bindingFor(second);
            if (a == null || b == null || a.id == Jolt.cInvalidBodyId || b.id == Jolt.cInvalidBodyId) continue;
            ArrayList<PointConnection> group = desired.get(pair);
            if (group == null) {
                group = new ArrayList<>();
                desired.put(pair, group);
            }
            if (group.isEmpty()) {
                group.add(pointConnection);
            } else if (group.size() == 1 && distinctAttachments(group.get(0), pointConnection, a.body, b.body)) {
                group.add(pointConnection);
            }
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
            Binding first = bindingFor(pair.first);
            Binding second = bindingFor(pair.second);
            TwoBodyConstraint constraint = createJoint(first, second, entry.getValue());
            if (constraint == null || !constraint.hasAssignedNativeObject()) throw new IllegalStateException("Jolt could not create constraint " + pair);
            try {
                constraint.setNumPositionStepsOverride(16);
                constraint.setNumVelocityStepsOverride(16);
                world.addConstraint(constraint);
                joints.put(pair, new Joint(constraint, entry.getValue()));
            } catch (RuntimeException | Error exception) {
                constraint.close();
                throw exception;
            }
        }
        jointsDirty = false;
    }

    private static boolean distinctAttachments(PointConnection first, PointConnection second, PhysicalBody a, PhysicalBody b) {
        Vec2 a1 = attachment(first, a);
        Vec2 a2 = attachment(second, a);
        Vec2 b1 = attachment(first, b);
        Vec2 b2 = attachment(second, b);
        return Math.hypot(a2.x - a1.x, a2.y - a1.y) > AXIS_EPSILON && Math.hypot(b2.x - b1.x, b2.y - b1.y) > AXIS_EPSILON;
    }

    private Binding bindingFor(long id) {
        Component component = state.construction.getComponent(new com.angellight.spacegame.ID(id));
        return component instanceof PhysicalBody body ? bindings.get(body) : null;
    }

    private TwoBodyConstraint createJoint(Binding first, Binding second, List<PointConnection> connections) {
        PointConnection initial = connections.get(0);
        Vec2 a = attachment(initial, first.body);
        Vec2 b = attachment(initial, second.body);
        PointConnection distinct = null;
        for (int index = 1; index < connections.size(); index++) {
            PointConnection candidate = connections.get(index);
            Vec2 ca = attachment(candidate, first.body);
            Vec2 cb = attachment(candidate, second.body);
            if (Math.hypot(ca.x - a.x, ca.y - a.y) > AXIS_EPSILON && Math.hypot(cb.x - b.x, cb.y - b.y) > AXIS_EPSILON) {
                distinct = candidate;
                break;
            }
        }
        if (distinct != null) {
            Vec2 ca = attachment(distinct, first.body);
            Vec2 cb = attachment(distinct, second.body);
            double al = Math.hypot(ca.x - a.x, ca.y - a.y);
            double bl = Math.hypot(cb.x - b.x, cb.y - b.y);
            double ax = (ca.x - a.x) / al;
            double ay = (ca.y - a.y) / al;
            double bx = (cb.x - b.x) / bl;
            double by = (cb.y - b.y) / bl;
            try (FixedConstraintSettings settings = new FixedConstraintSettings()) {
                settings.setSpace(EConstraintSpace.LocalToBodyCom);
                settings.setAutoDetectPoint(false);
                settings.setPoint1(a.x - first.comX, a.y - first.comY, 0);
                settings.setPoint2(b.x - second.comX, b.y - second.comY, 0);
                settings.setAxisX1(checked(ax), checked(ay), 0);
                settings.setAxisY1(checked(-ay), checked(ax), 0);
                settings.setAxisX2(checked(bx), checked(by), 0);
                settings.setAxisY2(checked(-by), checked(bx), 0);
                return bodies.createConstraint(settings, first.id, second.id);
            }
        }
        try (PointConstraintSettings settings = new PointConstraintSettings()) {
            settings.setSpace(EConstraintSpace.LocalToBodyCom);
            settings.setPoint1(a.x - first.comX, a.y - first.comY, 0);
            settings.setPoint2(b.x - second.comX, b.y - second.comY, 0);
            return bodies.createConstraint(settings, first.id, second.id);
        }
    }

    private static Vec2 attachment(PointConnection connection, PhysicalBody body) {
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
            maximum = Math.max(maximum, Math.hypot(first.xx() - second.xx(), first.yy() - second.yy()));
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

    private static void setRotation(Quat output, Angle2D heading) {
        double half = heading.getTheta() * 0.5;
        output.set(0, 0, (float) Math.sin(half), (float) Math.cos(half));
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
        private double moment;
        private double comX;
        private double comY;
        private double friction;
        private double restitution;
        private double vx;
        private double vy;
        private double omega;
        private double previousVx;
        private double previousVy;
        private double previousOmega;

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
