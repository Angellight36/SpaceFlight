package com.angellight.spacegame.physics;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import com.angellight.spacegame.ID;
import com.angellight.spacegame.IdentityRegistry;
import com.angellight.spacegame.math.Angle2D;
import com.angellight.spacegame.math.Vec2;

/** Static transformations between identified frames, including rotating-frame motion terms. */
public final class ReferenceFrameTransform {
    private ReferenceFrameTransform() { }

    /** Transforms a frame-local point into target-frame coordinates. */
    public static Vec2 transformPosition(ImmutableReferenceFrame source, ImmutableReferenceFrame target, Vec2 position, IdentityRegistry identities) {
        Transform relative = relativeTransform(source, target, identities);
        return relative.transformPosition(position.x, position.y);
    }

    /** Rotates a direction between frames without applying translation. */
    public static Vec2 transformDirection(ImmutableReferenceFrame source, ImmutableReferenceFrame target, Vec2 direction, IdentityRegistry identities) {
        Transform relative = relativeTransform(source, target, identities);
        return relative.rotation().rotate(direction);
    }

    /** Transforms an orientation between parent axes without converting through mutable world state. */
    public static Angle2D transformOrientation(ImmutableReferenceFrame source, ImmutableReferenceFrame target, Angle2D orientation, IdentityRegistry identities) {
        Transform relative = relativeTransform(source, target, identities);
        Angle2D result = new Angle2D(relative.rotation().getCos(), relative.rotation().getSin());
        result.addHeading(orientation);
        return result;
    }

    /** Transforms point velocity, including translation and rotation of both frames. */
    public static Vec2 transformVelocity(ImmutableReferenceFrame source, ImmutableReferenceFrame target, Vec2 position, Vec2 velocity, IdentityRegistry identities) {
        Transform relative = relativeTransform(source, target, identities);
        double rotatedPositionX = relative.rotation().rotateX(position.x, position.y);
        double rotatedPositionY = relative.rotation().rotateY(position.x, position.y);
        double rotatedVelocityX = relative.rotation().rotateX(velocity.x, velocity.y);
        double rotatedVelocityY = relative.rotation().rotateY(velocity.x, velocity.y);
        return new Vec2(relative.vx() + rotatedVelocityX - relative.angularVelocity() * rotatedPositionY,
                relative.vy() + rotatedVelocityY + relative.angularVelocity() * rotatedPositionX);
    }

    /** Transforms point acceleration including Coriolis, angular acceleration, and centripetal terms. */
    public static Vec2 transformAcceleration(ImmutableReferenceFrame source, ImmutableReferenceFrame target, Vec2 position, Vec2 velocity, Vec2 acceleration, IdentityRegistry identities) {
        Transform relative = relativeTransform(source, target, identities);
        double rotatedPositionX = relative.rotation().rotateX(position.x, position.y);
        double rotatedPositionY = relative.rotation().rotateY(position.x, position.y);
        double rotatedVelocityX = relative.rotation().rotateX(velocity.x, velocity.y);
        double rotatedVelocityY = relative.rotation().rotateY(velocity.x, velocity.y);
        double rotatedAccelerationX = relative.rotation().rotateX(acceleration.x, acceleration.y);
        double rotatedAccelerationY = relative.rotation().rotateY(acceleration.x, acceleration.y);
        double angularVelocity = relative.angularVelocity();
        double centripetal = angularVelocity * angularVelocity;
        return new Vec2(relative.ax() + rotatedAccelerationX - 2 * angularVelocity * rotatedVelocityY - relative.angularAcceleration() * rotatedPositionY - centripetal * rotatedPositionX,
                relative.ay() + rotatedAccelerationY + 2 * angularVelocity * rotatedVelocityX + relative.angularAcceleration() * rotatedPositionX - centripetal * rotatedPositionY);
    }

    /** Transforms angular velocity relative to the target frame. */
    public static double transformAngularVelocity(ImmutableReferenceFrame source, ImmutableReferenceFrame target, double angularVelocity, IdentityRegistry identities) {
        return relativeTransform(source, target, identities).angularVelocity() + angularVelocity;
    }

