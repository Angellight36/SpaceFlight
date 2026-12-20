package com.angellight.spacegame.physics;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import com.angellight.spacegame.GameState;
import com.angellight.spacegame.ID;
import com.angellight.spacegame.collision.Collidable;
import com.angellight.spacegame.construction.Component;
import com.angellight.spacegame.construction.Connection;
import com.angellight.spacegame.construction.PointConnection;
import com.angellight.spacegame.math.Vec2;
import com.angellight.spacegame.world.CelestialBody;
import com.github.stephengold.joltjni.JobSystemThreadPool;
import com.github.stephengold.joltjni.Jolt;
import com.github.stephengold.joltjni.TempAllocatorMalloc;

/** Owns nearby planar Jolt spaces and transfers authoritative SpaceFlight bodies between them. */
public final class JoltPhysicsSpace implements AutoCloseable {
    static final boolean PROFILE = Boolean.getBoolean("spaceflight.jolt.profile");
    private static final double JOIN_DISTANCE = 2000;
    private static final double REBASE_DISTANCE = 5000;
    private static final int RECONSIDER_STEPS = 60;
    private final GameState state;
    private final int workerCount;
    private final int maxBodies;
    private final int maxPairs;
    private final int maxContacts;
    private final ArrayList<Space> spaces = new ArrayList<>();
    private final ArrayList<CelestialBody> proxyScratch = new ArrayList<>();
    private final KinematicTransform motion = new KinematicTransform();
    private final SpatialTransform spatial = new SpatialTransform();
    private final Vec2 point = new Vec2(0, 0);
    private final Vec2 velocity = new Vec2(0, 0);
    private final Vec2 acceleration = new Vec2(0, 0);
    private final Vec2 force = new Vec2(0, 0);
    private final Vec2 other = new Vec2(0, 0);
    private final Vec2 zero = new Vec2(0, 0);
    private JobSystemThreadPool jobs;
    private TempAllocatorMalloc temporary;
    private long physicsRevision = Long.MIN_VALUE;
    private long collisionRevision = Long.MIN_VALUE;
    private long connectionRevision = Long.MIN_VALUE;
    private int steps;
    private boolean prepared;
    private double preparedSeconds;
    private boolean closed;
    private boolean failed;
    private long syncNanos;
    private long nativeNanos;
    private long exportNanos;
    private long frameNanos;

    /** Creates local worlds lazily using the default worker and capacity limits. */
    public JoltPhysicsSpace(GameState state) {
        this(state, Math.max(1, Math.min(4, Runtime.getRuntime().availableProcessors() - 1)));
    }

    /** Creates local worlds lazily using a caller-selected worker count. */
    public JoltPhysicsSpace(GameState state, int workerCount) {
        this(state, workerCount, Integer.getInteger("spaceflight.jolt.maxBodies", 16384), Integer.getInteger("spaceflight.jolt.maxPairs", 65536), Integer.getInteger("spaceflight.jolt.maxContacts", 16384));
    }

    /** Sets per-world native capacity limits. Exhaustion is reported to the caller. */
    public JoltPhysicsSpace(GameState state, int workerCount, int maxBodies, int maxPairs, int maxContacts) {
        this.state = Objects.requireNonNull(state, "state");
        if (workerCount < 1 || maxBodies < 1 || maxBodies > 8388608 || maxPairs < 1 || maxContacts < 1) {
            throw new IllegalArgumentException("Invalid Jolt worker count or capacity");
        }
        this.workerCount = workerCount;
        this.maxBodies = maxBodies;
        this.maxPairs = maxPairs;
        this.maxContacts = maxContacts;
    }

    /** Prepares local coordinates and loads before celestial frames advance. */
    public void prepareStep(double seconds) {
        prepareStep(seconds, true);
    }

