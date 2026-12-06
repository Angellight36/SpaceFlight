package com.angellight.spacegame.physics;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;

import com.angellight.spacegame.math.Angle2D;
import com.angellight.spacegame.math.Vec2;
import com.angellight.spacegame.snapshot.PhysicsSnapshot;
import com.angellight.spacegame.snapshot.SnapshotVector;

/**
 * A live coordinate system whose origin and axes are attached to a physical body.
 * The universe frame is stationary; body frames follow their owner and parent.
 */
public final class ReferenceFrame {
    private static final AtomicLong TOPOLOGY_REVISION = new AtomicLong();
    private static final ReferenceFrame UNIVERSE = new ReferenceFrame();

    private final PhysicalBody owner;
    private volatile ReferenceFrame[] cachedPath;
    private volatile long cachedRevision = -1;

    /** Creates a live coordinate system centered on the supplied physical body. */
    public ReferenceFrame(PhysicalBody reference) {
        owner = Objects.requireNonNull(reference, "reference");
    }

    /** Creates the singleton stationary universe frame. */
    private ReferenceFrame() {
        owner = null;
    }

    /** Returns the stationary universe coordinate system. */
    public static ReferenceFrame universe() {
        return UNIVERSE;
    }

    /** Returns the body whose origin defines this frame, or null for the universe. */
    public PhysicalBody getOwner() {
        return owner;
    }

    /** Returns the frame in which this frame's owner stores its local state. */
    public ReferenceFrame getParent() {
        if (owner == null) {
            return null;
        }
        return owner.getReferenceFrame();
    }

    /** Returns the owner's persistent identity, or -1 for the universe frame. */
    public long getOwnerID() {
        return owner == null ? -1 : owner.getID();
    }

    /** Returns hierarchy depth from the stationary universe root. */
    public int getDepth() {
        return pathToRoot().size() - 1;
    }

    /** Returns this frame's orientation relative to the universe. */
    public double getUniverseOrientation() {
        return transformToUniverse().orientation();
    }

    /** Returns this frame's angular velocity relative to the universe. */
    public double getUniverseAngularVelocity() {
        return transformToUniverse().angularVelocity();
    }

    /** Returns this frame's angular acceleration relative to the universe. */
    public double getUniverseAngularAcceleration() {
        return transformToUniverse().angularAcceleration();
    }

    /** Returns the frame represented canonically by its physical-body owner. */
    ReferenceFrame canonicalFrame() {
        return canonical();
    }

    /** Returns the position of a body origin in this frame's axes. */
    public Vec2 getPos(PhysicalBody body) {
        return transformPositionFrom(body.getCoordinateFrame(), new Vec2(0, 0));
    }

    /** Returns the body's velocity relative to this moving and rotating frame. */
    public Vec2 getVel(PhysicalBody body) {
        Transform relative = relativeTransform(body.getCoordinateFrame());
        return new Vec2(relative.vx(), relative.vy());
    }

    /** Returns the body's acceleration relative to this moving and rotating frame. */
    public Vec2 getAccel(PhysicalBody body) {
        Transform relative = relativeTransform(body.getCoordinateFrame());
        return new Vec2(relative.ax(), relative.ay());
    }

    /** Returns relative orientation in radians. */
    public double getOrientation(PhysicalBody body) {
        return relativeTransform(body.getCoordinateFrame()).orientation();
    }

    /** Returns relative angular velocity in radians per second. */
    public double getAngularVelocity(PhysicalBody body) {
        return relativeTransform(body.getCoordinateFrame()).angularVelocity();
    }

    /** Returns relative angular acceleration in radians per second squared. */
    public double getAngularAcceleration(PhysicalBody body) {
        return relativeTransform(body.getCoordinateFrame()).angularAcceleration();
    }

    /** Converts a position in this frame to universe coordinates. */
    public Vec2 toWorld(Vec2 localPosition) {
        return toUniversePosition(localPosition);
    }