    /** Transforms angular acceleration relative to the target frame. */
    public static double transformAngularAcceleration(ImmutableReferenceFrame source, ImmutableReferenceFrame target, double angularAcceleration, IdentityRegistry identities) {
        return relativeTransform(source, target, identities).angularAcceleration() + angularAcceleration;
    }

    /** Captures a frame's origin state in the inertial axes at the top of its identified parent chain. */
    public static State capture(ImmutableReferenceFrame frame, IdentityRegistry identities) {
        Transform world = toRoot(frame, identities);
        double orientation = orientationToRoot(frame, identities);
        return new State(new Vec2(world.x(), world.y()), new Vec2(world.vx(), world.vy()), new Vec2(world.ax(), world.ay()), orientation, world.angularVelocity(), world.angularAcceleration());
    }

    /** Preserves world pose and kinematic state when changing a frame's parent. Accumulated forces are untouched. */
    public static void changeParentID(ReferenceFrame frame, ID parentID, IdentityRegistry identities) {
        Objects.requireNonNull(frame, "frame");
        Objects.requireNonNull(identities, "identities");
        if (Objects.equals(frame.getParentID(), parentID)) {
            if (parentID != null) {
                identities.require(parentID, ImmutableReferenceFrame.class);
            }
            return;
        }

        List<ImmutableReferenceFrame> oldPath = pathToRoot(frame, identities);
        ImmutableReferenceFrame oldRoot = oldPath.get(oldPath.size() - 1);
        State state = capture(frame, identities);
        Vec2 position = state.origin();
        Vec2 velocity = state.velocity();
        Vec2 acceleration = state.acceleration();
        Angle2D orientation = new Angle2D(state.orientation());
        double angularVelocity = state.angularVelocity();
        double angularAcceleration = state.angularAcceleration();

        if (parentID != null) {
            ImmutableReferenceFrame newParent = identities.require(parentID, ImmutableReferenceFrame.class);
            List<ImmutableReferenceFrame> newPath = pathToRoot(newParent, identities);
            ImmutableReferenceFrame newRoot = newPath.get(newPath.size() - 1);
            if (!oldRoot.getID().equals(newRoot.getID())) {
                throw new IllegalArgumentException("Cannot reparent between disconnected reference-frame roots");
            }
            for (ImmutableReferenceFrame ancestor : newPath) {
                if (ancestor.getID().equals(frame.getID())) {
                    throw new IllegalArgumentException("Cannot reparent a frame beneath its own descendant");
                }
            }
            position = transformPosition(oldRoot, newParent, position, identities);
            velocity = transformVelocity(oldRoot, newParent, state.origin(), velocity, identities);
            acceleration = transformAcceleration(oldRoot, newParent, state.origin(), state.velocity(), acceleration, identities);
            orientation = transformOrientation(oldRoot, newParent, orientation, identities);
            angularVelocity = transformAngularVelocity(oldRoot, newParent, angularVelocity, identities);
            angularAcceleration = transformAngularAcceleration(oldRoot, newParent, angularAcceleration, identities);
        }

        frame.setParentIDRaw(parentID);
        frame.setPosition(position);
        frame.setOrientation(orientation);
        frame.setVelocity(velocity);
        frame.setAcceleration(acceleration);
        frame.setAngularVelocity(angularVelocity);
        frame.setAngularAcceleration(angularAcceleration);
    }

    /** Resolves the frame path to its root and rejects repeated identities or missing parents. */
    public static List<ImmutableReferenceFrame> pathToRoot(ImmutableReferenceFrame frame, IdentityRegistry identities) {
        Objects.requireNonNull(frame, "frame");
        Objects.requireNonNull(identities, "identities");
        List<ImmutableReferenceFrame> path = new ArrayList<>();
        Set<ID> visited = new HashSet<>();
        ImmutableReferenceFrame current = frame;
        while (true) {
            if (!visited.add(current.getID())) {
                throw new IllegalStateException("Cyclic reference-frame hierarchy at ID " + current.getID());
            }
            path.add(current);
            ID parentID = current.getParentID();
            if (parentID == null) {
                return List.copyOf(path);
            }
            current = identities.require(parentID, ImmutableReferenceFrame.class);
        }
    }

