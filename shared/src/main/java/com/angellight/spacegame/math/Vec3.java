package com.angellight.spacegame.math;

import com.angellight.spacegame.serialization.DataNode;
import com.angellight.spacegame.serialization.SerializationBuffer;
import com.angellight.spacegame.serialization.SerializationCodec;
import com.angellight.spacegame.serialization.Storable;

/** Mutable double-precision vector. The owner determines its coordinate frame and units. */
public final class Vec3 implements Storable<Vec3> {
    private static final Codec CODEC = new Codec();

    public double x;
    public double y;
    public double z;

    public Vec3(double x, double y, double z) {
        set(x, y, z);
    }

    /** Creates a vector in the XY plane. */
    public Vec3(double x, double y) {
        this(x, y, 0);
    }

    public Vec3(Vec3 source) {
        this(source.x, source.y, source.z);
    }

    /** Writes finite coordinates into this vector. */
    public void set(double x, double y, double z) {
        if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)) throw new IllegalArgumentException("Vector coordinates must be finite");
        this.x = x;
        this.y = y;
        this.z = z;
    }

    public void set(Vec3 source) {
        set(source.x, source.y, source.z);
    }

    public double length() {
        return Math.hypot(Math.hypot(x, y), z);
    }

    public double dot(Vec3 other) {
        return x * other.x + y * other.y + z * other.z;
    }

    /** Writes the right-handed cross product, allowing output to alias either input. */
    public static void cross(Vec3 first, Vec3 second, Vec3 output) {
        double x = first.y * second.z - first.z * second.y;
        double y = first.z * second.x - first.x * second.z;
        double z = first.x * second.y - first.y * second.x;
        output.set(x, y, z);
    }

    @Override
    public SerializationCodec<Vec3> getCodec() {
        return CODEC;
    }

    @Override
    public String toString() {
        return "(" + x + ", " + y + ", " + z + ")";
    }

    /** Stores all three coordinates in the current save format. */
    public static final class Codec implements SerializationCodec<Vec3> {
        @Override
        public SerializationBuffer serialize(Vec3 vector) {
            SerializationBuffer data = new SerializationBuffer();
            data.put("X", vector.x);
            data.put("Y", vector.y);
            data.put("Z", vector.z);
            return data;
        }

        @Override
        public Vec3 deserialize(DataNode data) {
            return new Vec3(data.get("X").asDouble(), data.get("Y").asDouble(), data.get("Z").asDouble());
        }
    }
}
