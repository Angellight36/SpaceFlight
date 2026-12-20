package com.angellight.spacegame.physics;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import com.angellight.spacegame.GameState;
import com.angellight.spacegame.ID;
import com.angellight.spacegame.construction.Component;
import com.angellight.spacegame.construction.Connection;
import com.angellight.spacegame.construction.PointConnection;
import com.angellight.spacegame.collision.Collidable;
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

/** Owns one shared planar Jolt world and synchronizes its transient bodies with SpaceFlight state. */
public final class JoltPhysicsSpace implements AutoCloseable {
    private static final int STATIC_LAYER = 0;
    private static final int DYNAMIC_LAYER = 1;
    private static final int NO_COLLISION_LAYER = 2;
    private static final double FIXED_AXIS_EPSILON = 1e-10;

    private final GameState state;
    private final PhysicsSystem world;
    private final BodyInterface bodyInterface;
    private final ObjectLayerPairFilterTable objectFilter;
    private final BroadPhaseLayerInterfaceTable layers;
    private final ObjectVsBroadPhaseLayerFilterTable broadPhaseFilter;
    private final TempAllocatorMalloc temporary;
    private final JobSystemThreadPool jobs;
    private final ContactCounter contactCounter;
    private final Map<Long, NativeBody> nativeBodies = new HashMap<>();
    private final Map<BodyPair, ConstraintBinding> nativeConstraints = new HashMap<>();
    private final double originX;
    private final double originY;
    private boolean closed;

    /** Creates a shared Jolt system with a worker pool sized for the current desktop. */
    public JoltPhysicsSpace(GameState state) {
        this(state, Math.max(1, Math.min(4, Runtime.getRuntime().availableProcessors() - 1)));
    }

    /** Creates a shared Jolt system with a caller-selected worker count. */
    public JoltPhysicsSpace(GameState state, int workerCount) {
        this.state = Objects.requireNonNull(state, "state");
        if (workerCount < 1) {
            throw new IllegalArgumentException("Jolt needs at least one worker");
        }
        JoltPhysicsRuntime.initialize();
        contactCounter = new ContactCounter();
        Vec2 initialOrigin = initialOrigin(state);
        originX = initialOrigin.x;
        originY = initialOrigin.y;
        objectFilter = new ObjectLayerPairFilterTable(3);
        objectFilter.enableCollision(STATIC_LAYER, DYNAMIC_LAYER);
        objectFilter.enableCollision(DYNAMIC_LAYER, DYNAMIC_LAYER);
        layers = new BroadPhaseLayerInterfaceTable(3, 2);
        layers.mapObjectToBroadPhaseLayer(STATIC_LAYER, 0);
        layers.mapObjectToBroadPhaseLayer(DYNAMIC_LAYER, 0);
        layers.mapObjectToBroadPhaseLayer(NO_COLLISION_LAYER, 1);
        broadPhaseFilter = new ObjectVsBroadPhaseLayerFilterTable(layers, 2, objectFilter, 3);
        world = new PhysicsSystem();
        world.init(16_384, 0, 65_536, 16_384, layers, broadPhaseFilter, objectFilter);
        world.setGravity(0, 0, 0);
        world.setContactListener(contactCounter);
        bodyInterface = world.getBodyInterface();
        temporary = new TempAllocatorMalloc();
        jobs = new JobSystemThreadPool(Jolt.cMaxPhysicsJobs, Jolt.cMaxPhysicsBarriers, workerCount);
    }

    /** Advances one planar physics substep and writes dynamic component state back to its parent frames. */
    public void step(double seconds) {
        requireOpen();
        if (!Double.isFinite(seconds) || seconds <= 0 || seconds > Float.MAX_VALUE) {
            throw new IllegalArgumentException("Jolt step duration must be positive, finite and representable as a float");
        }
        float nativeSeconds = (float) seconds;
        if (nativeSeconds <= 0) {
            throw new IllegalArgumentException("Jolt step duration is too small for its float timestep API");
        }
        Map<Long, NativeDefinition> definitions = desiredBodies();
        synchronizeBodies(definitions, nativeSeconds);
        synchronizeConstraints();
        List<NativeBody> dynamicBodies = new ArrayList<>();
        Map<Long, RootState> initialStates = new HashMap<>();
        for (Map.Entry<Long, NativeBody> entry : nativeBodies.entrySet()) {
            NativeBody nativeBody = entry.getValue();
            if (nativeBody.dynamicBody != null) {
                dynamicBodies.add(nativeBody);
                initialStates.put(entry.getKey(), readNativeState(nativeBody));
                submitAccumulatedLoads(entry.getKey(), nativeBody.dynamicBody);
            }
        }
        dynamicBodies.sort(new Comparator<NativeBody>() {
            @Override
            public int compare(NativeBody first, NativeBody second) {
                return Integer.compare(first.dynamicBody.getDepth(), second.dynamicBody.getDepth());
            }
        });
        contactCounter.reset();
        world.update(nativeSeconds, 1, temporary, jobs);
        for (NativeBody nativeBody : dynamicBodies) {
            exportState(nativeBody.dynamicBody, readNativeState(nativeBody), initialStates.get(nativeBody.dynamicBody.getID().getValue()), seconds);
            nativeBody.stateRevision = stateRevision(nativeBody.dynamicBody);
        }
        for (NativeBody nativeBody : dynamicBodies) {
            nativeBody.dynamicBody.clearForces();
            nativeBody.dynamicBody.clearImpulses();
        }
    }

