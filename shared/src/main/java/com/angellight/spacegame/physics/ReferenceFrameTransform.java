package com.angellight.spacegame.physics;

import java.util.Objects;

import com.angellight.spacegame.ID;
import com.angellight.spacegame.IdentityRegistry;
import com.angellight.spacegame.math.Quaternion;
import com.angellight.spacegame.math.Vec3;

/** Resolves spatial and kinematic transforms between registered reference frames. */
public final class ReferenceFrameTransform {
    private ReferenceFrameTransform() { }

    /** Resolves a new spatial transform from source coordinates into target coordinates. */
    public static SpatialTransform resolveSpatial(ImmutableReferenceFrame source, ImmutableReferenceFrame target, IdentityRegistry identities) {
        SpatialTransform result = new SpatialTransform();
        resolveSpatial(source, target, identities, result);
        return result;
    }

    /** Recalculates the caller's spatial transform using only position and orientation. */
    public static void resolveSpatial(ImmutableReferenceFrame source, ImmutableReferenceFrame target, IdentityRegistry identities, SpatialTransform output) {
        resolve(source, target, identities, output);
    }

    /** Resolves a new transform of position, orientation and motion into target coordinates. */
    public static KinematicTransform resolveKinematic(ImmutableReferenceFrame source, ImmutableReferenceFrame target, IdentityRegistry identities) {
        KinematicTransform result = new KinematicTransform();
        resolveKinematic(source, target, identities, result);
        return result;
    }

    /** Recalculates the caller's kinematic transform using the current state of both branches. */
    public static void resolveKinematic(ImmutableReferenceFrame source, ImmutableReferenceFrame target, IdentityRegistry identities, KinematicTransform output) {
        resolve(source, target, identities, output);
    }

    /** Resolves spatial state into the frame's own root axes in one ascent. */
    public static void resolveSpatialToRoot(ImmutableReferenceFrame frame, IdentityRegistry identities, SpatialTransform output) {
        resolveToRoot(frame, identities, output);
    }

    /** Resolves spatial and kinematic state into the frame's own root axes in one ascent. */
    public static void resolveKinematicToRoot(ImmutableReferenceFrame frame, IdentityRegistry identities, KinematicTransform output) {
        resolveToRoot(frame, identities, output);
    }

    /** Resolves the parent link and checks the depth relationship. Returns null for a root. */
    static ImmutableReferenceFrame parentOf(ImmutableReferenceFrame frame, IdentityRegistry identities) {
        ID parentID = frame.getParentID();
        if (parentID == null) {
            if (frame.getDepth() != 0) {
                throw new IllegalStateException("A root reference frame must have depth zero");
            }
            return null;
        }
        ImmutableReferenceFrame parent = identities.require(parentID, ImmutableReferenceFrame.class);
        if (parent.getDepth() != frame.getDepth() - 1) {
            throw new IllegalStateException("Inconsistent hierarchy depth at reference frame " + frame.getID());
        }
        return parent;
    }

    /** Finds the nearest shared ancestor, possibly one of the supplied frames. */
    public static ImmutableReferenceFrame commonAncestor(ImmutableReferenceFrame first, ImmutableReferenceFrame second, IdentityRegistry identities) {
        requireRegistered(first, identities);
        requireRegistered(second, identities);
        return walkToCommonAncestor(first, second, identities, null, null, null);
    }

    /** Finds the root of a registered reference frame without building its ancestry. */
    public static ImmutableReferenceFrame rootOf(ImmutableReferenceFrame frame, IdentityRegistry identities) {
        requireRegistered(frame, identities);
        ImmutableReferenceFrame parent = parentOf(frame, identities);
        while (parent != null) {
            frame = parent;
            parent = parentOf(frame, identities);
        }
        return frame;
    }

    private static <T extends TransformAccumulator<T>> void resolve(ImmutableReferenceFrame source, ImmutableReferenceFrame target, IdentityRegistry identities, T output) {
        requireRegistered(source, identities);
        requireRegistered(target, identities);
        if (source == target) {
            output.setIdentity();
            return;
        }

        ID parentID = source.getParentID();
        if (target.getID().equals(parentID)) {
            output.readLink(source);
            return;
        }
        T targetBranch = output.targetBranch();
        if (parentID != null && parentID.equals(target.getParentID())) {
            // Immediate siblings need only their two local states.
            output.readLink(source);
            targetBranch.readLink(target);
        } else {
            output.setIdentity();
            targetBranch.setIdentity();
            walkToCommonAncestor(source, target, identities, output, targetBranch, output.parentLink());
        }
        output.expressIn(targetBranch);
    }

    private static <T extends TransformAccumulator<T>> void resolveToRoot(ImmutableReferenceFrame frame, IdentityRegistry identities, T output) {
        requireRegistered(frame, identities);
        ImmutableReferenceFrame parent = parentOf(frame, identities);
        if (parent == null) {
            output.setIdentity();
            return;
        }
        output.readLink(frame);
        frame = parent;
        parent = parentOf(frame, identities);
        while (parent != null) {
            T link = output.parentLink();
            link.readLink(frame);
            output.prepend(link);
            frame = parent;
            parent = parentOf(frame, identities);
        }
    }

