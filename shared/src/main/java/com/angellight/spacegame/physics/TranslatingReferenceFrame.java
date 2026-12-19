package com.angellight.spacegame.physics;

import com.angellight.spacegame.ID;
import com.angellight.spacegame.IDGenerator;
import com.angellight.spacegame.IdentityRegistry;
import com.angellight.spacegame.math.Angle2D;
import com.angellight.spacegame.math.Vec2;

/** A frame at a body's center of mass whose axes remain aligned with the root. */
public final class TranslatingReferenceFrame implements ImmutableReferenceFrame {
    private final ID id;
    private final FrameHierarchy hierarchy = new FrameHierarchy();
    private final PhysicalBody anchor;
    private final IdentityRegistry identities;

    public TranslatingReferenceFrame(IDGenerator identification, PhysicalBody anchor, IdentityRegistry identities) {
        this.anchor = anchor;
        this.identities = identities;
        id = new ID(identification.nextID());
        identities.register(this);
        FrameHierarchy.attachNew(this, anchor.getID(), identities);
    }

    @Override public ID getID() { return id; }
    @Override public FrameHierarchy getFrameHierarchy() { return hierarchy; }
    @Override public Vec2 getPosition() { return anchor.getCenterOfMass(); }

    @Override public Angle2D getOrientation() {
        KinematicTransform motion = anchorMotion();
        Angle2D rotation = new Angle2D();
        motion.getRotation(rotation);
        return new Angle2D(rotation.getCos(), -rotation.getSin());
    }

    @Override public double getAngularVelocity() { return -anchorMotion().getAngularVelocity(); }
    @Override public double getAngularAcceleration() { return -anchorMotion().getAngularAcceleration(); }

    private KinematicTransform anchorMotion() {
        KinematicTransform motion = new KinematicTransform();
        ReferenceFrameTransform.resolveKinematicToRoot(anchor, identities, motion);
        return motion;
    }

    /** Returns the anchor's current force-derived acceleration in this frame's axes. */
    public Vec2 anchorAcceleration() {
        Vec2 force = anchor.getAccumulatedForce();
        force.x /= anchor.getMass();
        force.y /= anchor.getMass();
        ImmutableReferenceFrame parent = ReferenceFrameTransform.parentOf(anchor, identities);
        if (parent == null) return force;
        return ReferenceFrameTransform.transformDirection(parent, this, force, identities);
    }
}