    private void prepareStep(double seconds, boolean celestialForcesPrepared) {
        requireOpen();
        if (prepared) throw new IllegalStateException("A Jolt step is already prepared");
        if (!Double.isFinite(seconds) || seconds <= 0 || seconds > Float.MAX_VALUE || (float) seconds == 0) {
            throw new IllegalArgumentException("Jolt step duration must be positive and representable as a float");
        }
        long start = PROFILE ? System.nanoTime() : 0;
        syncNanos = nativeNanos = exportNanos = frameNanos = 0;
        try {
            boolean topologyChanged = physicsRevision != state.physics.getRevision() || collisionRevision != state.collidables.getRevision()
                    || connectionRevision != state.construction.getConnectionRevision();
            if (topologyChanged || reconsider() || hierarchyChanged() || needsRebuild(seconds)) {
                rebuild(seconds, celestialForcesPrepared ? seconds : 0);
            }
            for (Space space : spaces) {
                findProxies(space, seconds, proxyScratch);
                if (!same(space.proxies, proxyScratch)) {
                    space.proxies.clear();
                    space.proxies.addAll(proxyScratch);
                    if (!space.local.canHold(space.members.size() + space.proxies.size())) {
                        rebuild(seconds, celestialForcesPrepared ? seconds : 0);
                        break;
                    }
                    space.local.setMembers(space.members, space.proxies);
                }
            }
            if (connectionRevision != state.construction.getConnectionRevision()) {
                for (Space space : spaces) space.local.connectionsChanged();
            }
            physicsRevision = state.physics.getRevision();
            collisionRevision = state.collidables.getRevision();
            connectionRevision = state.construction.getConnectionRevision();
            for (Space space : spaces) space.local.prepare(celestialForcesPrepared ? seconds : 0);
            prepared = true;
            preparedSeconds = seconds;
            if (PROFILE) {
                syncNanos = System.nanoTime() - start;
                for (Space space : spaces) frameNanos += space.local.takeFrameNanos();
            }
        } catch (RuntimeException | Error exception) {
            failed = true;
            throw exception;
        }
    }

    /** Advances one substep, preparing it automatically when called outside GameSimulation. */
    public void step(double seconds) {
        requireOpen();
        if (!prepared) prepareStep(seconds, false);
        if (seconds != preparedSeconds) throw new IllegalStateException("Jolt step duration differs from preparation");
        try {
            for (Space space : spaces) {
                long start = PROFILE ? System.nanoTime() : 0;
                space.local.advance(seconds);
                space.local.origin(space.origin);
                if (PROFILE) {
                    nativeNanos += space.local.nativeNanos();
                    exportNanos += space.local.exportNanos();
                    syncNanos += System.nanoTime() - start - space.local.nativeNanos() - space.local.exportNanos();
                    frameNanos += space.local.takeFrameNanos();
                }
            }
            prepared = false;
            steps++;
        } catch (RuntimeException | Error exception) {
            failed = true;
            throw exception;
        }
    }

    private boolean hierarchyChanged() {
        for (Space space : spaces) {
            for (PhysicalBody body : space.members) {
                FrameInfo previous = space.frames.get(body);
                if (previous == null || previous.depth != body.getDepth() || !Objects.equals(previous.parent, body.getParentID())
                        || previous.anchor != anchorOf(body)) return true;
            }
        }
        return false;
    }

    private boolean reconsider() {
        if (steps == 0) return true;
        if (steps % RECONSIDER_STEPS != 0) return false;
        for (Space space : spaces) {
            if (space.groupCount > 1 && space.radius > JOIN_DISTANCE) return true;
        }
        return false;
    }

    private boolean needsRebuild(double seconds) {
        for (int index = 0; index < spaces.size(); index++) {
            Space space = spaces.get(index);
            space.radius = measure(space.members, space.anchor, space.origin, seconds);
            if (!space.members.isEmpty()) {
                position(space.members.get(0), space.anchor, point);
                if (Math.hypot(point.x - space.origin.x, point.y - space.origin.y) > REBASE_DISTANCE) return true;
            }
            for (int otherIndex = 0; otherIndex < index; otherIndex++) {
                Space previous = spaces.get(otherIndex);
                inFrame(space.origin, space.anchor, previous.anchor, other);
                double travel = frameTravel(space.origin, space.anchor, previous.anchor, seconds);
                if (Math.hypot(other.x - previous.origin.x, other.y - previous.origin.y) <= space.radius + previous.radius + travel + JOIN_DISTANCE) return true;
            }
        }
        return false;
    }