    /** Converts a universe position to this frame, retaining double precision. */
    public Vec2 toLocal(Vec2 worldPosition) {
        return fromUniversePosition(worldPosition);
    }

    /** Converts a local position directly to stationary universe coordinates. */
    public Vec2 toUniversePosition(Vec2 localPosition) { return UNIVERSE.transformPositionFrom(this, localPosition); }

    /** Converts a universe position directly into this frame's local coordinates. */
    public Vec2 fromUniversePosition(Vec2 universePosition) { return transformPositionFrom(UNIVERSE, universePosition); }

    /** Converts a position from this frame directly to another frame. */
    public Vec2 transformPositionTo(ReferenceFrame target, Vec2 localPosition) {
        return Objects.requireNonNull(target, "target").transformPositionFrom(this, localPosition);
    }

    /** Converts a direction without applying translation. */
    public Vec2 transformDirectionTo(ReferenceFrame target, Vec2 direction) {
        Transform relative = Objects.requireNonNull(target, "target").relativeTransform(this);
        return rotate(direction, relative.orientation());
    }

    /** Converts an orientation angle from these axes into another frame's axes. */
    public double transformOrientationTo(ReferenceFrame target, double orientation) {
        Transform relative = Objects.requireNonNull(target, "target").relativeTransform(this);
        return relative.orientation() + orientation;
    }

    /** Converts angular velocity expressed in these axes to another frame. */
    public double transformAngularVelocityTo(ReferenceFrame target, double angularVelocity) {
        Transform relative = Objects.requireNonNull(target, "target").relativeTransform(this);
        return relative.angularVelocity() + angularVelocity;
    }

    /** Converts angular acceleration expressed in these axes to another frame. */
    public double transformAngularAccelerationTo(ReferenceFrame target, double angularAcceleration) {
        Transform relative = Objects.requireNonNull(target, "target").relativeTransform(this);
        return relative.angularAcceleration() + angularAcceleration;
    }

    /** Converts a local direction into universe axes without applying translation. */
    public Vec2 toUniverseDirection(Vec2 localDirection) { return transformDirectionTo(UNIVERSE, localDirection); }

    /** Converts a universe-axis direction into this frame's axes. */
    public Vec2 fromUniverseDirection(Vec2 universeDirection) { return UNIVERSE.transformDirectionTo(this, universeDirection); }

    /** Converts a velocity vector located at a point in this frame to another frame. */
    public Vec2 transformVelocityTo(ReferenceFrame target, Vec2 localPosition, Vec2 localVelocity) {
        Transform relative = Objects.requireNonNull(target, "target").relativeTransform(this);
        Vec2 rotatedPosition = rotate(localPosition, relative.orientation());
        Vec2 rotatedVelocity = rotate(localVelocity, relative.orientation());
        Vec2 rotationalVelocity = cross(relative.angularVelocity(), rotatedPosition);
        return new Vec2(relative.vx() + rotatedVelocity.x + rotationalVelocity.x, relative.vy() + rotatedVelocity.y + rotationalVelocity.y);
    }

    /** Converts a local point velocity into universe coordinates. */
    public Vec2 toUniverseVelocity(Vec2 localPosition, Vec2 localVelocity) { return transformVelocityTo(UNIVERSE, localPosition, localVelocity); }

    /** Converts a universe point velocity into this frame's coordinates. */
    public Vec2 fromUniverseVelocity(Vec2 universePosition, Vec2 universeVelocity) { return UNIVERSE.transformVelocityTo(this, universePosition, universeVelocity); }

