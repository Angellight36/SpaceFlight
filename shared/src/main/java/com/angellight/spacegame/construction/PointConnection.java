package com.angellight.spacegame.construction;

import java.util.Objects;

import com.angellight.spacegame.ID;
import com.angellight.spacegame.IDGenerator;
import com.angellight.spacegame.math.Vec2;

/** Immutable description of a single force-limited point attachment between two components. */
public final class PointConnection implements Connection {
    private final ID id;
    private final ID firstComponentID;
    private final ID secondComponentID;
    private final Vec2 firstAttachmentPoint;
    private final Vec2 secondAttachmentPoint;
    private final double maximumForce;
    private final double stiffness;

    public PointConnection(IDGenerator identification, ID firstComponentID, ID secondComponentID, Vec2 firstAttachmentPoint, Vec2 secondAttachmentPoint, double maximumForce, double stiffness) {
        Objects.requireNonNull(identification, "identification");
        requireEndpoints(firstComponentID, secondComponentID);
        this.firstAttachmentPoint = copyFinite(firstAttachmentPoint, "firstAttachmentPoint");
        this.secondAttachmentPoint = copyFinite(secondAttachmentPoint, "secondAttachmentPoint");
        requirePositiveFinite(maximumForce, "maximumForce");
        requirePositiveFinite(stiffness, "stiffness");
        this.firstComponentID = firstComponentID;
        this.secondComponentID = secondComponentID;
        this.maximumForce = maximumForce;
        this.stiffness = stiffness;
        id = new ID(identification.nextID());
    }

    @Override
    public ID getID() {
        return id;
    }

    @Override
    public ID getFirstComponentID() {
        return firstComponentID;
    }

    @Override
    public ID getSecondComponentID() {
        return secondComponentID;
    }

    @Override
    public Vec2 getFirstAttachmentPoint() {
        return copy(firstAttachmentPoint);
    }

    @Override
    public Vec2 getSecondAttachmentPoint() {
        return copy(secondAttachmentPoint);
    }

    @Override
    public double getMaximumForce() {
        return maximumForce;
    }

    @Override
    public double getStiffness() {
        return stiffness;
    }

    static void requireEndpoints(ID firstComponentID, ID secondComponentID) {
        Objects.requireNonNull(firstComponentID, "firstComponentID");
        Objects.requireNonNull(secondComponentID, "secondComponentID");
        if (firstComponentID.equals(secondComponentID)) {
            throw new IllegalArgumentException("A point connection must join two distinct components");
        }
    }

    static Vec2 copyFinite(Vec2 value, String property) {
        Objects.requireNonNull(value, property);
        if (!Double.isFinite(value.x) || !Double.isFinite(value.y)) {
            throw new IllegalArgumentException(property + " must contain finite coordinates");
        }
        return copy(value);
    }

    static void requirePositiveFinite(double value, String property) {
        if (!Double.isFinite(value) || value <= 0) {
            throw new IllegalArgumentException(property + " must be positive and finite");
        }
    }

    private static Vec2 copy(Vec2 value) {
        return new Vec2(value.x, value.y);
    }
}
