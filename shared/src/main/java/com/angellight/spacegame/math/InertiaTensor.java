package com.angellight.spacegame.math;

import com.angellight.spacegame.serialization.DataNode;
import com.angellight.spacegame.serialization.SerializationBuffer;
import com.angellight.spacegame.serialization.SerializationCodec;
import com.angellight.spacegame.serialization.Storable;

/** Symmetric positive-definite inertia tensor about a body's center of mass, in kg·m². */
public record InertiaTensor(double xx, double yy, double zz, double xy, double xz, double yz) implements Storable<InertiaTensor> {
    private static final Codec CODEC = new Codec();
    public InertiaTensor {
        double minor = xx * yy - xy * xy;
        double determinant = xx * (yy * zz - yz * yz) - xy * (xy * zz - yz * xz) + xz * (xy * yz - yy * xz);
        if (!Double.isFinite(xx) || !Double.isFinite(yy) || !Double.isFinite(zz) || !Double.isFinite(xy) || !Double.isFinite(xz) || !Double.isFinite(yz)
                || !(xx > 0) || !(minor > 0) || !(determinant > 0) || !Double.isFinite(determinant)) {
            throw new IllegalArgumentException("Inertia tensor must be finite and positive definite");
        }
    }

    /** Creates a tensor whose principal axes coincide with the local axes. */
    public static InertiaTensor diagonal(double xx, double yy, double zz) {
        return new InertiaTensor(xx, yy, zz, 0, 0, 0);
    }

    /** Writes angular momentum for the supplied body-local angular velocity. */
    public void multiply(Vec3 vector, Vec3 output) {
        output.set(xx * vector.x + xy * vector.y + xz * vector.z, xy * vector.x + yy * vector.y + yz * vector.z, xz * vector.x + yz * vector.y + zz * vector.z);
    }

    /** Solves the tensor equation for angular velocity or acceleration. */
    public void solve(Vec3 vector, Vec3 output) {
        double a = yy * zz - yz * yz;
        double b = xz * yz - xy * zz;
        double c = xy * yz - xz * yy;
        double d = xx * zz - xz * xz;
        double e = xy * xz - xx * yz;
        double f = xx * yy - xy * xy;
        double determinant = xx * a + xy * b + xz * c;
        output.set((a * vector.x + b * vector.y + c * vector.z) / determinant, (b * vector.x + d * vector.y + e * vector.z) / determinant, (c * vector.x + e * vector.y + f * vector.z) / determinant);
    }

    /** Expresses this tensor in the axes reached by the supplied rotation. */
    public InertiaTensor rotated(Quaternion rotation) {
        Vec3 x = rotation.inverseRotate(new Vec3(1, 0, 0));
        Vec3 y = rotation.inverseRotate(new Vec3(0, 1, 0));
        Vec3 z = rotation.inverseRotate(new Vec3(0, 0, 1));
        Vec3 ix = new Vec3(0, 0, 0);
        Vec3 iy = new Vec3(0, 0, 0);
        Vec3 iz = new Vec3(0, 0, 0);
        multiply(x, ix);
        multiply(y, iy);
        multiply(z, iz);
        return new InertiaTensor(x.dot(ix), y.dot(iy), z.dot(iz), x.dot(iy), x.dot(iz), y.dot(iz));
    }

    @Override public SerializationCodec<InertiaTensor> getCodec() { return CODEC; }

    /** Stores the six independent entries of the symmetric tensor. */
    public static final class Codec implements SerializationCodec<InertiaTensor> {
        @Override public SerializationBuffer serialize(InertiaTensor tensor) {
            SerializationBuffer data = new SerializationBuffer();
            data.put("XX", tensor.xx); data.put("YY", tensor.yy); data.put("ZZ", tensor.zz);
            data.put("XY", tensor.xy); data.put("XZ", tensor.xz); data.put("YZ", tensor.yz);
            return data;
        }

        @Override public InertiaTensor deserialize(DataNode data) {
            return new InertiaTensor(data.get("XX").asDouble(), data.get("YY").asDouble(), data.get("ZZ").asDouble(), data.get("XY").asDouble(), data.get("XZ").asDouble(), data.get("YZ").asDouble());
        }
    }
}
