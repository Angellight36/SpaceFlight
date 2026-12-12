package com.angellight.spacegame.math;

import com.angellight.spacegame.serialization.SerializationBuffer;
import com.angellight.spacegame.serialization.Storable;
import com.angellight.spacegame.serialization.DataNode;
import com.angellight.spacegame.serialization.SerializationCodec;

/**
 * Mutable double vector data; VectorMath supplies arithmetic and owners
 * determine SI units.
 */
public final class Vec2
    implements Storable<Vec2> {
    private static final Codec CODEC = new Codec();

    /** Returns the reusable bidirectional codec for vectors. */
    @Override
    public SerializationCodec<Vec2> getCodec() {
        return CODEC;
    }

    /** Mutable x component, in the frame and units selected by the caller. */
    public double x;
    /** Mutable y component, in the same frame and units as x. */
    public double y;

    /**
     * Creates a vector with finite components; callers can subsequently edit its
     * fields.
     *
     * @param x initial x component
     * @param y initial y component
     */
    public Vec2(double x, double y) {
        if (!Double.isFinite(x)) {
            throw new IllegalArgumentException("x must be finite.");
        }
        if (!Double.isFinite(y)) {
            throw new IllegalArgumentException("y must be finite.");
        }
        this.x = x;
        this.y = y;
    }

    /**
     * Creates a vector with finite components from an exsting vectors components; callers can subsequently edit its
     * fields.
     *
     * @param vec2 source vector whose components are copied
     */
    public Vec2(Vec2 vec2) {
        this.x = vec2.x;
        this.y = vec2.y;
    }

    @Override
    public String toString() {
        return getClass().getName()
            + "@"
            + Integer.toHexString(hashCode())
            + ":::" + "(" + x + ", " + y
            + ")";
    }

    /** Reads and writes vector components in SI units. */
    public static final class Codec
        implements
        SerializationCodec<Vec2> {
        @Override
        public SerializationBuffer serialize(Vec2 object) {
            SerializationBuffer data = new SerializationBuffer();
            data.put("X", object.x);
            data.put("Y", object.y);
            return data;
        }

        @Override
        public Vec2 deserialize(DataNode data) {
            return new Vec2(data.get("X").asDouble(), data.get("Y").asDouble());
        }
    }


}
