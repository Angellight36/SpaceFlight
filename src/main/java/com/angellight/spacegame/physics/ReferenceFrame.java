package com.angellight.spacegame.physics;

import java.util.Objects;
import com.angellight.spacegame.math.Vec2;
import com.angellight.spacegame.math.VectorMath;
import com.angellight.spacegame.snapshot.PhysicsSnapshot;
import com.angellight.spacegame.snapshot.SnapshotVector;

/** A live translating origin following one physical body, with axes always aligned with the universe. */
public final class ReferenceFrame {
    private static final ReferenceFrame UNIVERSE = new ReferenceFrame();
    private final PhysicalBody reference;

    public ReferenceFrame(PhysicalBody reference) {
        this.reference = Objects.requireNonNull(reference, "reference");
    }

    private ReferenceFrame() {
        reference = null;
    }

    /** The fixed universe origin has zero velocity and acceleration and follows no body. */
    public static ReferenceFrame universe() {
        return UNIVERSE;
    }

    public Vec2 getPos(PhysicalBody body) {
        return toLocal(body.getPositionRef());
    }

    public Vec2 getVel(PhysicalBody body) {
        return reference == null ? body.getVelocity() : VectorMath.subtract(body.getVelocityRef(), reference.getVelocityRef());
    }

    /** Subtracts stored linear accelerations; this does not estimate contact acceleration or add fictitious forces. */
    public Vec2 getAccel(PhysicalBody body) {
        return reference == null ? body.getAcceleration() : VectorMath.subtract(body.getAccelerationRef(), reference.getAccelerationRef());
    }

    /** Returns a fresh vector; neither the input nor either body can be changed through the result. */
    public Vec2 toLocal(Vec2 worldPosition) {
        return reference == null ? new Vec2(worldPosition) : VectorMath.subtract(worldPosition, reference.getPositionRef());
    }

    public Vec2 toWorld(Vec2 localPosition) {
        return reference == null ? new Vec2(localPosition) : VectorMath.add(localPosition, reference.getPositionRef());
    }

    /** Freezes the current frame for consumers that must not observe subsequent simulation updates. */
    public State capture() {
        if (reference == null) return new State(SnapshotVector.ZERO, SnapshotVector.ZERO, SnapshotVector.ZERO);
        return new State(SnapshotVector.copyOf(reference.getPositionRef()), SnapshotVector.copyOf(reference.getVelocityRef()), SnapshotVector.copyOf(reference.getAccelerationRef()));
    }

    /** Creates a frame from already frozen state, without reading a live body. */
    public static State capture(PhysicsSnapshot reference) {
        return new State(reference.position(), reference.velocity(), reference.acceleration());
    }

    /** Immutable frame state for snapshot calculations; outputs remain double precision and universe-aligned. */
    public record State(SnapshotVector origin, SnapshotVector velocity, SnapshotVector acceleration) {
        public SnapshotVector getPos(PhysicsSnapshot body) {
            return toLocal(body.position());
        }

        public SnapshotVector getVel(PhysicsSnapshot body) {
            return subtract(body.velocity(), velocity);
        }

        public SnapshotVector getAccel(PhysicsSnapshot body) {
            return subtract(body.acceleration(), acceleration);
        }

        public SnapshotVector toLocal(SnapshotVector worldPosition) {
            return subtract(worldPosition, origin);
        }

        public SnapshotVector toWorld(SnapshotVector localPosition) {
            return new SnapshotVector(localPosition.x() + origin.x(), localPosition.y() + origin.y());
        }

        private static SnapshotVector subtract(SnapshotVector value, SnapshotVector reference) {
            return new SnapshotVector(value.x() - reference.x(), value.y() - reference.y());
        }
    }
}
