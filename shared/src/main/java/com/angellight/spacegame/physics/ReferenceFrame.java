package com.angellight.spacegame.physics;

import java.util.Objects;

import com.angellight.spacegame.ID;
import com.angellight.spacegame.IdentityRegistry;
import com.angellight.spacegame.math.Quaternion;
import com.angellight.spacegame.math.Vec3;

/** Mutable parent-relative frame state. */
public interface ReferenceFrame extends ImmutableReferenceFrame {
    void setPosition(Vec3 position);
    void setOrientation(Quaternion orientation);
    void setVelocity(Vec3 velocity);
    void setAcceleration(Vec3 acceleration);
    void setAngularVelocity(Vec3 velocity);
    void setAngularAcceleration(Vec3 acceleration);

    /** Copies motion between frames sharing the same parent. */
    default void copyMotion(ImmutableReferenceFrame source) {
        Objects.requireNonNull(source, "source");
        if (!Objects.equals(getParentID(), source.getParentID())) throw new IllegalArgumentException("Reference frames must share a parent to copy motion");
        setPosition(source.getPosition());
        setOrientation(source.getOrientation());
        setVelocity(source.getVelocity());
        setAcceleration(source.getAcceleration());
        setAngularVelocity(source.getAngularVelocity());
        setAngularAcceleration(source.getAngularAcceleration());
    }

    /** Changes the parent without changing local state. */
    default void setParentIDRaw(ID parentID, IdentityRegistry identities) {
        FrameHierarchy.changeParent(this, parentID, identities, false);
    }

    /** Changes the parent while preserving instantaneous pose and motion. */
    default void changeParentID(ID parentID, IdentityRegistry identities) {
        FrameHierarchy.changeParent(this, parentID, identities, true);
    }
}