    /** Converts an acceleration vector located at a point in this frame to another frame. */
    public Vec2 transformAccelerationTo(ReferenceFrame target, Vec2 localPosition, Vec2 localVelocity, Vec2 localAcceleration) {
        Transform relative = Objects.requireNonNull(target, "target").relativeTransform(this);
        Vec2 rotatedPosition = rotate(localPosition, relative.orientation());
        Vec2 rotatedVelocity = rotate(localVelocity, relative.orientation());
        Vec2 rotatedAcceleration = rotate(localAcceleration, relative.orientation());
        Vec2 coriolis = cross(relative.angularVelocity(), rotatedVelocity);
        Vec2 angularAcceleration = cross(relative.angularAcceleration(), rotatedPosition);
        double centripetal = relative.angularVelocity() * relative.angularVelocity();
        return new Vec2(relative.ax() + rotatedAcceleration.x + 2 * coriolis.x + angularAcceleration.x - centripetal * rotatedPosition.x,
                relative.ay() + rotatedAcceleration.y + 2 * coriolis.y + angularAcceleration.y - centripetal * rotatedPosition.y);
    }

    /** Converts local acceleration to inertial universe acceleration. */
    public Vec2 toUniverseAcceleration(Vec2 localPosition, Vec2 localVelocity, Vec2 localAcceleration) { return transformAccelerationTo(UNIVERSE, localPosition, localVelocity, localAcceleration); }

    /** Converts universe acceleration to this frame, including rotating-frame terms. */
    public Vec2 fromUniverseAcceleration(Vec2 universePosition, Vec2 universeVelocity, Vec2 universeAcceleration) { return UNIVERSE.transformAccelerationTo(this, universePosition, universeVelocity, universeAcceleration); }

    /** Converts a point from this frame into its parent frame. */
    public Vec2 toParent(Vec2 localPosition) {
        if (owner == null) {
            return new Vec2(localPosition);
        }
        return compose(identity(), owner).transformPosition(localPosition);
    }

    /** Converts a point in this frame into the parent frame. */
    public Vec2 toParentPosition(Vec2 localPosition) { return toParent(localPosition); }

    /** Converts a point from the parent frame into this frame. */
    public Vec2 fromParent(Vec2 parentPosition) {
        if (owner == null) {
            return new Vec2(parentPosition);
        }
        Transform local = localTransform(owner);
        Vec2 translated = new Vec2(parentPosition.x - local.x(), parentPosition.y - local.y());
        return rotate(translated, -local.orientation());
    }

    /** Converts a point in the parent frame into this frame. */
    public Vec2 fromParentPosition(Vec2 parentPosition) { return fromParent(parentPosition); }

    /** Converts a direction from this frame into parent axes. */
    public Vec2 toParentDirection(Vec2 direction) {
        return owner == null ? new Vec2(direction) : rotate(direction, owner.getLocalHeadingRef().getTheta());
    }

    /** Converts a direction from parent axes into this frame. */
    public Vec2 fromParentDirection(Vec2 direction) {
        return owner == null ? new Vec2(direction) : rotate(direction, -owner.getLocalHeadingRef().getTheta());
    }

    /** Converts a velocity at a local point into parent-frame axes. */
    public Vec2 toParentVelocity(Vec2 localPosition, Vec2 localVelocity) {
        ReferenceFrame parent = getParent();
        return transformVelocityTo(parent == null ? UNIVERSE : parent, localPosition, localVelocity);
    }

    /** Converts a velocity at a parent-frame point into this frame's axes. */
    public Vec2 fromParentVelocity(Vec2 parentPosition, Vec2 parentVelocity) {
        ReferenceFrame parent = getParent();
        return (parent == null ? UNIVERSE : parent).transformVelocityTo(this, parentPosition, parentVelocity);
    }

    /** Converts an acceleration at a local point into parent-frame axes. */
    public Vec2 toParentAcceleration(Vec2 localPosition, Vec2 localVelocity, Vec2 localAcceleration) {
        ReferenceFrame parent = getParent();
        return transformAccelerationTo(parent == null ? UNIVERSE : parent, localPosition, localVelocity, localAcceleration);
    }