    /** {@return the greatest local attachment separation among registered point connections} */
    public double maximumConnectionError() {
        double maximum = 0;
        for (Connection connection : state.construction.getConnections()) {
            if (!(connection instanceof PointConnection point)) {
                continue;
            }
            Component firstComponent = state.construction.getComponent(point.getFirstComponentID());
            Component secondComponent = state.construction.getComponent(point.getSecondComponentID());
            if (!(firstComponent instanceof PhysicalBody first) || !(secondComponent instanceof PhysicalBody second)) {
                continue;
            }
            Vec2 secondPoint = ReferenceFrameTransform.transformPosition(second, first, point.getSecondAttachmentPoint(), state.identities);
            Vec2 firstPoint = point.getFirstAttachmentPoint();
            maximum = Math.max(maximum, Math.hypot(firstPoint.x - secondPoint.x, firstPoint.y - secondPoint.y));
        }
        return maximum;
    }

    /** {@return the greatest world-space separation between native constraint pivots, in meters} */
    public double maximumNativeConstraintError() {
        double maximum = 0;
        for (ConstraintBinding binding : nativeConstraints.values()) {
            RVec3 first = new RVec3();
            RVec3 second = new RVec3();
            binding.constraint.getBody1PivotLocation(first);
            binding.constraint.getBody2PivotLocation(second);
            maximum = Math.max(maximum, Math.hypot(first.xx() - second.xx(), first.yy() - second.yy()));
        }
        return maximum;
    }

    /** {@return number of transient native bodies currently registered in Jolt} */
    public int nativeBodyCount() {
        return nativeBodies.size();
    }

    /** {@return number of native constraints currently registered in Jolt} */
    public int nativeConstraintCount() {
        return nativeConstraints.size();
    }

    /** {@return contact callbacks received during the most recent step} */
    public int lastStepContactCount() {
        return contactCounter.count.get();
    }