    private void rebuild(double seconds, double velocityAdvance) {
        boolean hierarchyChanged = hierarchyChanged();
        ArrayList<Node> nodes = new ArrayList<>();
        IdentityHashMap<PhysicalBody, Node> byBody = new IdentityHashMap<>();
        Map<ID, Node> byId = new LinkedHashMap<>();
        for (int index = 0; index < state.physics.size(); index++) {
            PhysicalBody body = state.physics.get(index);
            if (body instanceof Component) addNode(body, nodes, byBody, byId);
        }
        for (int index = 0; index < state.collidables.size(); index++) {
            Collidable collidable = state.collidables.get(index);
            if (collidable instanceof Component) addNode(collidable, nodes, byBody, byId);
        }
        for (Connection connection : state.construction.getConnections()) {
            Node first = byId.get(connection.getFirstComponentID());
            Node second = byId.get(connection.getSecondComponentID());
            if (first != null && second != null) first.root().parent = second.root();
        }
        Map<Node, ArrayList<PhysicalBody>> groups = new LinkedHashMap<>();
        for (Node node : nodes) {
            Node root = node.root();
            ArrayList<PhysicalBody> members = groups.get(root);
            if (members == null) {
                members = new ArrayList<>();
                groups.put(root, members);
            }
            members.add(node.body);
        }
        ArrayList<Plan> plans = new ArrayList<>();
        for (ArrayList<PhysicalBody> group : groups.values()) {
            ImmutableReferenceFrame anchor = anchorOf(group.get(0));
            position(group.get(0), anchor, point);
            Vec2 origin = new Vec2(point);
            double radius = measure(group, anchor, origin, seconds);
            Plan selected = null;
            for (Plan plan : plans) {
                inFrame(origin, anchor, plan.anchor, other);
                double distance = Math.hypot(other.x - plan.origin.x, other.y - plan.origin.y);
                double travel = frameTravel(origin, anchor, plan.anchor, seconds);
                if (distance <= plan.radius + radius + travel + JOIN_DISTANCE) {
                    selected = plan;
                    plan.radius = Math.max(plan.radius, distance + radius + travel);
                    break;
                }
            }
            if (selected == null) {
                selected = new Plan(anchor, origin, radius);
                plans.add(selected);
            }
            selected.members.addAll(group);
            selected.groupCount++;
        }
        // A newly enlarged plan may bridge earlier plans.
        for (int index = 0; index < plans.size(); index++) {
            Plan first = plans.get(index);
            for (int next = index + 1; next < plans.size();) {
                Plan second = plans.get(next);
                inFrame(second.origin, second.anchor, first.anchor, other);
                double distance = Math.hypot(other.x - first.origin.x, other.y - first.origin.y);
                double travel = frameTravel(second.origin, second.anchor, first.anchor, seconds);
                if (distance <= first.radius + second.radius + travel + JOIN_DISTANCE) {
                    first.radius = Math.max(first.radius, distance + second.radius + travel);
                    first.members.addAll(second.members);
                    first.groupCount += second.groupCount;
                    plans.remove(next);
                    index = -1;
                    break;
                }
                next++;
            }
        }
        ArrayList<Space> old = new ArrayList<>(spaces);
        ArrayList<Space> selected = new ArrayList<>();
        for (Plan plan : plans) {
            findProxies(plan, seconds, proxyScratch);
            int count = plan.members.size() + proxyScratch.size();
            if (count > maxBodies) throw new IllegalStateException("Jolt space requires " + count + " bodies, exceeding " + maxBodies);
            Space space = null;
            for (Space candidate : old) {
                if (selected.contains(candidate) || candidate.anchor != plan.anchor || !candidate.local.canHold(count)) continue;
                if (Math.hypot(candidate.origin.x - plan.origin.x, candidate.origin.y - plan.origin.y) > REBASE_DISTANCE) continue;
                boolean overlaps = false;
                for (PhysicalBody body : candidate.members) {
                    if (plan.members.contains(body)) {
                        overlaps = true;
                        break;
                    }
                }
                if (overlaps) {
                    space = candidate;
                    break;
                }
            }
            if (space == null) {
                ensureRuntime();
                int capacity = Math.min(maxBodies, Math.max(64, nextPowerOfTwo(count + 8)));
                int pairs = Math.min(maxPairs, Math.max(1024, capacity * 8));
                int contacts = Math.min(maxContacts, Math.max(1024, capacity * 4));
                JoltLocalSpace local = new JoltLocalSpace(state, plan.anchor, plan.origin, plan.members.get(0), velocityAdvance, capacity, pairs, contacts, jobs, temporary);
                space = new Space(plan.anchor, plan.origin, local);
                spaces.add(space);
            }
            boolean changed = !same(space.members, plan.members) || !same(space.proxies, proxyScratch);
            boolean reordered = false;
            if (!changed) {
                for (PhysicalBody body : space.members) {
                    FrameInfo frame = space.frames.get(body);
                    if (frame == null || frame.depth != body.getDepth()) reordered = true;
                }
            }
            if (changed) {
                space.members.clear();
                space.members.addAll(plan.members);
                space.proxies.clear();
                space.proxies.addAll(proxyScratch);
            }
            space.groupCount = plan.groupCount;
            space.radius = measure(space.members, space.anchor, space.origin, seconds);
            if (changed || reordered || hierarchyChanged) {
                space.frames.clear();
                for (PhysicalBody body : space.members) space.frames.put(body, new FrameInfo(body.getParentID(), body.getDepth(), anchorOf(body)));
            }
            if (changed) space.local.setMembers(space.members, space.proxies);
            else if (reordered) space.local.hierarchyChanged();
            selected.add(space);
        }
        for (Space space : old) {
            if (!selected.contains(space)) {
                space.local.close();
                spaces.remove(space);
            }
        }
    }