    /** Converts an acceleration at a parent-frame point into this frame's axes. */
    public Vec2 fromParentAcceleration(Vec2 parentPosition, Vec2 parentVelocity, Vec2 parentAcceleration) {
        ReferenceFrame parent = getParent();
        return (parent == null ? UNIVERSE : parent).transformAccelerationTo(this, parentPosition, parentVelocity, parentAcceleration);
    }

    /** Converts a local orientation into parent axes. */
    public double toParentOrientation(double localOrientation) {
        return owner == null ? localOrientation : owner.getLocalHeadingRef().getTheta() + localOrientation;
    }

    /** Converts an orientation in parent axes into this frame. */
    public double fromParentOrientation(double parentOrientation) {
        return owner == null ? parentOrientation : parentOrientation - owner.getLocalHeadingRef().getTheta();
    }

    /** Converts a local orientation into universe axes. */
    public double toUniverseOrientation(double localOrientation) { return getUniverseOrientation() + localOrientation; }

    /** Converts a universe orientation into this frame. */
    public double fromUniverseOrientation(double universeOrientation) { return universeOrientation - getUniverseOrientation(); }

    /** Converts angular velocity relative to this frame into parent-frame angular velocity. */
    public double toParentAngularVelocity(double localAngularVelocity) {
        return owner == null ? localAngularVelocity : owner.getLocalAngularVelocity() + localAngularVelocity;
    }

    /** Converts parent-frame angular velocity into this frame's relative angular velocity. */
    public double fromParentAngularVelocity(double parentAngularVelocity) {
        return owner == null ? parentAngularVelocity : parentAngularVelocity - owner.getLocalAngularVelocity();
    }

    /** Converts angular acceleration relative to this frame into parent-frame angular acceleration. */
    public double toParentAngularAcceleration(double localAngularAcceleration) {
        return owner == null ? localAngularAcceleration : owner.getLocalAngularAcceleration() + localAngularAcceleration;
    }

    /** Converts parent-frame angular acceleration into this frame's relative angular acceleration. */
    public double fromParentAngularAcceleration(double parentAngularAcceleration) {
        return owner == null ? parentAngularAcceleration : parentAngularAcceleration - owner.getLocalAngularAcceleration();
    }

    /** Freezes this frame's current universe-space pose for snapshot calculations. */
    public State capture() {
        Transform transform = transformToUniverse();
        return new State(new SnapshotVector(transform.x(), transform.y()), new SnapshotVector(transform.vx(), transform.vy()),
                new SnapshotVector(transform.ax(), transform.ay()), transform.orientation(), transform.angularVelocity(), transform.angularAcceleration());
    }

    /** Freezes an already published reference body without reading live simulation state. */
    public static State capture(PhysicsSnapshot reference) {
        return new State(reference.position(), reference.velocity(), reference.acceleration(), reference.heading(), reference.angularVelocity(), reference.angularAcceleration());
    }

    /** Notifies path caches that a body has been assigned to a different parent frame. */
    static void invalidateHierarchy() {
        TOPOLOGY_REVISION.incrementAndGet();
    }

    void validateHierarchy() {
        pathToRoot();
    }

    /** Converts a position between two live frames by composing them through their common ancestor. */
    private Vec2 transformPositionFrom(ReferenceFrame source, Vec2 position) {
        Transform relative = relativeTransform(source);
        Vec2 rotated = rotate(position, relative.orientation());
        return new Vec2(relative.x() + rotated.x, relative.y() + rotated.y);
    }

