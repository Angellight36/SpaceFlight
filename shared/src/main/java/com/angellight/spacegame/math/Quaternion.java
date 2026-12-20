package com.angellight.spacegame.math;

import com.angellight.spacegame.serialization.DataNode;
import com.angellight.spacegame.serialization.SerializationBuffer;
import com.angellight.spacegame.serialization.SerializationCodec;
import com.angellight.spacegame.serialization.Storable;

/** Unit quaternion rotating local vectors into the enclosing coordinate system. */
public final class Quaternion implements Storable<Quaternion> {
    private static final Codec CODEC = new Codec();
    private double x;
    private double y;
    private double z;
    private double w = 1;

    public Quaternion() {
    }

    public Quaternion(double x, double y, double z, double w) {
        set(x, y, z, w);
    }

    public Quaternion(Quaternion source) {
        set(source);
    }

    public double x() { return x; }
    public double y() { return y; }
    public double z() { return z; }
    public double w() { return w; }

    /** Normalizes a finite, nonzero quaternion. */
    public void set(double x, double y, double z, double w) {
        double scale = Math.max(Math.max(Math.abs(x), Math.abs(y)), Math.max(Math.abs(z), Math.abs(w)));
        if (!(scale > 0) || !Double.isFinite(scale)) throw new IllegalArgumentException("Quaternion must be finite and nonzero");
        x /= scale;
        y /= scale;
        z /= scale;
        w /= scale;
        double length = Math.sqrt(x * x + y * y + z * z + w * w);
        this.x = x / length;
        this.y = y / length;
        this.z = z / length;
        this.w = w / length;
    }

    public void set(Quaternion source) {
        x = source.x;
        y = source.y;
        z = source.z;
        w = source.w;
    }

    /** Writes the composition that applies the second rotation before the first. */
    public static void multiply(Quaternion first, Quaternion second, Quaternion output) {
        double x = first.w * second.x + first.x * second.w + first.y * second.z - first.z * second.y;
        double y = first.w * second.y - first.x * second.z + first.y * second.w + first.z * second.x;
        double z = first.w * second.z + first.x * second.y - first.y * second.x + first.z * second.w;
        double w = first.w * second.w - first.x * second.x - first.y * second.y - first.z * second.z;
        output.set(x, y, z, w);
    }

    /** Writes the inverse rotation. */
    public void inverse(Quaternion output) {
        output.set(-x, -y, -z, w);
    }

    /** Rotates a vector, allowing the input and output to share storage. */
    public void rotate(Vec3 input, Vec3 output) {
        rotate(input, output, false);
    }

    /** Rotates a vector into local axes. */
    public void inverseRotate(Vec3 input, Vec3 output) {
        rotate(input, output, true);
    }

    private void rotate(Vec3 input, Vec3 output, boolean inverse) {
        double qx = inverse ? -x : x;
        double qy = inverse ? -y : y;
        double qz = inverse ? -z : z;
        double tx = 2 * (qy * input.z - qz * input.y);
        double ty = 2 * (qz * input.x - qx * input.z);
        double tz = 2 * (qx * input.y - qy * input.x);
        output.set(input.x + w * tx + qy * tz - qz * ty, input.y + w * ty + qz * tx - qx * tz, input.z + w * tz + qx * ty - qy * tx);
    }

    public Vec3 rotate(Vec3 input) {
        Vec3 output = new Vec3(0, 0, 0);
        rotate(input, output);
        return output;
    }

    public Vec3 inverseRotate(Vec3 input) {
        Vec3 output = new Vec3(0, 0, 0);
        inverseRotate(input, output);
        return output;
    }

    /** Writes a rotation whose axis and angle are encoded as a rotation vector in radians. */
    public static void fromRotationVector(Vec3 vector, Quaternion output) {
        double angle = vector.length();
        double factor = angle < 1e-8 ? 0.5 - angle * angle / 48 : Math.sin(angle * 0.5) / angle;
        output.set(vector.x * factor, vector.y * factor, vector.z * factor, Math.cos(angle * 0.5));
    }

    @Override
    public SerializationCodec<Quaternion> getCodec() {
        return CODEC;
    }

    /** Stores the four quaternion components. */
    public static final class Codec implements SerializationCodec<Quaternion> {
        @Override
        public SerializationBuffer serialize(Quaternion rotation) {
            SerializationBuffer data = new SerializationBuffer();
            data.put("X", rotation.x);
            data.put("Y", rotation.y);
            data.put("Z", rotation.z);
            data.put("W", rotation.w);
            return data;
        }

        @Override
        public Quaternion deserialize(DataNode data) {
            return new Quaternion(data.get("X").asDouble(), data.get("Y").asDouble(), data.get("Z").asDouble(), data.get("W").asDouble());
        }
    }
}
