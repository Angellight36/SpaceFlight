package com.angellight.spacegame.math;

/** Allocating operations on double-precision vectors. */
public final class VectorMath {
    private VectorMath() { }

    public static Vec3 add(Vec3 a, Vec3 b) { return new Vec3(a.x + b.x, a.y + b.y, a.z + b.z); }
    public static Vec3 subtract(Vec3 a, Vec3 b) { return new Vec3(a.x - b.x, a.y - b.y, a.z - b.z); }
    public static Vec3 scale(Vec3 a, double factor) { return new Vec3(a.x * factor, a.y * factor, a.z * factor); }
    /** Writes the sum, allowing output to alias either input. */
    public static void add(Vec3 a, Vec3 b, Vec3 output) { output.set(a.x + b.x, a.y + b.y, a.z + b.z); }
    /** Writes the difference, allowing output to alias either input. */
    public static void subtract(Vec3 a, Vec3 b, Vec3 output) { output.set(a.x - b.x, a.y - b.y, a.z - b.z); }
    /** Writes a scaled vector, allowing output to alias the input. */
    public static void scale(Vec3 a, double factor, Vec3 output) { output.set(a.x * factor, a.y * factor, a.z * factor); }
    public static double dot(Vec3 a, Vec3 b) { return a.dot(b); }
    public static double length(Vec3 a) { return a.length(); }
    public static double distance(Vec3 a, Vec3 b) { return Math.hypot(Math.hypot(a.x - b.x, a.y - b.y), a.z - b.z); }

    public static Vec3 cross(Vec3 a, Vec3 b) {
        Vec3 result = new Vec3(0, 0, 0);
        Vec3.cross(a, b, result);
        return result;
    }

    public static Vec3 normalize(Vec3 a) {
        double largest = Math.max(Math.abs(a.x), Math.max(Math.abs(a.y), Math.abs(a.z)));
        if (largest == 0) return new Vec3(0, 0, 0);
        Vec3 scaled = new Vec3(a.x / largest, a.y / largest, a.z / largest);
        return scale(scaled, 1 / scaled.length());
    }
}