    /**
     * Computes this frame relative to a source frame, including rotating-frame velocity and
     * acceleration terms. The returned axes are the target frame's axes.
     */
    private Transform relativeTransform(ReferenceFrame source) {
        ReferenceFrame sourceFrame = source.canonical();
        ReferenceFrame targetFrame = canonical();
        ReferenceFrame common = commonAncestor(sourceFrame, targetFrame);
        Transform from = sourceFrame.transformToAncestor(common);
        Transform to = targetFrame.transformToAncestor(common);
        Vec2 delta = new Vec2(from.x() - to.x(), from.y() - to.y());
        Vec2 relativePosition = rotate(delta, -to.orientation());
        Vec2 relativeVelocity = rotate(new Vec2(from.vx() - to.vx(), from.vy() - to.vy()), -to.orientation());
        Vec2 rotatingVelocity = cross(to.angularVelocity(), relativePosition);
        relativeVelocity.x -= rotatingVelocity.x;
        relativeVelocity.y -= rotatingVelocity.y;
        Vec2 relativeAcceleration = rotate(new Vec2(from.ax() - to.ax(), from.ay() - to.ay()), -to.orientation());
        Vec2 coriolis = cross(to.angularVelocity(), relativeVelocity);
        Vec2 angularAcceleration = cross(to.angularAcceleration(), relativePosition);
        double centripetal = to.angularVelocity() * to.angularVelocity();
        relativeAcceleration.x = relativeAcceleration.x - 2 * coriolis.x - angularAcceleration.x + centripetal * relativePosition.x;
        relativeAcceleration.y = relativeAcceleration.y - 2 * coriolis.y - angularAcceleration.y + centripetal * relativePosition.y;
        return new Transform(relativePosition.x, relativePosition.y, relativeVelocity.x, relativeVelocity.y, relativeAcceleration.x, relativeAcceleration.y,
                from.orientation() - to.orientation(), from.angularVelocity() - to.angularVelocity(), from.angularAcceleration() - to.angularAcceleration());
    }

    /** Resolves the live frame's transform in stationary universe coordinates. */
    private Transform transformToUniverse() {
        return canonical().transformToAncestor(UNIVERSE);
    }

    /** Composes local transforms from this frame up to the requested ancestor. */
    private Transform transformToAncestor(ReferenceFrame ancestor) {
        List<ReferenceFrame> path = pathToRoot();
        int ancestorIndex = -1;
        for (int i = 0; i < path.size(); i++) {
            if (path.get(i) == ancestor) {
                ancestorIndex = i;
                break;
            }
        }
        if (ancestorIndex < 0) {
            throw new IllegalArgumentException("The requested frame is not an ancestor");
        }
        Transform result = identity();
        for (int i = ancestorIndex - 1; i >= 0; i--) result = compose(result, path.get(i).owner);
        return result;
    }

    /** Resolves a body-owned frame through its current parent, falling back during construction. */
    private ReferenceFrame canonical() {
        if (owner == null) {
            return UNIVERSE;
        }
        ReferenceFrame canonical = owner.getCoordinateFrameIfReady();
        return canonical == null ? this : canonical;
    }

    /**
     * Returns the cached parent chain to the universe, rebuilding it after hierarchy changes
     * and rejecting cycles or detached frames.
     */
    private List<ReferenceFrame> pathToRoot() {
        ReferenceFrame self = canonical();
        long revision = TOPOLOGY_REVISION.get();
        ReferenceFrame[] cached = self.cachedPath;
        if (cached != null && self.cachedRevision == revision) {
            return List.of(cached);
        }
        List<ReferenceFrame> path = new ArrayList<>();
        Map<ReferenceFrame, Boolean> visited = new IdentityHashMap<>();
        ReferenceFrame current = self;
        while (current != null) {
            if (visited.put(current, Boolean.TRUE) != null) {
                throw new IllegalStateException("Cyclic reference-frame hierarchy");
            }
            path.add(current);
            if (current == UNIVERSE) {
                break;
            }
            current = current.owner.getReferenceFrame().canonical();
        }
        if (path.get(path.size() - 1) != UNIVERSE) {
            throw new IllegalStateException("Reference frame is not connected to the universe");
        }
        ReferenceFrame[] result = path.toArray(new ReferenceFrame[path.size()]);
        self.cachedPath = result;
        self.cachedRevision = revision;
        return List.of(result);
    }