    private static void addNode(PhysicalBody body, List<Node> nodes, IdentityHashMap<PhysicalBody, Node> byBody, Map<ID, Node> byId) {
        if (byBody.containsKey(body)) return;
        Node node = new Node(body);
        nodes.add(node);
        byBody.put(body, node);
        byId.put(body.getID(), node);
    }

    private ImmutableReferenceFrame anchorOf(PhysicalBody body) {
        ImmutableReferenceFrame frame = ReferenceFrameTransform.parentOf(body, state.identities);
        while (frame != null && !(frame instanceof CelestialBody) && !(frame instanceof Component && !(frame instanceof PhysicalBody)) && frame != state.universe) {
            frame = ReferenceFrameTransform.parentOf(frame, state.identities);
        }
        if (frame == null) throw new IllegalStateException("Physical component is disconnected from the universe");
        return frame;
    }

    private void position(PhysicalBody body, ImmutableReferenceFrame anchor, Vec2 output) {
        long start = PROFILE ? System.nanoTime() : 0;
        ReferenceFrameTransform.resolveSpatial(body, anchor, state.identities, spatial);
        spatial.getTranslation(output);
        if (PROFILE) frameNanos += System.nanoTime() - start;
    }

    private void inFrame(Vec2 input, ImmutableReferenceFrame from, ImmutableReferenceFrame to, Vec2 output) {
        if (from == to) {
            output.x = input.x;
            output.y = input.y;
        } else {
            long start = PROFILE ? System.nanoTime() : 0;
            ReferenceFrameTransform.resolveSpatial(from, to, state.identities, spatial);
            spatial.transformPosition(input, output);
            if (PROFILE) frameNanos += System.nanoTime() - start;
        }
    }

    private double frameTravel(Vec2 origin, ImmutableReferenceFrame from, ImmutableReferenceFrame to, double seconds) {
        if (from == to) return 0;
        long start = PROFILE ? System.nanoTime() : 0;
        ReferenceFrameTransform.resolveKinematic(from, to, state.identities, motion);
        motion.transformVelocity(origin, zero, velocity);
        motion.transformAcceleration(origin, zero, zero, acceleration);
        if (PROFILE) frameNanos += System.nanoTime() - start;
        return Math.hypot(velocity.x, velocity.y) * seconds + 0.5 * Math.hypot(acceleration.x, acceleration.y) * seconds * seconds;
    }