    /** {@return greatest contact penetration reported during the most recent step, in meters} */
    public double lastStepMaximumPenetration() {
        return Double.longBitsToDouble(contactCounter.maximumPenetrationBits.get());
    }

    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        for (ConstraintBinding binding : nativeConstraints.values()) {
            world.removeConstraint(binding.constraint);
            binding.constraint.close();
        }
        nativeConstraints.clear();
        for (NativeBody nativeBody : nativeBodies.values()) {
            bodyInterface.removeBody(nativeBody.bodyId);
            bodyInterface.destroyBody(nativeBody.bodyId);
            nativeBody.shape.close();
        }
        nativeBodies.clear();
        world.close();
        jobs.close();
        temporary.close();
        contactCounter.close();
        broadPhaseFilter.close();
        layers.close();
        objectFilter.close();
    }

    private void synchronizeBodies(Map<Long, NativeDefinition> definitions, float seconds) {
        List<Long> recreate = new ArrayList<>();
        for (Map.Entry<Long, NativeBody> entry : nativeBodies.entrySet()) {
            NativeDefinition definition = definitions.get(entry.getKey());
            NativeBody nativeBody = entry.getValue();
            if (definition == null || !nativeBody.matches(definition)) {
                recreate.add(entry.getKey());
            }
        }
        for (long id : recreate) {
            removeConstraintsFor(id);
            destroyNativeBody(id);
        }
        for (Map.Entry<Long, NativeDefinition> entry : definitions.entrySet()) {
            NativeBody nativeBody = nativeBodies.get(entry.getKey());
            if (nativeBody == null) {
                nativeBody = createNativeBody(entry.getValue());
                nativeBodies.put(entry.getKey(), nativeBody);
            }
            NativeDefinition definition = entry.getValue();
            if (definition.dynamicBody == null) {
                moveKinematic(nativeBody, definition, seconds);
            } else if (nativeBody.stateRevision != stateRevision(definition.dynamicBody)) {
                resetDynamicBody(nativeBody, definition.dynamicBody);
                nativeBody.stateRevision = stateRevision(definition.dynamicBody);
            }
            if (Double.compare(nativeBody.friction, definition.friction) != 0) {
                bodyInterface.setFriction(nativeBody.bodyId, checkedFloat(definition.friction, "friction"));
                nativeBody.friction = definition.friction;
            }
            if (Double.compare(nativeBody.restitution, definition.restitution) != 0) {
                bodyInterface.setRestitution(nativeBody.bodyId, checkedFloat(definition.restitution, "restitution"));
                nativeBody.restitution = definition.restitution;
            }
        }
    }

    private NativeBody createNativeBody(NativeDefinition definition) {
        Vec2 centerOfMass = definition.centerOfMass();
        ShapeRefC shape = JoltShapeFactory.create(definition.geometry, centerOfMass);
        RootState root = rootState(definition.frame, centerOfMass);
        Vec2 position = root.centerPosition();
        Quat rotation = quaternion(root.orientation());
        EMotionType motionType = definition.dynamicBody == null ? EMotionType.Kinematic : EMotionType.Dynamic;
        int objectLayer = definition.dynamicBody == null ? DYNAMIC_LAYER : definition.collidable ? DYNAMIC_LAYER : NO_COLLISION_LAYER;
        try {
            int bodyId;
            try (BodyCreationSettings settings = new BodyCreationSettings(shape, new RVec3(position.x, position.y, 0), rotation, motionType, objectLayer)) {
                settings.setAllowedDofs(EAllowedDofs.Plane2D);
                settings.setFriction(checkedFloat(definition.friction, "friction"));
                settings.setRestitution(checkedFloat(definition.restitution, "restitution"));
                if (definition.dynamicBody != null) {
                    settings.setAllowSleeping(false);
                    settings.setLinearDamping(0);
                    settings.setAngularDamping(0);
                    settings.setMaxLinearVelocity(1e8f);
                    settings.setMaxAngularVelocity(1e6f);
                    settings.setLinearVelocity(vector(root.centerVelocity()));
                    settings.setAngularVelocity(0, 0, checkedFloat(root.angularVelocity(), "angular velocity"));
                    try (MassProperties properties = new MassProperties(); com.github.stephengold.joltjni.Mat44 inertia = new com.github.stephengold.joltjni.Mat44()) {
                        properties.setMass(checkedFloat(definition.mass, "mass"));
                        float moment = checkedFloat(definition.momentOfInertia, "moment of inertia");
                        inertia.setDiagonal3(new Vec3(moment, moment, moment));
                        properties.setInertia(inertia);
                        settings.setMassPropertiesOverride(properties);
                        settings.setOverrideMassProperties(EOverrideMassProperties.MassAndInertiaProvided);
                        bodyId = bodyInterface.createAndAddBody(settings, EActivation.Activate);
                    }
                } else {
                    bodyId = bodyInterface.createAndAddBody(settings, EActivation.Activate);
                }
            }
            if (bodyId == Jolt.cInvalidBodyId) {
                throw new IllegalStateException("Jolt could not allocate a body for SpaceFlight ID " + definition.frame.getID());
            }
            NativeBody nativeBody = new NativeBody(bodyId, shape, definition);
            if (definition.dynamicBody != null) {
                nativeBody.stateRevision = stateRevision(definition.dynamicBody);
            }
            return nativeBody;
        } catch (RuntimeException exception) {
            if (shape.hasAssignedNativeObject()) {
                shape.close();
            }
            throw exception;
        }
    }

    private void moveKinematic(NativeBody nativeBody, NativeDefinition definition, float seconds) {
        RootState root = rootState(definition.frame, definition.centerOfMass());
        Vec2 position = root.centerPosition();
        bodyInterface.moveKinematic(nativeBody.bodyId, new RVec3(position.x, position.y, 0), quaternion(root.orientation()), seconds);
    }

    private void resetDynamicBody(NativeBody nativeBody, PhysicalBody body) {
        RootState root = rootState(body, body.getCenterOfMass());
        Vec2 position = root.centerPosition();
        bodyInterface.setPositionRotationAndVelocity(nativeBody.bodyId, new RVec3(position.x, position.y, 0), quaternion(root.orientation()), vector(root.centerVelocity()), new Vec3(0, 0, checkedFloat(root.angularVelocity(), "angular velocity")));
        bodyInterface.activateBody(nativeBody.bodyId);
    }

    private void synchronizeConstraints() {
        Map<BodyPair, PointGroup> desired = desiredConstraints();
        if (constraintsMatch(desired)) {
            return;
        }
        for (ConstraintBinding binding : nativeConstraints.values()) {
            world.removeConstraint(binding.constraint);
            binding.constraint.close();
        }
        nativeConstraints.clear();
        for (Map.Entry<BodyPair, PointGroup> entry : desired.entrySet()) {
            PointGroup group = entry.getValue();
            if (!nativeBodies.containsKey(group.firstId) || !nativeBodies.containsKey(group.secondId)) {
                continue;
            }
            TwoBodyConstraint constraint = createConstraint(group);
            constraint.setNumPositionStepsOverride(16);
            constraint.setNumVelocityStepsOverride(16);
            world.addConstraint(constraint);
            nativeConstraints.put(entry.getKey(), new ConstraintBinding(constraint, group.connectionIds()));
        }
    }

    private TwoBodyConstraint createConstraint(PointGroup group) {
        NativeBody firstNative = nativeBodies.get(group.firstId);
        NativeBody secondNative = nativeBodies.get(group.secondId);
        Component firstComponent = state.construction.getComponent(new ID(group.firstId));
        Component secondComponent = state.construction.getComponent(new ID(group.secondId));
        if (!(firstComponent instanceof PhysicalBody first) || !(secondComponent instanceof PhysicalBody second)) {
            throw new IllegalStateException("Point connection endpoints must be physical components");
        }
        Vec2 firstCom = first.getCenterOfMass();
        Vec2 secondCom = second.getCenterOfMass();
        PointConnection firstConnection = group.connections.get(0);
        Vec2 firstAnchor = group.firstPoint(firstConnection);
        Vec2 secondAnchor = group.secondPoint(firstConnection);
        if (group.hasDistinctPlanarAnchors()) {
            PointConnection secondConnection = group.distinctConnection();
            Vec2 secondFirstAnchor = group.firstPoint(secondConnection);
            Vec2 secondSecondAnchor = group.secondPoint(secondConnection);
            Vec2 firstAxis = normalizedDifference(firstAnchor, secondFirstAnchor);
            Vec2 secondAxis = normalizedDifference(secondAnchor, secondSecondAnchor);
            try (FixedConstraintSettings settings = new FixedConstraintSettings()) {
                settings.setSpace(EConstraintSpace.LocalToBodyCom);
                settings.setAutoDetectPoint(false);
                settings.setPoint1(firstAnchor.x - firstCom.x, firstAnchor.y - firstCom.y, 0);
                settings.setPoint2(secondAnchor.x - secondCom.x, secondAnchor.y - secondCom.y, 0);
                settings.setAxisX1(checkedFloat(firstAxis.x, "first constraint axis x"), checkedFloat(firstAxis.y, "first constraint axis y"), 0);
                settings.setAxisY1(checkedFloat(-firstAxis.y, "first constraint axis y"), checkedFloat(firstAxis.x, "first constraint axis x"), 0);
                settings.setAxisX2(checkedFloat(secondAxis.x, "second constraint axis x"), checkedFloat(secondAxis.y, "second constraint axis y"), 0);
                settings.setAxisY2(checkedFloat(-secondAxis.y, "second constraint axis y"), checkedFloat(secondAxis.x, "second constraint axis x"), 0);
                return bodyInterface.createConstraint(settings, firstNative.bodyId, secondNative.bodyId);
            }
        }
        try (PointConstraintSettings settings = new PointConstraintSettings()) {
            settings.setSpace(EConstraintSpace.LocalToBodyCom);
            settings.setPoint1(firstAnchor.x - firstCom.x, firstAnchor.y - firstCom.y, 0);
            settings.setPoint2(secondAnchor.x - secondCom.x, secondAnchor.y - secondCom.y, 0);
            return bodyInterface.createConstraint(settings, firstNative.bodyId, secondNative.bodyId);
        }
    }

    private Map<BodyPair, PointGroup> desiredConstraints() {
        Map<BodyPair, PointGroup> result = new LinkedHashMap<>();
        for (Connection connection : state.construction.getConnections()) {
            if (!(connection instanceof PointConnection point)) {
                continue;
            }
            long firstId = point.getFirstComponentID().getValue();
            long secondId = point.getSecondComponentID().getValue();
            if (!nativeBodies.containsKey(firstId) || !nativeBodies.containsKey(secondId)) {
                continue;
            }
            BodyPair key = BodyPair.of(firstId, secondId);
            PointGroup group = result.get(key);
            if (group == null) {
                group = new PointGroup(firstId, secondId);
                result.put(key, group);
            }
            group.connections.add(point);
        }
        return result;
    }

    private boolean constraintsMatch(Map<BodyPair, PointGroup> desired) {
        if (desired.size() != nativeConstraints.size()) {
            return false;
        }
        for (Map.Entry<BodyPair, PointGroup> entry : desired.entrySet()) {
            ConstraintBinding current = nativeConstraints.get(entry.getKey());
            if (current == null || !current.connectionIds.equals(entry.getValue().connectionIds())) {
                return false;
            }
        }
        return true;
    }

    private void removeConstraintsFor(long bodyId) {
        List<BodyPair> remove = new ArrayList<>();
        for (Map.Entry<BodyPair, ConstraintBinding> entry : nativeConstraints.entrySet()) {
            if (entry.getKey().contains(bodyId)) {
                world.removeConstraint(entry.getValue().constraint);
                entry.getValue().constraint.close();
                remove.add(entry.getKey());
            }
        }
        for (BodyPair pair : remove) {
            nativeConstraints.remove(pair);
        }
    }

    private void destroyNativeBody(long id) {
        NativeBody nativeBody = nativeBodies.remove(id);
        if (nativeBody == null) {
            return;
        }
        bodyInterface.removeBody(nativeBody.bodyId);
        bodyInterface.destroyBody(nativeBody.bodyId);
        nativeBody.shape.close();
    }

    private Map<Long, NativeDefinition> desiredBodies() {
        Map<Long, NativeDefinition> definitions = new LinkedHashMap<>();
        for (PhysicalBody body : state.physics) {
            if (body instanceof Component component) {
                boolean collidable = body instanceof Collidable participant && state.collidables.contains(participant);
                definitions.put(body.getID().getValue(), definition(component, collidable, body));
            }
        }
        for (Collidable collidable : state.collidables) {
            if (collidable instanceof Component component) {
                PhysicalBody activeBody = component instanceof PhysicalBody physical && state.physics.contains(physical) ? physical : null;
                definitions.put(component.getID().getValue(), definition(component, true, activeBody));
            } else if (collidable instanceof CelestialBody celestial) {
                definitions.put(celestial.getID().getValue(), new NativeDefinition(celestial, celestial.getCollider().getGeometry(), true, null,
                        celestial.getMass(), celestial.getMomentOfInertia(), celestial.getFrictionCoefficient(), celestial.getRestitutionCoefficient(), celestial.getCenterOfMass()));
            }
        }
        return definitions;
    }

    private NativeDefinition definition(Component component, boolean collidable, PhysicalBody dynamicBody) {
        Geometry geometry = component.getGeometry();
        double mass = dynamicBody == null ? component.getMass() : dynamicBody.getMass();
        double moment = dynamicBody == null ? component.getMomentOfInertia() : dynamicBody.getMomentOfInertia();
        double friction = dynamicBody == null ? 0 : dynamicBody.getFrictionCoefficient();
        double restitution = dynamicBody == null ? 0 : dynamicBody.getRestitutionCoefficient();
        Vec2 centerOfMass = dynamicBody == null ? component.getCenterOfMass() : dynamicBody.getCenterOfMass();
        return new NativeDefinition(component, geometry, collidable, dynamicBody, mass, moment, friction, restitution, new Vec2(centerOfMass));
    }

    private void submitAccumulatedLoads(long id, PhysicalBody body) {
        NativeBody nativeBody = nativeBodies.get(id);
        Vec2 force = body.getAccumulatedForce();
        Vec2 impulse = body.getAccumulatedImpulse();
        ImmutableReferenceFrame parent = ReferenceFrameTransform.parentOf(body, state.identities);
        KinematicTransform parentToRoot = new KinematicTransform();
        ReferenceFrameTransform.resolveKinematicToRoot(parent, state.identities, parentToRoot);
        Vec2 rootForce = new Vec2(0, 0);
        parentToRoot.transformDirection(force, rootForce);
        Vec2 rootImpulse = new Vec2(0, 0);
        parentToRoot.transformDirection(impulse, rootImpulse);
        if (rootForce.x != 0 || rootForce.y != 0) {
            bodyInterface.addForce(nativeBody.bodyId, checkedFloat(rootForce.x, "force x"), checkedFloat(rootForce.y, "force y"), 0);
        }
        double torque = body.getAccumulatedTorque();
        if (torque != 0) {
            bodyInterface.addTorque(nativeBody.bodyId, 0, 0, checkedFloat(torque, "torque"));
        }
        if (rootImpulse.x != 0 || rootImpulse.y != 0) {
            bodyInterface.addImpulse(nativeBody.bodyId, checkedFloat(rootImpulse.x, "impulse x"), checkedFloat(rootImpulse.y, "impulse y"), 0);
        }
        double angularImpulse = body.getAccumulatedAngularImpulse();
        if (angularImpulse != 0) {
            bodyInterface.addAngularImpulse(nativeBody.bodyId, 0, 0, checkedFloat(angularImpulse, "angular impulse"));
        }
    }

    private RootState readNativeState(NativeBody nativeBody) {
        RVec3 position = bodyInterface.getPosition(nativeBody.bodyId);
        Vec3 velocity = bodyInterface.getLinearVelocity(nativeBody.bodyId);
        Vec3 angularVelocity = bodyInterface.getAngularVelocity(nativeBody.bodyId);
        Quat rotation = bodyInterface.getRotation(nativeBody.bodyId);
        double angle = Math.atan2(2 * (rotation.getW() * rotation.getZ() + rotation.getX() * rotation.getY()), 1 - 2 * (rotation.getY() * rotation.getY() + rotation.getZ() * rotation.getZ()));
        return new RootState(new Vec2(number(position.getX()), number(position.getY())), new Vec2(velocity.getX(), velocity.getY()), angle, angularVelocity.getZ());
    }

    private void exportState(PhysicalBody body, RootState current, RootState previous, double seconds) {
        if (previous == null) {
            throw new IllegalStateException("A native component body has no initial state");
        }
        ImmutableReferenceFrame parent = ReferenceFrameTransform.parentOf(body, state.identities);
        KinematicTransform parentToRoot = new KinematicTransform();
        ReferenceFrameTransform.resolveKinematicToRoot(parent, state.identities, parentToRoot);
        Vec2 parentPosition = new Vec2(0, 0);
        parentToRoot.getTranslation(parentPosition);
        Angle2D parentOrientation = new Angle2D();
        parentToRoot.getRotation(parentOrientation);
        Vec2 parentPositionInSimulation = toSimulationPosition(parentPosition);
        Vec2 center = inversePosition(parentPositionInSimulation, parentOrientation, current.centerPosition());
        Angle2D orientation = new Angle2D(current.orientation() - parentOrientation.getTheta());
        Vec2 baseVelocity = new Vec2(0, 0);
        parentToRoot.transformVelocity(center, new Vec2(0, 0), baseVelocity);
        Vec2 centerVelocity = parentOrientation.inverseRotate(new Vec2(current.centerVelocity().x - baseVelocity.x, current.centerVelocity().y - baseVelocity.y));
        double angularVelocity = current.angularVelocity() - parentToRoot.getAngularVelocity();
        Vec2 localCenterOffset = orientation.rotate(body.getCenterOfMass());
        Vec2 originPosition = new Vec2(center.x - localCenterOffset.x, center.y - localCenterOffset.y);
        Vec2 originVelocity = new Vec2(centerVelocity.x + angularVelocity * localCenterOffset.y, centerVelocity.y - angularVelocity * localCenterOffset.x);
        Vec2 rootAcceleration = new Vec2((current.centerVelocity().x - previous.centerVelocity().x) / seconds, (current.centerVelocity().y - previous.centerVelocity().y) / seconds);
        double rootAngularAcceleration = (current.angularVelocity() - previous.angularVelocity()) / seconds;
        Vec2 frameBaseAcceleration = new Vec2(0, 0);
        parentToRoot.transformAcceleration(center, centerVelocity, new Vec2(0, 0), frameBaseAcceleration);
        Vec2 centerAcceleration = parentOrientation.inverseRotate(new Vec2(rootAcceleration.x - frameBaseAcceleration.x, rootAcceleration.y - frameBaseAcceleration.y));
        double angularAcceleration = rootAngularAcceleration - parentToRoot.getAngularAcceleration();
        double omegaSquared = angularVelocity * angularVelocity;
        Vec2 originAcceleration = new Vec2(centerAcceleration.x + angularAcceleration * localCenterOffset.y + omegaSquared * localCenterOffset.x,
                centerAcceleration.y - angularAcceleration * localCenterOffset.x + omegaSquared * localCenterOffset.y);
        body.setPosition(originPosition);
        body.setOrientation(orientation);
        body.setVelocity(originVelocity);
        body.setAcceleration(originAcceleration);
        body.setAngularVelocity(angularVelocity);
        body.setAngularAcceleration(angularAcceleration);
    }

    private RootState rootState(ImmutableReferenceFrame frame, Vec2 centerOfMass) {
        KinematicTransform transform = new KinematicTransform();
        ReferenceFrameTransform.resolveKinematicToRoot(frame, state.identities, transform);
        Vec2 centerPosition = new Vec2(0, 0);
        transform.transformPosition(centerOfMass, centerPosition);
        Vec2 centerVelocity = new Vec2(0, 0);
        transform.transformVelocity(centerOfMass, new Vec2(0, 0), centerVelocity);
        Angle2D orientation = new Angle2D();
        transform.getRotation(orientation);
        return new RootState(toSimulationPosition(centerPosition), centerVelocity, orientation.getTheta(), transform.getAngularVelocity());
    }

    private Vec2 toSimulationPosition(Vec2 rootPosition) {
        return new Vec2(rootPosition.x - originX, rootPosition.y - originY);
    }

    private static Vec2 inversePosition(Vec2 translation, Angle2D orientation, Vec2 rootPosition) {
        return orientation.inverseRotate(new Vec2(rootPosition.x - translation.x, rootPosition.y - translation.y));
    }

    private static Quat quaternion(double angle) {
        return new Quat(0, 0, (float) Math.sin(angle * 0.5), (float) Math.cos(angle * 0.5));
    }

    private static Vec3 vector(Vec2 value) {
        return new Vec3(checkedFloat(value.x, "velocity x"), checkedFloat(value.y, "velocity y"), 0);
    }

    private static double number(Object value) {
        return ((Number) value).doubleValue();
    }

    private static float checkedFloat(double value, String property) {
        if (!Double.isFinite(value) || Math.abs(value) > Float.MAX_VALUE) {
            throw new IllegalArgumentException(property + " is outside Jolt's float API range");
        }
        return (float) value;
    }

    private static long stateRevision(PhysicalBody body) {
        if (!(body instanceof AbstractPhysicalBody abstractBody)) {
            throw new IllegalArgumentException("Jolt component synchronization requires SpaceFlight's abstract body implementation");
        }
        return abstractBody.getStateRevision();
    }

    private static Vec2 normalizedDifference(Vec2 first, Vec2 second) {
        double x = second.x - first.x;
        double y = second.y - first.y;
        double length = Math.hypot(x, y);
        if (!(length > FIXED_AXIS_EPSILON)) {
            throw new IllegalArgumentException("Fixed point connections need distinct local anchors");
        }
        return new Vec2(x / length, y / length);
    }

    private static Vec2 initialOrigin(GameState state) {
        for (CelestialBody body : state.universe.bodies) {
            if (body.getKind() == CelestialBody.Kind.PLANET) {
                return body.getUniverseCenterOfMassPosition();
            }
        }
        for (CelestialBody body : state.universe.bodies) {
            return body.getUniverseCenterOfMassPosition();
        }
        for (PhysicalBody body : state.physics) {
            if (body instanceof Component) {
                return ReferenceFrameTransform.capture(body, state.identities).origin();
            }
        }
        return new Vec2(0, 0);
    }

    private void requireOpen() {
        if (closed) {
            throw new IllegalStateException("Jolt physics space is closed");
        }
    }

    private record NativeDefinition(ImmutableReferenceFrame frame, Geometry geometry, boolean collidable, PhysicalBody dynamicBody, double mass, double momentOfInertia, double friction, double restitution, Vec2 centerOfMass) { }

    private static final class NativeBody {
        private final int bodyId;
        private final ShapeRefC shape;
        private final boolean collidable;
        private final boolean dynamic;
        private final Geometry geometry;
        private final double mass;
        private final double moment;
        private double friction;
        private double restitution;
        private final double centerX;
        private final double centerY;
        private PhysicalBody dynamicBody;
        private long stateRevision;

        private NativeBody(int bodyId, ShapeRefC shape, NativeDefinition definition) {
            this.bodyId = bodyId;
            this.shape = shape;
            collidable = definition.collidable;
            dynamic = definition.dynamicBody != null;
            geometry = definition.geometry;
            mass = definition.mass;
            moment = definition.momentOfInertia;
            friction = definition.friction;
            restitution = definition.restitution;
            centerX = definition.centerOfMass.x;
            centerY = definition.centerOfMass.y;
            dynamicBody = definition.dynamicBody;
        }

        private boolean matches(NativeDefinition definition) {
            return collidable == definition.collidable && dynamic == (definition.dynamicBody != null) && geometry.equals(definition.geometry)
                    && Double.compare(mass, definition.mass) == 0 && Double.compare(moment, definition.momentOfInertia) == 0
                    && Double.compare(centerX, definition.centerOfMass.x) == 0 && Double.compare(centerY, definition.centerOfMass.y) == 0;
        }
    }

    private record BodyPair(long first, long second) {
        private static BodyPair of(long first, long second) {
            return first < second ? new BodyPair(first, second) : new BodyPair(second, first);
        }

        private boolean contains(long id) {
            return first == id || second == id;
        }
    }

    private record ConstraintBinding(TwoBodyConstraint constraint, List<Long> connectionIds) { }

    private static final class PointGroup {
        private final long firstId;
        private final long secondId;
        private final List<PointConnection> connections = new ArrayList<>();

        private PointGroup(long firstId, long secondId) {
            this.firstId = firstId;
            this.secondId = secondId;
        }

        private List<Long> connectionIds() {
            List<Long> ids = new ArrayList<>(connections.size());
            for (PointConnection connection : connections) {
                ids.add(connection.getID().getValue());
            }
            return ids;
        }

        private Vec2 firstPoint(PointConnection connection) {
            return connection.getFirstComponentID().getValue() == firstId ? connection.getFirstAttachmentPoint() : connection.getSecondAttachmentPoint();
        }

        private Vec2 secondPoint(PointConnection connection) {
            return connection.getFirstComponentID().getValue() == secondId ? connection.getFirstAttachmentPoint() : connection.getSecondAttachmentPoint();
        }

        private boolean hasDistinctPlanarAnchors() {
            if (connections.size() < 2) {
                return false;
            }
            for (int i = 1; i < connections.size(); i++) {
                Vec2 first = firstPoint(connections.get(0));
                Vec2 firstCandidate = firstPoint(connections.get(i));
                Vec2 second = secondPoint(connections.get(0));
                Vec2 secondCandidate = secondPoint(connections.get(i));
                if (Math.hypot(first.x - firstCandidate.x, first.y - firstCandidate.y) > FIXED_AXIS_EPSILON
                        && Math.hypot(second.x - secondCandidate.x, second.y - secondCandidate.y) > FIXED_AXIS_EPSILON) {
                    return true;
                }
            }
            return false;
        }

        private PointConnection distinctConnection() {
            PointConnection first = connections.get(0);
            for (int i = 1; i < connections.size(); i++) {
                PointConnection candidate = connections.get(i);
                Vec2 firstPoint = firstPoint(first);
                Vec2 candidateFirstPoint = firstPoint(candidate);
                Vec2 secondPoint = secondPoint(first);
                Vec2 candidateSecondPoint = secondPoint(candidate);
                if (Math.hypot(firstPoint.x - candidateFirstPoint.x, firstPoint.y - candidateFirstPoint.y) > FIXED_AXIS_EPSILON
                        && Math.hypot(secondPoint.x - candidateSecondPoint.x, secondPoint.y - candidateSecondPoint.y) > FIXED_AXIS_EPSILON) {
                    return candidate;
                }
            }
            throw new IllegalStateException("Point group was not distinct when selecting fixed anchors");
        }
    }

    private record RootState(Vec2 centerPosition, Vec2 centerVelocity, double orientation, double angularVelocity) { }

    private static final class ContactCounter extends CustomContactListener {
        private final AtomicInteger count = new AtomicInteger();
        private final AtomicLong maximumPenetrationBits = new AtomicLong(Double.doubleToRawLongBits(0));

        @Override
        public void onContactAdded(long body1Id, long body2Id, long manifoldAddress, long settingsAddress) {
            record(manifoldAddress);
        }

        @Override
        public void onContactPersisted(long body1Id, long body2Id, long manifoldAddress, long settingsAddress) {
            record(manifoldAddress);
        }

        private void record(long manifoldAddress) {
            ContactManifold manifold = new ContactManifold(manifoldAddress);
            count.incrementAndGet();
            double penetration = Math.max(0, manifold.getPenetrationDepth());
            long candidate = Double.doubleToRawLongBits(penetration);
            long current;
            do {
                current = maximumPenetrationBits.get();
                if (Double.longBitsToDouble(current) >= penetration) {
                    return;
                }
            } while (!maximumPenetrationBits.compareAndSet(current, candidate));
        }

        private void reset() {
            count.set(0);
            maximumPenetrationBits.set(Double.doubleToRawLongBits(0));
        }
    }
}