    /** Finds the closest shared ancestor in the two frame-to-universe paths. */
    private static ReferenceFrame commonAncestor(ReferenceFrame first, ReferenceFrame second) {
        List<ReferenceFrame> firstPath = first.pathToRoot();
        List<ReferenceFrame> secondPath = second.pathToRoot();
        for (ReferenceFrame candidate : firstPath) {
            for (ReferenceFrame other : secondPath) {
                if (candidate == other) {
                    return candidate;
                }
            }
        }
        throw new IllegalStateException("Reference frames do not share the universe");
    }

    /**
     * Applies a body's local state to its parent's world transform, including Coriolis,
     * angular-acceleration and centripetal terms for nested rotating frames.
     */
    private static Transform compose(Transform parent, PhysicalBody child) {
        Vec2 localPosition = child.getLocalPositionRef();
        Vec2 localVelocity = child.getLocalVelocityRef();
        Vec2 localAcceleration = child.getLocalAccelerationRef();
        Vec2 rotatedPosition = rotate(localPosition, parent.orientation());
        Vec2 rotatedVelocity = rotate(localVelocity, parent.orientation());
        Vec2 rotatedAcceleration = rotate(localAcceleration, parent.orientation());
        Vec2 parentRotationVelocity = cross(parent.angularVelocity(), rotatedPosition);
        Vec2 coriolis = cross(parent.angularVelocity(), rotatedVelocity);
        Vec2 angularAcceleration = cross(parent.angularAcceleration(), rotatedPosition);
        double centripetal = parent.angularVelocity() * parent.angularVelocity();
        Angle2D localHeading = child.getLocalHeadingRef();
        return new Transform(parent.x() + rotatedPosition.x, parent.y() + rotatedPosition.y,
                parent.vx() + rotatedVelocity.x + parentRotationVelocity.x, parent.vy() + rotatedVelocity.y + parentRotationVelocity.y,
                parent.ax() + rotatedAcceleration.x + 2 * coriolis.x + angularAcceleration.x - centripetal * rotatedPosition.x,
                parent.ay() + rotatedAcceleration.y + 2 * coriolis.y + angularAcceleration.y - centripetal * rotatedPosition.y,
                parent.orientation() + localHeading.getTheta(), parent.angularVelocity() + child.getLocalAngularVelocity(),
                parent.angularAcceleration() + child.getLocalAngularAcceleration());
    }

    /** Copies a body's stored local translational and rotational state into a transform value. */
    private static Transform localTransform(PhysicalBody body) {
        Vec2 position = body.getLocalPositionRef();
        Vec2 velocity = body.getLocalVelocityRef();
        Vec2 acceleration = body.getLocalAccelerationRef();
        Angle2D heading = body.getLocalHeadingRef();
        return new Transform(position.x, position.y, velocity.x, velocity.y, acceleration.x, acceleration.y, heading.getTheta(),
                body.getLocalAngularVelocity(), body.getLocalAngularAcceleration());
    }

    /** Returns the stationary universe transform. */
    private static Transform identity() {
        return new Transform(0, 0, 0, 0, 0, 0, 0, 0, 0);
    }

    /** Rotates a vector in double precision, using fused multiply-add for each component. */
    private static Vec2 rotate(Vec2 value, double angle) {
        double cosine = Math.cos(angle);
        double sine = Math.sin(angle);
        return new Vec2(Math.fma(value.x, cosine, -value.y * sine), Math.fma(value.x, sine, value.y * cosine));
    }

    /** Computes the planar angular-velocity cross product with a position or velocity vector. */
    private static Vec2 cross(double omega, Vec2 value) {
        return new Vec2(-omega * value.y, omega * value.x);
    }