    private double measure(List<PhysicalBody> members, ImmutableReferenceFrame anchor, Vec2 origin, double seconds) {
        double radius = 0;
        for (int index = 0; index < members.size(); index++) {
            PhysicalBody body = members.get(index);
            long start = PROFILE ? System.nanoTime() : 0;
            ReferenceFrameTransform.resolveKinematic(body, anchor, state.identities, motion);
            motion.getTranslation(point);
            motion.getVelocity(velocity);
            motion.getAcceleration(acceleration);
            if (PROFILE) frameNanos += System.nanoTime() - start;
            body.getAccumulatedForce(force);
            double travel = Math.hypot(velocity.x, velocity.y) * seconds
                    + 0.5 * (Math.hypot(acceleration.x, acceleration.y) + Math.hypot(force.x, force.y) / body.getMass()) * seconds * seconds;
            body.getAccumulatedImpulse(force);
            travel += Math.hypot(force.x, force.y) / body.getMass() * seconds;
            double shape = body instanceof Component component ? component.getGeometry().boundingRadius() : 0;
            if (body instanceof Collidable collidable && state.collidables.contains(collidable)) shape = Math.max(shape, collidable.getCollider().getGeometry().boundingRadius());
            radius = Math.max(radius, Math.hypot(point.x - origin.x, point.y - origin.y) + shape + travel);
        }
        return radius;
    }

    private void findProxies(Plan plan, double seconds, List<CelestialBody> output) {
        findProxies(plan.anchor, plan.origin, plan.radius, seconds, output);
    }

    private void findProxies(Space space, double seconds, List<CelestialBody> output) {
        findProxies(space.anchor, space.origin, space.radius, seconds, output);
    }

    private void findProxies(ImmutableReferenceFrame anchor, Vec2 origin, double radius, double seconds, List<CelestialBody> output) {
        output.clear();
        for (int index = 0; index < state.collidables.size(); index++) {
            Collidable collidable = state.collidables.get(index);
            if (!(collidable instanceof CelestialBody body)) continue;
            long start = PROFILE ? System.nanoTime() : 0;
            ReferenceFrameTransform.resolveKinematic(body, anchor, state.identities, motion);
            motion.getTranslation(point);
            motion.getVelocity(velocity);
            motion.getAcceleration(acceleration);
            if (PROFILE) frameNanos += System.nanoTime() - start;
            double reach = radius + body.getCollider().getGeometry().boundingRadius() + Math.hypot(velocity.x, velocity.y) * seconds
                    + 0.5 * Math.hypot(acceleration.x, acceleration.y) * seconds * seconds + JOIN_DISTANCE;
            if (Math.hypot(point.x - origin.x, point.y - origin.y) <= reach) output.add(body);
        }
    }

    private void ensureRuntime() {
        if (jobs != null) return;
        JoltPhysicsRuntime.initialize();
        TempAllocatorMalloc allocation = new TempAllocatorMalloc();
        try {
            jobs = new JobSystemThreadPool(Jolt.cMaxPhysicsJobs, Jolt.cMaxPhysicsBarriers, workerCount);
            temporary = allocation;
        } catch (RuntimeException | Error exception) {
            allocation.close();
            throw exception;
        }
    }

    private static int nextPowerOfTwo(int value) {
        if (value <= 1) return 1;
        return 1 << (32 - Integer.numberOfLeadingZeros(value - 1));
    }

    private static boolean same(List<?> first, List<?> second) {
        if (first.size() != second.size()) return false;
        for (int index = 0; index < first.size(); index++) if (first.get(index) != second.get(index)) return false;
        return true;
    }