    /** Transforms an inertial point state into the axes of the frame's immediate parent. */
    public static State fromRoot(ImmutableReferenceFrame frame, State rootState, IdentityRegistry identities) {
        Objects.requireNonNull(rootState, "rootState");
        List<ImmutableReferenceFrame> path = pathToRoot(frame, identities);
        ImmutableReferenceFrame root = path.get(path.size() - 1);
        Vec2 position = rootState.origin();
        Vec2 velocity = rootState.velocity();
        Vec2 acceleration = rootState.acceleration();
        Angle2D orientation = new Angle2D(rootState.orientation());
        double angularVelocity = rootState.angularVelocity();
        double angularAcceleration = rootState.angularAcceleration();
        if (frame == root) {
            return rootState;
        }
        ImmutableReferenceFrame parent = identities.require(frame.getParentID(), ImmutableReferenceFrame.class);
        position = transformPosition(root, parent, position, identities);
        velocity = transformVelocity(root, parent, rootState.origin(), velocity, identities);
        acceleration = transformAcceleration(root, parent, rootState.origin(), rootState.velocity(), acceleration, identities);
        orientation = transformOrientation(root, parent, orientation, identities);
        angularVelocity = transformAngularVelocity(root, parent, angularVelocity, identities);
        angularAcceleration = transformAngularAcceleration(root, parent, angularAcceleration, identities);
        return new State(position, velocity, acceleration, orientation.getTheta(), angularVelocity, angularAcceleration);
    }

    private static Transform relativeTransform(ImmutableReferenceFrame source, ImmutableReferenceFrame target, IdentityRegistry identities) {
        List<ImmutableReferenceFrame> sourcePath = pathToRoot(source, identities);
        List<ImmutableReferenceFrame> targetPath = pathToRoot(target, identities);
        ImmutableReferenceFrame common = commonAncestor(sourcePath, targetPath);
        Transform from = transformToAncestor(sourcePath, common);
        Transform to = transformToAncestor(targetPath, common);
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
        Transform relative = new Transform().set(relativeX, relativeY, relativeVelocityX, relativeVelocityY, relativeAccelerationX, relativeAccelerationY,
                from.angularVelocity() - to.angularVelocity(), from.angularAcceleration() - to.angularAcceleration());
        relative.rotation().setHeading(from.rotation());
        relative.rotation().addHeading(targetRotation.getCos(), -targetRotation.getSin());
        return relative;
    }

    private static Transform toRoot(ImmutableReferenceFrame frame, IdentityRegistry identities) {
        List<ImmutableReferenceFrame> path = pathToRoot(frame, identities);
        return transformToAncestor(path, path.get(path.size() - 1));
    }

    private static double orientationToRoot(ImmutableReferenceFrame frame, IdentityRegistry identities) {
        double orientation = 0;
        for (ImmutableReferenceFrame current : pathToRoot(frame, identities)) {
            orientation += current.getOrientation().getTheta();
        }
        return orientation;
    }

    private static ImmutableReferenceFrame commonAncestor(List<ImmutableReferenceFrame> first, List<ImmutableReferenceFrame> second) {
        for (ImmutableReferenceFrame firstFrame : first) {
            for (ImmutableReferenceFrame secondFrame : second) {
                if (firstFrame.getID().equals(secondFrame.getID())) {
                    return firstFrame;
                }
            }
        }
        throw new IllegalArgumentException("Reference frames have disconnected roots");
    }