    private record Transform(double x, double y, double vx, double vy, double ax, double ay, double orientation, double angularVelocity, double angularAcceleration) {
        /** Applies the immutable transform's rotation and translation to a position. */
        private Vec2 transformPosition(Vec2 position) {
            Vec2 rotated = rotate(position, orientation);
            return new Vec2(x + rotated.x, y + rotated.y);
        }
    }

    /** Immutable captured frame state used with snapshots and inspection. */
    public record State(SnapshotVector origin, SnapshotVector velocity, SnapshotVector acceleration, double orientation, double angularVelocity, double angularAcceleration) {
        /** Creates a captured frame state with no rotation. */
        public State(SnapshotVector origin, SnapshotVector velocity, SnapshotVector acceleration) {
            this(origin, velocity, acceleration, 0, 0, 0);
        }

        /** Returns a body's origin position in these captured frame coordinates. */
        public SnapshotVector getPos(PhysicsSnapshot body) {
            return toLocal(body.position());
        }

        /** Returns rotating-frame velocity relative to this captured frame. */
        public SnapshotVector getVel(PhysicsSnapshot body) {
            SnapshotVector delta = subtract(body.position(), origin);
            SnapshotVector relative = rotateSnapshot(subtract(body.velocity(), velocity), -orientation);
            SnapshotVector rotating = crossSnapshot(angularVelocity, rotateSnapshot(delta, -orientation));
            return new SnapshotVector(relative.x() - rotating.x(), relative.y() - rotating.y());
        }

        /** Returns inertial relative velocity expressed in the captured frame's current axes. */
        public SnapshotVector getInertialRelativeVelocity(PhysicsSnapshot body) {
            return rotateSnapshot(subtract(body.velocity(), velocity), -orientation);
        }

        /** Returns the body's acceleration relative to this translating and rotating frame. */
        public SnapshotVector getAccel(PhysicsSnapshot body) {
            SnapshotVector delta = rotateSnapshot(subtract(body.position(), origin), -orientation);
            SnapshotVector relativeVelocity = getVel(body);
            SnapshotVector accelerationDifference = rotateSnapshot(subtract(body.acceleration(), acceleration), -orientation);
            SnapshotVector coriolis = crossSnapshot(angularVelocity, relativeVelocity);
            SnapshotVector alpha = crossSnapshot(angularAcceleration, delta);
            double centrifugal = angularVelocity * angularVelocity;
            return new SnapshotVector(accelerationDifference.x() - 2 * coriolis.x() - alpha.x() + centrifugal * delta.x(),
                    accelerationDifference.y() - 2 * coriolis.y() - alpha.y() + centrifugal * delta.y());
        }

        /** Converts a captured world-space position to these frame coordinates. */
        public SnapshotVector toLocal(SnapshotVector worldPosition) {
            return rotateSnapshot(subtract(worldPosition, origin), -orientation);
        }

        /** Converts a position in these frame coordinates to captured world space. */
        public SnapshotVector toWorld(SnapshotVector localPosition) {
            SnapshotVector rotated = rotateSnapshot(localPosition, orientation);
            return new SnapshotVector(rotated.x() + origin.x(), rotated.y() + origin.y());
        }

        /** Subtracts immutable snapshot coordinates without exposing mutable simulation vectors. */
        private static SnapshotVector subtract(SnapshotVector first, SnapshotVector second) {
            return new SnapshotVector(first.x() - second.x(), first.y() - second.y());
        }

        /** Rotates a snapshot vector in double precision. */
        private static SnapshotVector rotateSnapshot(SnapshotVector vector, double angle) {
            double cosine = Math.cos(angle);
            double sine = Math.sin(angle);
            return new SnapshotVector(Math.fma(vector.x(), cosine, -vector.y() * sine), Math.fma(vector.x(), sine, vector.y() * cosine));
        }

        /** Computes angular velocity crossed with a captured-frame offset. */
        private static SnapshotVector crossSnapshot(double omega, SnapshotVector vector) {
            return new SnapshotVector(-omega * vector.y(), omega * vector.x());
        }
    }
}