    private static <T extends TransformAccumulator<T>> ImmutableReferenceFrame walkToCommonAncestor(ImmutableReferenceFrame source, ImmutableReferenceFrame target, IdentityRegistry identities, T sourceBranch, T targetBranch, T link) {
        while (source != target) {
            int sourceDepth = source.getDepth();
            int targetDepth = target.getDepth();
            if (sourceDepth == 0 && targetDepth == 0) {
                throw new IllegalArgumentException("Reference frames have disconnected roots");
            }
            if (sourceDepth >= targetDepth) {
                // At equal depth the next iteration advances the target, unless the frames have met.
                if (sourceBranch != null) {
                    link.readLink(source);
                    sourceBranch.prepend(link);
                }
                source = parentOf(source, identities);
            } else {
                if (targetBranch != null) {
                    link.readLink(target);
                    targetBranch.prepend(link);
                }
                target = parentOf(target, identities);
            }
        }
        return source;
    }

    private static void requireRegistered(ImmutableReferenceFrame frame, IdentityRegistry identities) {
        Objects.requireNonNull(frame, "frame");
        if (identities.get(frame.getID()) != frame) {
            throw new IllegalArgumentException("Reference frame is not registered in this simulation: " + frame.getID());
        }
        frame.getDepth();
    }

    /** Transforms a source point into target coordinates. */
    public static Vec3 transformPosition(ImmutableReferenceFrame source, ImmutableReferenceFrame target, Vec3 position, IdentityRegistry identities) {
        Vec3 output = new Vec3(0, 0, 0);
        resolveSpatial(source, target, identities).transformPosition(position, output);
        return output;
    }

    /** Transforms a source direction into target axes. */
    public static Vec3 transformDirection(ImmutableReferenceFrame source, ImmutableReferenceFrame target, Vec3 direction, IdentityRegistry identities) {
        Vec3 output = new Vec3(0, 0, 0);
        resolveSpatial(source, target, identities).transformDirection(direction, output);
        return output;
    }

    /** Transforms a source orientation into target axes. */
    public static Quaternion transformOrientation(ImmutableReferenceFrame source, ImmutableReferenceFrame target, Quaternion orientation, IdentityRegistry identities) {
        Quaternion output = new Quaternion();
        resolveSpatial(source, target, identities).transformOrientation(orientation, output);
        return output;
    }

    /** Transforms velocity including the motion of both frames. */
    public static Vec3 transformVelocity(ImmutableReferenceFrame source, ImmutableReferenceFrame target, Vec3 position, Vec3 velocity, IdentityRegistry identities) {
        Vec3 output = new Vec3(0, 0, 0);
        resolveKinematic(source, target, identities).transformVelocity(position, velocity, output);
        return output;
    }

    /** Transforms acceleration including rotating-frame terms. */
    public static Vec3 transformAcceleration(ImmutableReferenceFrame source, ImmutableReferenceFrame target, Vec3 position, Vec3 velocity, Vec3 acceleration, IdentityRegistry identities) {
        Vec3 output = new Vec3(0, 0, 0);
        resolveKinematic(source, target, identities).transformAcceleration(position, velocity, acceleration, output);
        return output;
    }

    /** Captures a registered frame's origin state in its root's coordinates. */
    public static State capture(ImmutableReferenceFrame frame, IdentityRegistry identities) {
        KinematicTransform transform = new KinematicTransform();
        resolveKinematicToRoot(frame, identities, transform);
        Vec3 position = new Vec3(0, 0, 0);
        Vec3 velocity = new Vec3(0, 0, 0);
        Vec3 acceleration = new Vec3(0, 0, 0);
        Quaternion rotation = new Quaternion();
        transform.getTranslation(position);
        transform.getRotation(rotation);
        transform.getVelocity(velocity);
        transform.getAcceleration(acceleration);
        return new State(position, velocity, acceleration, rotation, transform.getAngularVelocity(), transform.getAngularAcceleration());
    }

    /** Independent frame state expressed in root axes. */
    public record State(Vec3 origin, Vec3 velocity, Vec3 acceleration, Quaternion orientation, Vec3 angularVelocity, Vec3 angularAcceleration) {
        public State {
            origin = new Vec3(origin);
            velocity = new Vec3(velocity);
            acceleration = new Vec3(acceleration);
            orientation = new Quaternion(orientation);
            angularVelocity = new Vec3(angularVelocity);
            angularAcceleration = new Vec3(angularAcceleration);
        }

        @Override public Vec3 origin() { return new Vec3(origin); }
        @Override public Vec3 velocity() { return new Vec3(velocity); }
        @Override public Vec3 acceleration() { return new Vec3(acceleration); }
        @Override public Quaternion orientation() { return new Quaternion(orientation); }
        @Override public Vec3 angularVelocity() { return new Vec3(angularVelocity); }
        @Override public Vec3 angularAcceleration() { return new Vec3(angularAcceleration); }
    }
}