    private static Transform transformToAncestor(List<ImmutableReferenceFrame> path, ImmutableReferenceFrame ancestor) {
        int ancestorIndex = -1;
        for (int index = 0; index < path.size(); index++) {
            if (path.get(index).getID().equals(ancestor.getID())) {
                ancestorIndex = index;
                break;
            }
        }
        if (ancestorIndex < 0) {
            throw new IllegalArgumentException("The requested frame is not an ancestor");
        }
        Transform result = new Transform().setIdentity();
        for (int index = ancestorIndex - 1; index >= 0; index--) {
            compose(result, path.get(index), result);
        }
        return result;
    }

    private static void compose(Transform parent, ImmutableReferenceFrame child, Transform destination) {
        double parentX = parent.x();
        double parentY = parent.y();
        double parentVelocityX = parent.vx();
        double parentVelocityY = parent.vy();
        double parentAccelerationX = parent.ax();
        double parentAccelerationY = parent.ay();
        Angle2D parentRotation = new Angle2D(parent.rotation().getCos(), parent.rotation().getSin());
        double parentAngularVelocity = parent.angularVelocity();
        double parentAngularAcceleration = parent.angularAcceleration();
        Vec2 localPosition = child.getPosition();
        Vec2 localVelocity = child.getVelocity();
        Vec2 localAcceleration = child.getAcceleration();
        double rotatedPositionX = parentRotation.rotateX(localPosition.x, localPosition.y);
        double rotatedPositionY = parentRotation.rotateY(localPosition.x, localPosition.y);
        double rotatedVelocityX = parentRotation.rotateX(localVelocity.x, localVelocity.y);
        double rotatedVelocityY = parentRotation.rotateY(localVelocity.x, localVelocity.y);
        double rotatedAccelerationX = parentRotation.rotateX(localAcceleration.x, localAcceleration.y);
        double rotatedAccelerationY = parentRotation.rotateY(localAcceleration.x, localAcceleration.y);
        double centripetal = parentAngularVelocity * parentAngularVelocity;
        Angle2D localOrientation = child.getOrientation();
        destination.set(parentX + rotatedPositionX, parentY + rotatedPositionY,
                parentVelocityX + rotatedVelocityX - parentAngularVelocity * rotatedPositionY,
                parentVelocityY + rotatedVelocityY + parentAngularVelocity * rotatedPositionX,
                parentAccelerationX + rotatedAccelerationX - 2 * parentAngularVelocity * rotatedVelocityY - parentAngularAcceleration * rotatedPositionY - centripetal * rotatedPositionX,
                parentAccelerationY + rotatedAccelerationY + 2 * parentAngularVelocity * rotatedVelocityX + parentAngularAcceleration * rotatedPositionX - centripetal * rotatedPositionY,
                parentAngularVelocity + child.getAngularVelocity(), parentAngularAcceleration + child.getAngularAcceleration());
        if (destination != parent) {
            destination.rotation().setHeading(parentRotation);
        }
        destination.rotation().addHeading(localOrientation);
    }

    /** Frozen inertial origin state for frame transforms and reparenting. */
    public record State(Vec2 origin, Vec2 velocity, Vec2 acceleration, double orientation, double angularVelocity, double angularAcceleration) {
        public State {
            origin = copy(origin);
            velocity = copy(velocity);
            acceleration = copy(acceleration);
        }

        public State(Vec2 origin, Vec2 velocity, Vec2 acceleration) {
            this(origin, velocity, acceleration, 0, 0, 0);
        }

        @Override
        public Vec2 origin() {
            return copy(origin);
        }

        @Override
        public Vec2 velocity() {
            return copy(velocity);
        }

        @Override
        public Vec2 acceleration() {
            return copy(acceleration);
        }

        private static Vec2 copy(Vec2 value) {
            Objects.requireNonNull(value, "state vector");
            return new Vec2(value.x, value.y);
        }
    }

    private static final class Transform {
        private final Angle2D rotation = new Angle2D();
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
            rotation.setAngle(0);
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

        private Vec2 transformPosition(double positionX, double positionY) {
            return new Vec2(x + rotation.rotateX(positionX, positionY), y + rotation.rotateY(positionX, positionY));
        }
    }
}
