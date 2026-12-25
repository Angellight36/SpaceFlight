package com.angellight.spacegame.construction;

import java.util.Objects;

import com.angellight.spacegame.ID;
import com.angellight.spacegame.IDGenerator;
import com.angellight.spacegame.math.Vec3;

/** Immutable description of one rigid point attachment and its unenforced failure-force metadata. */
public final class PointConnection implements Connection {
    private final ID id;
    private final ID firstComponentID;
    private final ID secondComponentID;
    private final Vec3 firstAttachmentPoint;
    private final Vec3 secondAttachmentPoint;
    private final double maximumForce;

    PointConnection(IDGenerator identification, ID firstComponentID, ID secondComponentID, Vec3 firstAttachmentPoint, Vec3 secondAttachmentPoint, double maximumForce) {
        this(identification, firstComponentID, secondComponentID, firstAttachmentPoint, secondAttachmentPoint, maximumForce, identification.nextID());
    }

    PointConnection(IDGenerator identification, ID firstComponentID, ID secondComponentID, Vec3 firstAttachmentPoint, Vec3 secondAttachmentPoint, double maximumForce, long restoredID) {
        Objects.requireNonNull(identification, "identification");
        requireEndpoints(firstComponentID, secondComponentID);
        this.firstAttachmentPoint = copyFinite(firstAttachmentPoint, "firstAttachmentPoint");
        this.secondAttachmentPoint = copyFinite(secondAttachmentPoint, "secondAttachmentPoint");
        requirePositiveFinite(maximumForce, "maximumForce");
        this.firstComponentID = firstComponentID;
        this.secondComponentID = secondComponentID;
        this.maximumForce = maximumForce;
        id = new ID(identification.requireIssued(restoredID));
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
    public Vec3 getFirstAttachmentPoint() {
        return copy(firstAttachmentPoint);
    }

    @Override
    public Vec3 getSecondAttachmentPoint() {
        return copy(secondAttachmentPoint);
    }

    @Override
    public double getMaximumForce() {
        return maximumForce;
    }

    static void requireEndpoints(ID firstComponentID, ID secondComponentID) {
        Objects.requireNonNull(firstComponentID, "firstComponentID");
        Objects.requireNonNull(secondComponentID, "secondComponentID");
        if (firstComponentID.equals(secondComponentID)) {
            throw new IllegalArgumentException("A point connection must join two distinct components");
        }
    }

    static Vec3 copyFinite(Vec3 value, String property) {
        Objects.requireNonNull(value, property);
        if (!Double.isFinite(value.x) || !Double.isFinite(value.y) || !Double.isFinite(value.z)) {
            throw new IllegalArgumentException(property + " must contain finite coordinates");
        }
        return copy(value);
    }

    static void requirePositiveFinite(double value, String property) {
        if (!Double.isFinite(value) || value <= 0) {
            throw new IllegalArgumentException(property + " must be positive and finite");
        }
    }

    private static Vec3 copy(Vec3 value) {
        return new Vec3(value);
    }
}
