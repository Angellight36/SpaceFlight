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
    /** Reuses private calculation destinations without sharing mutable transform data across threads. */
    private static final ThreadLocal<TransformScratch> TRANSFORM_SCRATCH = new ThreadLocal<TransformScratch>() {
        @Override
        protected TransformScratch initialValue() {
            return new TransformScratch();
        }
    };

    private final PhysicalBody owner;
    private volatile ReferenceFrame[] cachedPath;
    private volatile long cachedRevision = -1;

    /**
     * Creates a live coordinate system centered on the supplied physical body.
     *
     * @param reference body whose pose and motion define the frame
     */
    public ReferenceFrame(PhysicalBody reference) {
        owner = Objects.requireNonNull(reference, "reference");
    }

    /** Creates the singleton stationary universe frame. */
    private ReferenceFrame() {
        owner = null;
    }

    /** {@return the stationary universe coordinate system} */
    public static ReferenceFrame universe() {
        return UNIVERSE;
    }

    /** {@return the body whose origin defines this frame, or null for the universe} */
    public PhysicalBody getOwner() {
        return owner;
    }

    /**
     * Returns the frame in which this frame's owner stores its local state.
     *
     * @return owner's parent frame, or {@code null} for the universe root
     */
    public ReferenceFrame getParent() {
        if (owner == null) {
            return null;
        }
        return owner.getReferenceFrame();
    }

    /** {@return the owner's persistent identity, or -1 for the universe frame} */
    public long getOwnerID() {
        return owner == null ? -1 : owner.getID();
    }

    /** {@return hierarchy depth from the stationary universe root} */
    public int getDepth() {
        return pathToRoot().length - 1;
    }

    /** {@return this frame's orientation relative to the universe} */
    public double getUniverseOrientation() {
        return canonical().orientationToAncestor(UNIVERSE);
    }

    /** {@return this frame's angular velocity relative to the universe} */
    public double getUniverseAngularVelocity() {
        return transformToUniverse().angularVelocity();
    }

    /** {@return this frame's angular acceleration relative to the universe} */
    public double getUniverseAngularAcceleration() {
        return transformToUniverse().angularAcceleration();
    }

    /** Returns the frame represented canonically by its physical-body owner. */
    ReferenceFrame canonicalFrame() {
        return canonical();
    }

    /**
     * Returns the position of a body origin in this frame's axes.
     *
     * @param body physical body whose current state is read
     * @return the position of a body origin in this frame's axes
     */
    public Vec2 getPos(PhysicalBody body) {
        Transform relative = relativeTransform(body.getCoordinateFrame());
        return new Vec2(relative.x(), relative.y());
    }

    /**
     * Returns the body's velocity relative to this moving and rotating frame.
     *
     * @param body physical body whose current state is read
     * @return the body's velocity relative to this moving and rotating frame
     */
    public Vec2 getVel(PhysicalBody body) {
        Transform relative = relativeTransform(body.getCoordinateFrame());
        return new Vec2(relative.vx(), relative.vy());
    }

    /**
     * Returns the body's acceleration relative to this moving and rotating frame.
     *
     * @param body physical body whose current state is read
     * @return the body's acceleration relative to this moving and rotating frame
     */
    public Vec2 getAccel(PhysicalBody body) {
        Transform relative = relativeTransform(body.getCoordinateFrame());
        return new Vec2(relative.ax(), relative.ay());
    }

    /**
     * Returns relative orientation in radians.
     *
     * @param body physical body whose current state is read
     * @return relative orientation in radians
     */
    public double getOrientation(PhysicalBody body) {
        ReferenceFrame source = body.getCoordinateFrame().canonical();
        ReferenceFrame target = canonical();
        ReferenceFrame common = commonAncestor(source, target);
        return source.orientationToAncestor(common) - target.orientationToAncestor(common);
    }

    /**
     * Returns relative angular velocity in radians per second.
     *
     * @param body physical body whose current state is read
     * @return relative angular velocity in radians per second
     */
    public double getAngularVelocity(PhysicalBody body) {
        return relativeTransform(body.getCoordinateFrame()).angularVelocity();
    }

    /**
     * Returns relative angular acceleration in radians per second squared.
     *
     * @param body physical body whose current state is read
     * @return relative angular acceleration in radians per second squared
     */
    public double getAngularAcceleration(PhysicalBody body) {
        return relativeTransform(body.getCoordinateFrame()).angularAcceleration();
    }

    /**
     * Converts a position in this frame to universe coordinates.
     *
     * @param localPosition point in source-frame coordinates in meters, measured from that frame's origin
     * @return inertial position in meters
     */
    public Vec2 toWorld(Vec2 localPosition) {
        return toUniversePosition(localPosition);
    }

    /**
     * Converts a universe position to this frame, retaining double precision.
     *
     * @param worldPosition point in stationary universe coordinates, in meters
     * @return position relative to this frame's origin and axes in meters
     */
    public Vec2 toLocal(Vec2 worldPosition) {
        return fromUniversePosition(worldPosition);
    }

    /**
     * Converts a local position directly to stationary universe coordinates.
     *
     * @param localPosition point in source-frame coordinates in meters, measured from that frame's origin
     * @return new inertial position in meters
     */
    public Vec2 toUniversePosition(Vec2 localPosition) { return UNIVERSE.transformPositionFrom(this, localPosition); }

    /**
     * Converts a universe position directly into this frame's local coordinates.
     *
     * @param universePosition point in stationary universe coordinates, in meters
     * @return position relative to this frame's origin and axes in meters
     */
    public Vec2 fromUniversePosition(Vec2 universePosition) { return transformPositionFrom(UNIVERSE, universePosition); }

    /**
     * Converts a position from this frame directly to another frame.
     *
     * @param target destination frame whose origin and axes define the result
     * @param localPosition point in source-frame coordinates in meters, measured from that frame's origin
     * @return new position vector in target coordinates
     */
    public Vec2 transformPositionTo(ReferenceFrame target, Vec2 localPosition) {
        return Objects.requireNonNull(target, "target").transformPositionFrom(this, localPosition);
    }

    /**
     * Converts a direction without applying translation.
     *
     * @param target destination frame whose origin and axes define the result
     * @param direction vector in this frame's axes, independent of frame origin
     * @return rotated direction in destination axes without an origin offset
     */
    public Vec2 transformDirectionTo(ReferenceFrame target, Vec2 direction) {
        Transform relative = Objects.requireNonNull(target, "target").relativeTransform(this);
        return relative.rotation().rotate(direction);
    }

    /**
     * Converts an orientation angle from these axes into another frame's axes.
     *
     * @param target destination frame whose origin and axes define the result
     * @param orientation orientation relative to this frame's axes, in radians
     * @return orientation in destination axes, in radians
     */
    public double transformOrientationTo(ReferenceFrame target, double orientation) {
        ReferenceFrame targetFrame = Objects.requireNonNull(target, "target").canonical();
        ReferenceFrame sourceFrame = canonical();
        ReferenceFrame common = commonAncestor(sourceFrame, targetFrame);
        return orientation + sourceFrame.orientationToAncestor(common) - targetFrame.orientationToAncestor(common);
    }

    /**
     * Converts angular velocity expressed in these axes to another frame.
     *
     * @param target destination frame whose origin and axes define the result
     * @param angularVelocity angular velocity relative to the source frame, in rad/s
     * @return angular velocity relative to the destination frame, in rad/s
     */
    public double transformAngularVelocityTo(ReferenceFrame target, double angularVelocity) {
        Transform relative = Objects.requireNonNull(target, "target").relativeTransform(this);
        return relative.angularVelocity() + angularVelocity;
    }

    /**
     * Converts angular acceleration expressed in these axes to another frame.
     *
     * @param target destination frame whose origin and axes define the result
     * @param angularAcceleration angular acceleration relative to the source frame, in rad/s²
     * @return angular acceleration relative to the destination frame, in rad/s²
     */
    public double transformAngularAccelerationTo(ReferenceFrame target, double angularAcceleration) {
        Transform relative = Objects.requireNonNull(target, "target").relativeTransform(this);
        return relative.angularAcceleration() + angularAcceleration;
    }

    /**
     * Converts a local direction into universe axes without applying translation.
     *
     * @param localDirection vector expressed in this frame's axes
     * @return direction expressed in universe axes
     */
    public Vec2 toUniverseDirection(Vec2 localDirection) { return transformDirectionTo(UNIVERSE, localDirection); }

    /**
     * Converts a universe-axis direction into this frame's axes.
     *
     * @param universeDirection vector expressed in stationary universe axes
     * @return direction expressed in this frame's axes
     */
    public Vec2 fromUniverseDirection(Vec2 universeDirection) { return UNIVERSE.transformDirectionTo(this, universeDirection); }

    /**
     * Converts a velocity vector located at a point in this frame to another frame.
     *
     * @param target destination frame whose origin and axes define the result
     * @param localPosition point in source-frame coordinates in meters, measured from that frame's origin
     * @param localVelocity velocity of the supplied point relative to the source frame, in m/s
     * @return velocity in destination coordinates including the motion of the frames at the supplied point
     * @see #transformAccelerationTo(ReferenceFrame, Vec2, Vec2, Vec2)
     */
    public Vec2 transformVelocityTo(ReferenceFrame target, Vec2 localPosition, Vec2 localVelocity) {
        Transform relative = Objects.requireNonNull(target, "target").relativeTransform(this);
        double rotatedPositionX = relative.rotation().rotateX(localPosition.x, localPosition.y);
        double rotatedPositionY = relative.rotation().rotateY(localPosition.x, localPosition.y);
        double rotatedVelocityX = relative.rotation().rotateX(localVelocity.x, localVelocity.y);
        double rotatedVelocityY = relative.rotation().rotateY(localVelocity.x, localVelocity.y);
        return new Vec2(relative.vx() + rotatedVelocityX - relative.angularVelocity() * rotatedPositionY,
                relative.vy() + rotatedVelocityY + relative.angularVelocity() * rotatedPositionX);
    }

    /**
     * Converts a local point velocity into universe coordinates.
     *
     * @param localPosition point in source-frame coordinates in meters, measured from that frame's origin
     * @param localVelocity velocity of the supplied point relative to the source frame, in m/s
     * @return inertial velocity including the frame's translation and rotation, in m/s
     */
    public Vec2 toUniverseVelocity(Vec2 localPosition, Vec2 localVelocity) { return transformVelocityTo(UNIVERSE, localPosition, localVelocity); }

    /**
     * Converts a universe point velocity into this frame's coordinates.
     *
     * @param universePosition point in stationary universe coordinates, in meters
     * @param universeVelocity inertial velocity of the supplied point in m/s
     * @return velocity relative to this frame's moving origin and rotating axes, in m/s
     */
    public Vec2 fromUniverseVelocity(Vec2 universePosition, Vec2 universeVelocity) { return UNIVERSE.transformVelocityTo(this, universePosition, universeVelocity); }

    /**
     * Converts an acceleration vector located at a point in this frame to another frame.
     *
     * @param target destination frame whose origin and axes define the result
     * @param localPosition point in source-frame coordinates in meters, measured from that frame's origin
     * @param localVelocity velocity of the supplied point relative to the source frame, in m/s
     * @param localAcceleration acceleration of the supplied point relative to the source frame, in m/s²
     * @return acceleration in destination coordinates, accounting for frame translation, rotation and the point's
     *     relative motion
     * @see #transformVelocityTo(ReferenceFrame, Vec2, Vec2)
     */
    public Vec2 transformAccelerationTo(ReferenceFrame target, Vec2 localPosition, Vec2 localVelocity, Vec2 localAcceleration) {
        Transform relative = Objects.requireNonNull(target, "target").relativeTransform(this);
        double rotatedPositionX = relative.rotation().rotateX(localPosition.x, localPosition.y);
        double rotatedPositionY = relative.rotation().rotateY(localPosition.x, localPosition.y);
        double rotatedVelocityX = relative.rotation().rotateX(localVelocity.x, localVelocity.y);
        double rotatedVelocityY = relative.rotation().rotateY(localVelocity.x, localVelocity.y);
        double rotatedAccelerationX = relative.rotation().rotateX(localAcceleration.x, localAcceleration.y);
        double rotatedAccelerationY = relative.rotation().rotateY(localAcceleration.x, localAcceleration.y);
        double angularVelocity = relative.angularVelocity();
        double centripetal = angularVelocity * angularVelocity;
        return new Vec2(relative.ax() + rotatedAccelerationX - 2 * angularVelocity * rotatedVelocityY - relative.angularAcceleration() * rotatedPositionY - centripetal * rotatedPositionX,
                relative.ay() + rotatedAccelerationY + 2 * angularVelocity * rotatedVelocityX + relative.angularAcceleration() * rotatedPositionX - centripetal * rotatedPositionY);
    }

    /**
     * Converts local acceleration to inertial universe acceleration.
     *
     * @param localPosition point in source-frame coordinates in meters, measured from that frame's origin
     * @param localVelocity velocity of the supplied point relative to the source frame, in m/s
     * @param localAcceleration acceleration of the supplied point relative to the source frame, in m/s²
     * @return inertial acceleration of the supplied point in m/s²
     */
    public Vec2 toUniverseAcceleration(Vec2 localPosition, Vec2 localVelocity, Vec2 localAcceleration) { return transformAccelerationTo(UNIVERSE, localPosition, localVelocity, localAcceleration); }

    /**
     * Converts universe acceleration to this frame, including rotating-frame terms.
     *
     * @param universePosition point in stationary universe coordinates, in meters
     * @param universeVelocity inertial velocity of the supplied point in m/s
     * @param universeAcceleration inertial acceleration of the supplied point in m/s²
     * @return acceleration relative to this frame including rotating-frame terms, in m/s²
     */
    public Vec2 fromUniverseAcceleration(Vec2 universePosition, Vec2 universeVelocity, Vec2 universeAcceleration) { return UNIVERSE.transformAccelerationTo(this, universePosition, universeVelocity, universeAcceleration); }

    /**
     * Converts a point from this frame into its parent frame.
     *
     * @param localPosition point in source-frame coordinates in meters, measured from that frame's origin
     * @return position relative to the parent origin in parent axes, in meters
     */
    public Vec2 toParent(Vec2 localPosition) {
        if (owner == null) {
            return new Vec2(localPosition);
        }
        Transform transform = TRANSFORM_SCRATCH.get().single;
        transform.setIdentity();
        compose(transform, owner, transform);
        return transform.transformPosition(localPosition.x, localPosition.y);
    }

    /**
     * Converts a point in this frame into the parent frame.
     *
     * @param localPosition point in source-frame coordinates in meters, measured from that frame's origin
     * @return position relative to the parent origin in parent axes, in meters
     */
    public Vec2 toParentPosition(Vec2 localPosition) { return toParent(localPosition); }

    /**
     * Converts a point from the parent frame into this frame.
     *
     * @param parentPosition point relative to the parent origin, in parent axes and meters
     * @return position relative to this frame's origin and axes, in meters
     */
    public Vec2 fromParent(Vec2 parentPosition) {
        if (owner == null) {
            return new Vec2(parentPosition);
        }
        Vec2 localPosition = owner.getLocalPositionRef();
        double translatedX = parentPosition.x - localPosition.x;
        double translatedY = parentPosition.y - localPosition.y;
        Angle2D heading = owner.getLocalHeadingRef();
        return new Vec2(heading.inverseRotateX(translatedX, translatedY), heading.inverseRotateY(translatedX, translatedY));
    }

    /**
     * Converts a point in the parent frame into this frame.
     *
     * @param parentPosition point relative to the parent origin, in parent axes and meters
     * @return position relative to this frame's origin and axes, in meters
     */
    public Vec2 fromParentPosition(Vec2 parentPosition) { return fromParent(parentPosition); }

    /**
     * Converts a direction from this frame into parent axes.
     *
     * @param direction vector in this frame's axes, independent of frame origin
     * @return direction rotated into parent axes
     */
    public Vec2 toParentDirection(Vec2 direction) {
        return owner == null ? new Vec2(direction) : owner.getLocalHeadingRef().rotate(direction);
    }

    /**
     * Converts a direction from parent axes into this frame.
     *
     * @param direction vector in the parent frame's axes, independent of frame origin
     * @return direction expressed in this frame's axes
     */
    public Vec2 fromParentDirection(Vec2 direction) {
        return owner == null ? new Vec2(direction) : owner.getLocalHeadingRef().inverseRotate(direction);
    }

    /**
     * Converts a velocity at a local point into parent-frame axes.
     *
     * @param localPosition point in source-frame coordinates in meters, measured from that frame's origin
     * @param localVelocity velocity of the supplied point relative to the source frame, in m/s
     * @return velocity relative to the parent frame, in m/s
     */
    public Vec2 toParentVelocity(Vec2 localPosition, Vec2 localVelocity) {
        ReferenceFrame parent = getParent();
        return transformVelocityTo(parent == null ? UNIVERSE : parent, localPosition, localVelocity);
    }

    /**
     * Converts a velocity at a parent-frame point into this frame's axes.
     *
     * @param parentPosition point relative to the parent origin, in parent axes and meters
     * @param parentVelocity velocity of the supplied point relative to the parent frame, in m/s
     * @return velocity relative to this frame, in m/s
     */
    public Vec2 fromParentVelocity(Vec2 parentPosition, Vec2 parentVelocity) {
        ReferenceFrame parent = getParent();
        return (parent == null ? UNIVERSE : parent).transformVelocityTo(this, parentPosition, parentVelocity);
    }

    /**
     * Converts an acceleration at a local point into parent-frame axes.
     *
     * @param localPosition point in source-frame coordinates in meters, measured from that frame's origin
     * @param localVelocity velocity of the supplied point relative to the source frame, in m/s
     * @param localAcceleration acceleration of the supplied point relative to the source frame, in m/s²
     * @return acceleration relative to the parent frame, in m/s²
     */
    public Vec2 toParentAcceleration(Vec2 localPosition, Vec2 localVelocity, Vec2 localAcceleration) {
        ReferenceFrame parent = getParent();
        return transformAccelerationTo(parent == null ? UNIVERSE : parent, localPosition, localVelocity, localAcceleration);
    }

    /**
     * Converts an acceleration at a parent-frame point into this frame's axes.
     *
     * @param parentPosition point relative to the parent origin, in parent axes and meters
     * @param parentVelocity velocity of the supplied point relative to the parent frame, in m/s
     * @param parentAcceleration acceleration of the supplied point relative to the parent frame, in m/s²
     * @return acceleration relative to this frame, in m/s²
     */
    public Vec2 fromParentAcceleration(Vec2 parentPosition, Vec2 parentVelocity, Vec2 parentAcceleration) {
        ReferenceFrame parent = getParent();
        return (parent == null ? UNIVERSE : parent).transformAccelerationTo(this, parentPosition, parentVelocity, parentAcceleration);
    }

    /**
     * Converts a local orientation into parent axes.
     *
     * @param localOrientation orientation relative to this frame's axes, in radians
     * @return orientation in parent axes, in radians
     */
    public double toParentOrientation(double localOrientation) {
        return owner == null ? localOrientation : owner.getLocalHeadingRef().getTheta() + localOrientation;
    }

    /**
     * Converts an orientation in parent axes into this frame.
     *
     * @param parentOrientation orientation relative to the parent axes, in radians
     * @return orientation in this frame's axes, in radians
     */
    public double fromParentOrientation(double parentOrientation) {
        return owner == null ? parentOrientation : parentOrientation - owner.getLocalHeadingRef().getTheta();
    }

    /**
     * Converts a local orientation into universe axes.
     *
     * @param localOrientation orientation relative to this frame's axes, in radians
     * @return orientation in universe axes, in radians
     */
    public double toUniverseOrientation(double localOrientation) { return getUniverseOrientation() + localOrientation; }

    /**
     * Converts a universe orientation into this frame.
     *
     * @param universeOrientation orientation relative to universe axes, in radians
     * @return orientation in this frame's axes, in radians
     */
    public double fromUniverseOrientation(double universeOrientation) { return universeOrientation - getUniverseOrientation(); }

    /**
     * Converts angular velocity relative to this frame into parent-frame angular velocity.
     *
     * @param localAngularVelocity angular velocity relative to this frame, in rad/s
     * @return angular velocity relative to the parent frame in rad/s
     */
    public double toParentAngularVelocity(double localAngularVelocity) {
        return owner == null ? localAngularVelocity : owner.getLocalAngularVelocity() + localAngularVelocity;
    }

    /**
     * Converts parent-frame angular velocity into this frame's relative angular velocity.
     *
     * @param parentAngularVelocity angular velocity relative to the parent frame, in rad/s
     * @return angular velocity relative to this frame in rad/s
     */
    public double fromParentAngularVelocity(double parentAngularVelocity) {
        return owner == null ? parentAngularVelocity : parentAngularVelocity - owner.getLocalAngularVelocity();
    }

    /**
     * Converts angular acceleration relative to this frame into parent-frame angular acceleration.
     *
     * @param localAngularAcceleration angular acceleration relative to this frame, in rad/s²
     * @return angular acceleration relative to the parent frame in rad/s²
     */
    public double toParentAngularAcceleration(double localAngularAcceleration) {
        return owner == null ? localAngularAcceleration : owner.getLocalAngularAcceleration() + localAngularAcceleration;
    }

    /**
     * Converts parent-frame angular acceleration into this frame's relative angular acceleration.
     *
     * @param parentAngularAcceleration angular acceleration relative to the parent frame, in rad/s²
     * @return angular acceleration relative to this frame in rad/s²
     */
    public double fromParentAngularAcceleration(double parentAngularAcceleration) {
        return owner == null ? parentAngularAcceleration : parentAngularAcceleration - owner.getLocalAngularAcceleration();
    }

    /**
     * Freezes this frame's current universe-space pose for snapshot calculations.
     *
     * @return immutable inertial pose and motion of the frame at capture time
     */
    public State capture() {
        Transform transform = transformToUniverse();
        return new State(new SnapshotVector(transform.x(), transform.y()), new SnapshotVector(transform.vx(), transform.vy()),
                new SnapshotVector(transform.ax(), transform.ay()), getUniverseOrientation(), transform.angularVelocity(), transform.angularAcceleration());
    }

    /**
     * Freezes an already published reference body without reading live simulation state.
     *
     * @param reference already published reference-body physics in universe coordinates
     * @return immutable frame using the same epoch as the supplied snapshot
     */
    public static State capture(PhysicsSnapshot reference) {
        return new State(reference.position(), reference.velocity(), reference.acceleration(), reference.heading(), reference.angularVelocity(), reference.angularAcceleration());
    }

    /** Notifies path caches that a body has been assigned to a different parent frame. */
    static void invalidateHierarchy() {
        TOPOLOGY_REVISION.incrementAndGet();
    }

    /** Checks the owner chain for cycles or frames detached from the universe. */
    void validateHierarchy() {
        pathToRoot();
    }

    /** Transforms a heading between live frames using stored coefficients, without converting through radians. */
    void transformHeadingTo(ReferenceFrame target, Angle2D heading, Angle2D destination) {
        Transform relative = Objects.requireNonNull(target, "target").relativeTransform(this);
        destination.setHeading(relative.rotation());
        destination.addHeading(heading);
    }

    /** Converts a position between two live frames by composing them through their common ancestor. */
    private Vec2 transformPositionFrom(ReferenceFrame source, Vec2 position) {
        Transform relative = relativeTransform(source);
        return relative.transformPosition(position.x, position.y);
    }

    /**
     * Computes this frame relative to a source frame, including rotating-frame velocity and
     * acceleration terms. The returned axes are the target frame's axes.
     */
    private Transform relativeTransform(ReferenceFrame source) {
        ReferenceFrame sourceFrame = source.canonical();
        ReferenceFrame targetFrame = canonical();
        ReferenceFrame common = commonAncestor(sourceFrame, targetFrame);
        TransformScratch scratch = TRANSFORM_SCRATCH.get();
        sourceFrame.transformToAncestor(common, scratch.from);
        targetFrame.transformToAncestor(common, scratch.to);
        Transform from = scratch.from;
        Transform to = scratch.to;
        Angle2D targetRotation = to.rotation();
        double deltaX = from.x() - to.x();
        double deltaY = from.y() - to.y();
        double relativeX = targetRotation.inverseRotateX(deltaX, deltaY);
        double relativeY = targetRotation.inverseRotateY(deltaX, deltaY);
        double velocityDeltaX = from.vx() - to.vx();
        double velocityDeltaY = from.vy() - to.vy();
        double relativeVelocityX = targetRotation.inverseRotateX(velocityDeltaX, velocityDeltaY) + to.angularVelocity() * relativeY;
        double relativeVelocityY = targetRotation.inverseRotateY(velocityDeltaX, velocityDeltaY) - to.angularVelocity() * relativeX;
        double accelerationDeltaX = from.ax() - to.ax();
        double accelerationDeltaY = from.ay() - to.ay();
        double relativeAccelerationX = targetRotation.inverseRotateX(accelerationDeltaX, accelerationDeltaY);
        double relativeAccelerationY = targetRotation.inverseRotateY(accelerationDeltaX, accelerationDeltaY);
        double angularVelocity = to.angularVelocity();
        double centripetal = angularVelocity * angularVelocity;
        relativeAccelerationX += 2 * angularVelocity * relativeVelocityY + to.angularAcceleration() * relativeY + centripetal * relativeX;
        relativeAccelerationY += -2 * angularVelocity * relativeVelocityX - to.angularAcceleration() * relativeX + centripetal * relativeY;
        Transform relative = scratch.relative.set(relativeX, relativeY, relativeVelocityX, relativeVelocityY, relativeAccelerationX, relativeAccelerationY,
                from.angularVelocity() - to.angularVelocity(), from.angularAcceleration() - to.angularAcceleration());
        relative.rotation().setHeading(from.rotation());
        relative.rotation().addHeading(targetRotation.getCos(), -targetRotation.getSin());
        return relative;
    }

    /** Resolves the live frame's transform in stationary universe coordinates. */
    private Transform transformToUniverse() {
        return canonical().transformToAncestor(UNIVERSE, TRANSFORM_SCRATCH.get().universe);
    }

    /** Composes into a caller-owned destination so each hierarchy level does not allocate a transform. */
    private Transform transformToAncestor(ReferenceFrame ancestor, Transform destination) {
        ReferenceFrame[] path = pathToRoot();
        int ancestorIndex = -1;
        for (int i = 0; i < path.length; i++) {
            if (path[i] == ancestor) {
                ancestorIndex = i;
                break;
            }
        }
        if (ancestorIndex < 0) {
            throw new IllegalArgumentException("The requested frame is not an ancestor");
        }
        destination.setIdentity();
        for (int i = ancestorIndex - 1; i >= 0; i--) {
            compose(destination, path[i].owner, destination);
        }
        return destination;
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
    private ReferenceFrame[] pathToRoot() {
        ReferenceFrame self = canonical();
        long revision = TOPOLOGY_REVISION.get();
        ReferenceFrame[] cached = self.cachedPath;
        if (cached != null && self.cachedRevision == revision) {
            return cached;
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
        return result;
    }

    /** Sums local radian headings only when a scalar orientation API needs them. */
    private double orientationToAncestor(ReferenceFrame ancestor) {
        ReferenceFrame[] path = pathToRoot();
        int ancestorIndex = -1;
        for (int i = 0; i < path.length; i++) {
            if (path[i] == ancestor) {
                ancestorIndex = i;
                break;
            }
        }
        if (ancestorIndex < 0) {
            throw new IllegalArgumentException("The requested frame is not an ancestor");
        }
        double orientation = 0;
        for (int i = ancestorIndex - 1; i >= 0; i--) {
            orientation += path[i].owner.getLocalHeadingRef().getTheta();
        }
        return orientation;
    }

    /** Finds the closest shared ancestor in the two frame-to-universe paths. */
    private static ReferenceFrame commonAncestor(ReferenceFrame first, ReferenceFrame second) {
        ReferenceFrame[] firstPath = first.pathToRoot();
        ReferenceFrame[] secondPath = second.pathToRoot();
        for (int firstIndex = 0; firstIndex < firstPath.length; firstIndex++) {
            for (int secondIndex = 0; secondIndex < secondPath.length; secondIndex++) {
                if (firstPath[firstIndex] == secondPath[secondIndex]) {
                    return firstPath[firstIndex];
                }
            }
        }
        throw new IllegalStateException("Reference frames do not share the universe");
    }

    /**
     * Applies a body's local state to its parent's world transform, including Coriolis,
     * angular-acceleration and centripetal terms for nested rotating frames.
     */
    private static void compose(Transform parent, PhysicalBody child, Transform destination) {
        double parentX = parent.x();
        double parentY = parent.y();
        double parentVelocityX = parent.vx();
        double parentVelocityY = parent.vy();
        double parentAccelerationX = parent.ax();
        double parentAccelerationY = parent.ay();
        Angle2D parentRotation = parent.rotation();
        double parentAngularVelocity = parent.angularVelocity();
        double parentAngularAcceleration = parent.angularAcceleration();
        Vec2 localPosition = child.getLocalPositionRef();
        Vec2 localVelocity = child.getLocalVelocityRef();
        Vec2 localAcceleration = child.getLocalAccelerationRef();
        double rotatedPositionX = parentRotation.rotateX(localPosition.x, localPosition.y);
        double rotatedPositionY = parentRotation.rotateY(localPosition.x, localPosition.y);
        double rotatedVelocityX = parentRotation.rotateX(localVelocity.x, localVelocity.y);
        double rotatedVelocityY = parentRotation.rotateY(localVelocity.x, localVelocity.y);
        double rotatedAccelerationX = parentRotation.rotateX(localAcceleration.x, localAcceleration.y);
        double rotatedAccelerationY = parentRotation.rotateY(localAcceleration.x, localAcceleration.y);
        double centripetal = parentAngularVelocity * parentAngularVelocity;
        Angle2D localHeading = child.getLocalHeadingRef();
        destination.set(parentX + rotatedPositionX, parentY + rotatedPositionY,
                parentVelocityX + rotatedVelocityX - parentAngularVelocity * rotatedPositionY,
                parentVelocityY + rotatedVelocityY + parentAngularVelocity * rotatedPositionX,
                parentAccelerationX + rotatedAccelerationX - 2 * parentAngularVelocity * rotatedVelocityY - parentAngularAcceleration * rotatedPositionY - centripetal * rotatedPositionX,
                parentAccelerationY + rotatedAccelerationY + 2 * parentAngularVelocity * rotatedVelocityX + parentAngularAcceleration * rotatedPositionX - centripetal * rotatedPositionY,
                parentAngularVelocity + child.getLocalAngularVelocity(),
                parentAngularAcceleration + child.getLocalAngularAcceleration());
        if (destination != parent) {
            destination.rotation().setHeading(parentRotation);
        }
        destination.rotation().addHeading(localHeading);
    }

    /** Thread-local destinations let nested frame calculations reuse transforms without cross-thread sharing. */
    private static final class TransformScratch {
        private final Transform from = new Transform();
        private final Transform to = new Transform();
        private final Transform relative = new Transform();
        private final Transform universe = new Transform();
        private final Transform single = new Transform();
    }

    /** Private mutable transform; instances are only local destinations or thread-local scratch values. */
    private static final class Transform {
        private final Angle2D rotation = new Angle2D(1, 0);
        private double x;
        private double y;
        private double vx;
        private double vy;
        private double ax;
        private double ay;
        private double angularVelocity;
        private double angularAcceleration;

        private Transform set(double x, double y, double vx, double vy, double ax, double ay, double angularVelocity, double angularAcceleration) {
            this.x = x;
            this.y = y;
            this.vx = vx;
            this.vy = vy;
            this.ax = ax;
            this.ay = ay;
            this.angularVelocity = angularVelocity;
            this.angularAcceleration = angularAcceleration;
            return this;
        }

        private Transform setIdentity() {
            rotation.setHeading(1, 0);
            return set(0, 0, 0, 0, 0, 0, 0, 0);
        }

        private double x() { return x; }
        private double y() { return y; }
        private double vx() { return vx; }
        private double vy() { return vy; }
        private double ax() { return ax; }
        private double ay() { return ay; }
        private Angle2D rotation() { return rotation; }
        private double angularVelocity() { return angularVelocity; }
        private double angularAcceleration() { return angularAcceleration; }

        /** Applies this transform's rotation and translation without allocating an intermediate vector. */
        private Vec2 transformPosition(double positionX, double positionY) {
            return new Vec2(x + rotation.rotateX(positionX, positionY), y + rotation.rotateY(positionX, positionY));
        }
    }

    /**
     * Immutable captured frame state used with snapshots and inspection.
     *
     * @param origin inertial position of the frame origin in meters
     * @param velocity inertial translational velocity of the frame origin in m/s
     * @param acceleration inertial translational acceleration of the frame origin in m/s²
     * @param orientation orientation of the frame axes relative to universe axes, in radians
     * @param angularVelocity angular velocity of the frame relative to the universe, in rad/s
     * @param angularAcceleration angular acceleration of the frame relative to the universe, in rad/s²
     */
    public record State(SnapshotVector origin, SnapshotVector velocity, SnapshotVector acceleration, double orientation, double angularVelocity, double angularAcceleration) {
        /**
         * Creates a captured frame state with no rotation.
         *
         * @param origin inertial position of the frame origin in meters
         * @param velocity inertial translational velocity of the frame origin in m/s
         * @param acceleration inertial translational acceleration of the frame origin in m/s²
         */
        public State(SnapshotVector origin, SnapshotVector velocity, SnapshotVector acceleration) {
            this(origin, velocity, acceleration, 0, 0, 0);
        }

        /**
         * Returns a body's origin position in these captured frame coordinates.
         *
         * @param body published physics state to express relative to the captured frame
         * @return a body's origin position in these captured frame coordinates
         */
        public SnapshotVector getPos(PhysicsSnapshot body) {
            return toLocal(body.position());
        }

        /**
         * Returns rotating-frame velocity relative to this captured frame.
         *
         * @param body published physics state to express relative to the captured frame
         * @return rotating-frame velocity relative to this captured frame
         */
        public SnapshotVector getVel(PhysicsSnapshot body) {
            SnapshotVector delta = subtract(body.position(), origin);
            SnapshotVector relative = rotateSnapshot(subtract(body.velocity(), velocity), -orientation);
            SnapshotVector rotating = crossSnapshot(angularVelocity, rotateSnapshot(delta, -orientation));
            return new SnapshotVector(relative.x() - rotating.x(), relative.y() - rotating.y());
        }

        /**
         * Returns inertial relative velocity expressed in the captured frame's current axes.
         *
         * @param body published physics state to express relative to the captured frame
         * @return inertial relative velocity expressed in the captured frame's current axes
         */
        public SnapshotVector getInertialRelativeVelocity(PhysicsSnapshot body) {
            return rotateSnapshot(subtract(body.velocity(), velocity), -orientation);
        }

        /**
         * Returns the body's acceleration relative to this translating and rotating frame.
         *
         * @param body published physics state to express relative to the captured frame
         * @return the body's acceleration relative to this translating and rotating frame
         */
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

        /**
         * Converts a captured world-space position to these frame coordinates.
         *
         * @param worldPosition inertial position in meters, at the same instant as the captured frame
         * @return position in captured frame coordinates, in meters
         */
        public SnapshotVector toLocal(SnapshotVector worldPosition) {
            return rotateSnapshot(subtract(worldPosition, origin), -orientation);
        }

        /**
         * Converts a position in these frame coordinates to captured world space.
         *
         * @param localPosition position relative to the captured origin and axes, in meters
         * @return inertial position in meters
         */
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
