package com.angellight.spacegame.physics;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

import com.angellight.spacegame.ID;
import com.angellight.spacegame.IdentityRegistry;
import com.angellight.spacegame.math.Angle2D;
import com.angellight.spacegame.math.Vec2;

/** Parent link, child IDs and derived depth owned by one reference frame. */
public final class FrameHierarchy {
    private static final int UNRESOLVED_DEPTH = -1;

    private ID parentID;
    private int depth;
    private ArrayList<ID> children;
    private List<ID> childView = List.of();

    ID parentID() {
        return parentID;
    }

    int depth() {
        if (depth == UNRESOLVED_DEPTH) {
            throw new IllegalStateException("Resolve the restored frame hierarchy before using its depth");
        }
        return depth;
    }

    List<ID> childIDs() {
        return childView;
    }

    /**
     * Records a pending parent before a frame enters the identity registry. This is for loading or setup.
     * It does not link the child to its parent. Publish the frame only after attaching it or restoring the tree.
     */
    public static void stageParentID(ReferenceFrame frame, ID parentID, IdentityRegistry identities) {
        FrameHierarchy links = frame.getFrameHierarchy();
        if (identities.get(frame.getID()) != null || links.parentID != null || !links.childView.isEmpty()) {
            throw new IllegalStateException("Only a fresh unregistered reference frame can stage a parent");
        }
        links.parentID = Objects.requireNonNull(parentID, "parentID");
        links.depth = UNRESOLVED_DEPTH;
    }

    /**
     * Restores derived hierarchy data for an unpublished world after all its identities have been registered.
     * Rejects missing, disconnected or cyclic relationships before the world can enter simulation.
     */
    public static void restoreTree(ImmutableReferenceFrame root, List<? extends ImmutableReferenceFrame> frames, IdentityRegistry identities) {
        if (identities.get(root.getID()) != root || root.getDepth() != 0 || root.getParentID() != null || !root.getChildIDs().isEmpty()) {
            throw new IllegalArgumentException("Restoration requires a registered root without children");
        }
        for (ImmutableReferenceFrame frame : frames) {
            FrameHierarchy links = frame.getFrameHierarchy();
            if (identities.get(frame.getID()) != frame) {
                throw new IllegalArgumentException("Restored reference frame " + frame.getID() + " is not registered");
            }
            if (links.parentID == null) {
                throw new IllegalArgumentException("Restored reference frame " + frame.getID() + " has no parent");
            }
            if (links.depth != UNRESOLVED_DEPTH) {
                throw new IllegalStateException("Reference frame " + frame.getID() + " is already linked");
            }
            ImmutableReferenceFrame parent = identities.require(links.parentID, ImmutableReferenceFrame.class);
            parent.getFrameHierarchy().addChild(frame.getID());
        }
        ArrayDeque<ImmutableReferenceFrame> pending = new ArrayDeque<>();
        pending.add(root);
        int visited = 0;
        while (!pending.isEmpty()) {
            ImmutableReferenceFrame parent = pending.removeFirst();
            for (ID childID : parent.getChildIDs()) {
                ImmutableReferenceFrame child = identities.require(childID, ImmutableReferenceFrame.class);
                FrameHierarchy childLinks = child.getFrameHierarchy();
                if (childLinks.depth != UNRESOLVED_DEPTH || !parent.getID().equals(childLinks.parentID)) {
                    throw new IllegalArgumentException("Inconsistent restored hierarchy at frame " + childID);
                }
                childLinks.depth = parent.getDepth() + 1;
                pending.addLast(child);
                visited++;
            }
        }
        if (visited != frames.size()) {
            throw new IllegalArgumentException("Restored reference frames contain a cycle or a disconnected root");
        }
    }

    /** Attaches a newly registered immutable frame to its parent. */
    public static void attachNew(ImmutableReferenceFrame frame, ID parentID, IdentityRegistry identities) {
        if (frame.getParentID() != null || frame.getDepth() != 0 || !frame.getChildIDs().isEmpty()) throw new IllegalArgumentException("Expected a fresh frame");
        changeParent(frame, parentID, identities, false);
    }