    /** {@return greatest separation of registered point connection anchors} */
    public double maximumConnectionError() {
        double maximum = 0;
        for (Connection connection : state.construction.getConnections()) {
            if (!(connection instanceof PointConnection pointConnection)) continue;
            Component first = state.construction.getComponent(connection.getFirstComponentID());
            Component second = state.construction.getComponent(connection.getSecondComponentID());
            if (first == null || second == null) continue;
            Vec2 secondPoint = ReferenceFrameTransform.transformPosition(second, first, pointConnection.getSecondAttachmentPoint(), state.identities);
            Vec2 firstPoint = pointConnection.getFirstAttachmentPoint();
            maximum = Math.max(maximum, Math.hypot(firstPoint.x - secondPoint.x, firstPoint.y - secondPoint.y));
        }
        return maximum;
    }

    /** {@return greatest separation of native constraint pivots} */
    public double maximumNativeConstraintError() {
        double maximum = 0;
        for (Space space : spaces) maximum = Math.max(maximum, space.local.nativeConstraintError());
        return maximum;
    }

    public int nativeBodyCount() {
        int count = 0;
        for (Space space : spaces) count += space.local.bodyCount();
        return count;
    }

    public int nativeConstraintCount() {
        int count = 0;
        for (Space space : spaces) count += space.local.constraintCount();
        return count;
    }

    public int lastStepContactCount() {
        int count = 0;
        for (Space space : spaces) count += space.local.contactCount();
        return count;
    }

    public double lastStepMaximumPenetration() {
        double maximum = 0;
        for (Space space : spaces) maximum = Math.max(maximum, space.local.penetration());
        return maximum;
    }

    /** {@return number of active local native worlds} */
    public int spaceCount() {
        return spaces.size();
    }

    boolean sharesSpace(PhysicalBody first, PhysicalBody second) {
        for (Space space : spaces) if (space.local.contains(first) && space.local.contains(second)) return true;
        return false;
    }

    Object constraintIdentity(PhysicalBody first, PhysicalBody second) {
        for (Space space : spaces) {
            Object constraint = space.local.constraintIdentity(first.getID().getValue(), second.getID().getValue());
            if (constraint != null) return constraint;
        }
        return null;
    }

    /** {@return the most recent step's phase times, measured when profiling is enabled} */
    public StepProfile stepProfile() {
        return new StepProfile(syncNanos, nativeNanos, exportNanos, frameNanos);
    }

    /** Frame time is included in synchronization and export time. */
    public record StepProfile(long synchronizationNanos, long nativeNanos, long exportNanos, long frameNanos) { }

    private void requireOpen() {
        if (closed || failed) throw new IllegalStateException("Jolt physics space is closed or failed");
    }

    @Override
    public void close() {
        if (closed) return;
        closed = true;
        for (Space space : spaces) space.local.close();
        spaces.clear();
        if (jobs != null) jobs.close();
        if (temporary != null) temporary.close();
    }

    private static final class Node {
        private final PhysicalBody body;
        private Node parent = this;

        private Node(PhysicalBody body) {
            this.body = body;
        }

        private Node root() {
            Node root = this;
            while (root.parent != root) root = root.parent;
            Node node = this;
            while (node.parent != node) {
                Node next = node.parent;
                node.parent = root;
                node = next;
            }
            return root;
        }
    }

    private record FrameInfo(ID parent, int depth, ImmutableReferenceFrame anchor) { }

    private static class Plan {
        final ImmutableReferenceFrame anchor;
        final Vec2 origin;
        final ArrayList<PhysicalBody> members = new ArrayList<>();
        double radius;
        int groupCount;

        Plan(ImmutableReferenceFrame anchor, Vec2 origin, double radius) {
            this.anchor = anchor;
            this.origin = new Vec2(origin);
            this.radius = radius;
        }
    }

    private static final class Space extends Plan {
        private final JoltLocalSpace local;
        private final ArrayList<CelestialBody> proxies = new ArrayList<>();
        private final IdentityHashMap<PhysicalBody, FrameInfo> frames = new IdentityHashMap<>();

        private Space(ImmutableReferenceFrame anchor, Vec2 origin, JoltLocalSpace local) {
            super(anchor, origin, 0);
            this.local = local;
        }
    }
}
