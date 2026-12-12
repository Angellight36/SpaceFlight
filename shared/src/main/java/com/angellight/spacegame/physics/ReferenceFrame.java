package com.angellight.spacegame.physics;

import java.util.Objects;

import com.angellight.spacegame.ID;
import com.angellight.spacegame.IdentityRegistry;
import com.angellight.spacegame.math.Angle2D;
import com.angellight.spacegame.math.Vec2;

/** Mutable frame origin whose state is stored in axes fixed to its immediate parent. */
public interface ReferenceFrame extends ImmutableReferenceFrame {
    void setPosition(Vec2 position);

    void setOrientation(Angle2D orientation);

    void setVelocity(Vec2 velocity);

    void setAcceleration(Vec2 acceleration);

    void setAngularVelocity(double velocity);

    void setAngularAcceleration(double acceleration);

    default void addPosition(Vec2 position) {
        Vec2 next = getPosition();
        next.x += position.x;
        next.y += position.y;
        setPosition(next);
    }

    default void addOrientation(Angle2D orientation) {
        Angle2D next = getOrientation();
        next.addHeading(orientation);
        setOrientation(next);
    }

    default void addVelocity(Vec2 velocity) {
        Vec2 next = getVelocity();
        next.x += velocity.x;
        next.y += velocity.y;
        setVelocity(next);
    }

    default void addAcceleration(Vec2 acceleration) {
        Vec2 next = getAcceleration();
        next.x += acceleration.x;
        next.y += acceleration.y;
        setAcceleration(next);
    }

    default void addAngularVelocity(double velocity) {
        setAngularVelocity(getAngularVelocity() + velocity);
    }

    default void addAngularAcceleration(double acceleration) {
        setAngularAcceleration(getAngularAcceleration() + acceleration);
    }

    /** Copies local pose and motion, requiring that both frames retain the same parent. */
    default void copyMotion(ImmutableReferenceFrame source) {
        Objects.requireNonNull(source, "source");
        if (!Objects.equals(getParentID(), source.getParentID())) {
            throw new IllegalArgumentException("Reference frames must share a parent to copy motion");
        }
        setPosition(source.getPosition());
        setOrientation(source.getOrientation());
        setVelocity(source.getVelocity());
        setAcceleration(source.getAcceleration());
        setAngularVelocity(source.getAngularVelocity());
        setAngularAcceleration(source.getAngularAcceleration());
    }

    /** Changes parent without transforming state; this can move the frame discontinuously. */
    void setParentIDRaw(ID parentID);

    /** Changes parent while preserving inertial pose and motion, excluding accumulated forces. */
    default void changeParentID(ID parentID, IdentityRegistry registry) {
        ReferenceFrameTransform.changeParentID(this, parentID, registry);
    }
}