    static void changeParent(ImmutableReferenceFrame frame, ID parentID, IdentityRegistry identities, boolean preserveMotion) {
        if (identities.get(frame.getID()) != frame) {
            throw new IllegalArgumentException("Register the reference frame before changing its parent");
        }
        FrameHierarchy links = frame.getFrameHierarchy();
        ImmutableReferenceFrame oldParent = null;
        if (links.depth == UNRESOLVED_DEPTH) {
            if (preserveMotion) {
                throw new IllegalStateException("Attach the reference frame before preserving its motion");
            }
        } else {
            oldParent = ReferenceFrameTransform.parentOf(frame, identities);
            if (Objects.equals(parentID, links.parentID)) {
                return;
            }
        }

        ImmutableReferenceFrame newParent = parentID == null ? null : identities.require(parentID, ImmutableReferenceFrame.class);
        int previousDepth = Math.max(0, links.depth);
        int newDepth = 0;
        if (newParent != null) {
            newDepth = newParent.getDepth() + 1;
            ImmutableReferenceFrame ancestor = newParent;
            while (ancestor != null && ancestor.getDepth() >= previousDepth) {
                if (ancestor == frame) {
                    throw new IllegalArgumentException("Cannot reparent a frame beneath itself or its descendant");
                }
                ancestor = ReferenceFrameTransform.parentOf(ancestor, identities);
            }
            if (newParent.getChildIDs().contains(frame.getID())) {
                throw new IllegalStateException("New parent already lists child " + frame.getID());
            }
        }
        if (oldParent != null && !oldParent.getChildIDs().contains(frame.getID())) {
            throw new IllegalStateException("Previous parent does not list child " + frame.getID());
        }

        if (preserveMotion) {
            preserveMotion((ReferenceFrame) frame, oldParent, newParent, identities);
        } else if (oldParent != null && newParent != null) {
            ReferenceFrameTransform.commonAncestor(oldParent, newParent, identities);
        }

        int depthDifference = newDepth - previousDepth;
        if (oldParent != null) {
            oldParent.getFrameHierarchy().children.remove(frame.getID());
        }
        if (newParent != null) {
            newParent.getFrameHierarchy().addChild(frame.getID());
        }
        links.parentID = parentID;
        links.depth = newDepth;
        if (frame instanceof AbstractPhysicalBody body) {
            body.markStateChanged();
        }
        links.shiftDescendantDepths(depthDifference, identities);
    }

    private static void preserveMotion(ReferenceFrame frame, ImmutableReferenceFrame oldParent, ImmutableReferenceFrame newParent, IdentityRegistry identities) {
        if (oldParent == null) {
            throw new IllegalArgumentException("Cannot preserve motion when reparenting between disconnected roots");
        }
        KinematicTransform transform = new KinematicTransform();
        if (newParent == null) {
            ReferenceFrameTransform.resolveKinematicToRoot(oldParent, identities, transform);
        } else {
            ReferenceFrameTransform.resolveKinematic(oldParent, newParent, identities, transform);
        }
        Vec2 position = frame.getPosition();
        Vec2 velocity = frame.getVelocity();
        Vec2 acceleration = frame.getAcceleration();
        Angle2D orientation = frame.getOrientation();
        transform.transformAcceleration(position, velocity, acceleration, acceleration);
        transform.transformVelocity(position, velocity, velocity);
        transform.transformPosition(position, position);
        transform.transformOrientation(orientation, orientation);
        double angularVelocity = transform.transformAngularVelocity(frame.getAngularVelocity());
        double angularAcceleration = transform.transformAngularAcceleration(frame.getAngularAcceleration());
        if (!Double.isFinite(angularVelocity) || !Double.isFinite(angularAcceleration)) {
            throw new IllegalArgumentException("Reparenting must produce finite angular motion");
        }
        frame.setPosition(position);
        frame.setOrientation(orientation);
        frame.setVelocity(velocity);
        frame.setAcceleration(acceleration);
        frame.setAngularVelocity(angularVelocity);
        frame.setAngularAcceleration(angularAcceleration);
    }

    private void addChild(ID childID) {
        if (children == null) {
            children = new ArrayList<>();
            childView = Collections.unmodifiableList(children);
        }
        if (children.contains(childID)) {
            throw new IllegalArgumentException("Duplicate child " + childID);
        }
        children.add(childID);
    }

    private void shiftDescendantDepths(int difference, IdentityRegistry identities) {
        if (difference == 0 || childView.isEmpty()) {
            return;
        }
        ArrayDeque<ID> pending = new ArrayDeque<>(childView);
        while (!pending.isEmpty()) {
            ImmutableReferenceFrame child = identities.require(pending.removeFirst(), ImmutableReferenceFrame.class);
            child.getFrameHierarchy().depth += difference;
            pending.addAll(child.getChildIDs());
        }
    }

    /**
     * Unlinks a leaf immediately before its identity is removed. Only the identity registry should call this.
     * A parent with live children must be removed through separate, explicit child operations first.
     */
    public static void unlinkLeafForRemoval(ImmutableReferenceFrame frame, IdentityRegistry identities) {
        FrameHierarchy links = frame.getFrameHierarchy();
        if (!links.childView.isEmpty()) {
            throw new IllegalStateException("Remove or reparent child frames before removing frame " + frame.getID());
        }
        if (links.depth != UNRESOLVED_DEPTH && links.parentID != null) {
            ImmutableReferenceFrame parent = ReferenceFrameTransform.parentOf(frame, identities);
            ArrayList<ID> siblings = parent.getFrameHierarchy().children;
            if (siblings == null || !siblings.remove(frame.getID())) {
                throw new IllegalStateException("Parent does not list child " + frame.getID());
            }
        }
        links.parentID = null;
        links.depth = 0;
    }
}
