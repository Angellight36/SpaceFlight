package com.angellight.spacegame.math;

/** Symmetric positive-definite inertia tensor about a body's center of mass, in kg·m². */
public record InertiaTensor(double xx, double yy, double zz, double xy, double xz, double yz) {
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
}
