package com.angellight.spacegame.geometry;

import java.util.ArrayList;
import java.util.List;
import com.angellight.spacegame.math.InertiaTensor;
import com.angellight.spacegame.math.Vec3;
import com.angellight.spacegame.math.VectorMath;

/** Convex polyhedron described by vertices and a closed triangulated surface. */
public final class ConvexHull implements Geometry {
    public record Face(int a, int b, int c) { }

    private final List<Point> vertices;
    private final List<Face> faces;
    private final double radius;

    public ConvexHull(List<Point> vertices, List<Face> faces) {
        this.vertices = List.copyOf(vertices);
        if (vertices.size() < 4 || faces.size() < 4) throw new IllegalArgumentException("A hull needs at least four vertices and faces");
        Vec3 center = average(vertices);
        ArrayList<Face> oriented = new ArrayList<>();
        for (Face face : faces) {
            Vec3 a = vertex(face.a), b = vertex(face.b), c = vertex(face.c);
            Vec3 normal = VectorMath.cross(VectorMath.subtract(b, a), VectorMath.subtract(c, a));
            if (normal.length() == 0) throw new IllegalArgumentException("Degenerate hull face");
            if (normal.dot(VectorMath.subtract(center, a)) > 0) {
                face = new Face(face.a, face.c, face.b);
                normal = VectorMath.scale(normal, -1);
            }
            double tolerance = 1e-9 * normal.length() * Math.max(1, center.length());
            for (Point point : vertices) {
                if (normal.dot(VectorMath.subtract(point.vector(), a)) > tolerance) throw new IllegalArgumentException("Faces do not bound a convex hull");
            }
            oriented.add(face);
        }
        this.faces = List.copyOf(oriented);
        double max = 0;
        for (Point point : vertices) max = Math.max(max, point.vector().length());
        radius = max;
        massProperties(1);
    }

    public List<Point> vertices() { return vertices; }
    public List<Face> faces() { return faces; }
    private Vec3 vertex(int index) { return vertices.get(index).vector(); }

    private static Vec3 average(List<Point> points) {
        double x = 0, y = 0, z = 0;
        for (Point point : points) { x += point.x(); y += point.y(); z += point.z(); }
        return new Vec3(x / points.size(), y / points.size(), z / points.size());
    }

    @Override public double boundingRadius() { return radius; }

    @Override public double support(Vec3 direction) {
        double result = Double.NEGATIVE_INFINITY;
        for (Point point : vertices) result = Math.max(result, point.vector().dot(direction));
        return result;
    }

    @Override public boolean contains(Vec3 point) {
        for (Face face : faces) {
            Vec3 a = vertex(face.a);
            Vec3 normal = VectorMath.cross(VectorMath.subtract(vertex(face.b), a), VectorMath.subtract(vertex(face.c), a));
            if (normal.dot(VectorMath.subtract(point, a)) > 1e-10 * normal.length()) return false;
        }
        return true;
    }

    @Override public GeometryMassProperties massProperties(double mass) {
        Geometry.requireMass(mass);
        Vec3 reference = average(vertices);
        double volume = 0, mx = 0, my = 0, mz = 0;
        double xx = 0, yy = 0, zz = 0, xy = 0, xz = 0, yz = 0;
        for (Face face : faces) {
            Vec3 a = VectorMath.subtract(vertex(face.a), reference);
            Vec3 b = VectorMath.subtract(vertex(face.b), reference);
            Vec3 c = VectorMath.subtract(vertex(face.c), reference);
            double v = a.dot(VectorMath.cross(b, c)) / 6;
            volume += v;
            mx += v * (a.x + b.x + c.x) / 4;
            my += v * (a.y + b.y + c.y) / 4;
            mz += v * (a.z + b.z + c.z) / 4;
            xx += v * second(a.x, b.x, c.x, a.x, b.x, c.x);
            yy += v * second(a.y, b.y, c.y, a.y, b.y, c.y);
            zz += v * second(a.z, b.z, c.z, a.z, b.z, c.z);
            xy += v * second(a.x, b.x, c.x, a.y, b.y, c.y);
            xz += v * second(a.x, b.x, c.x, a.z, b.z, c.z);
            yz += v * second(a.y, b.y, c.y, a.z, b.z, c.z);
        }
        if (!(volume > 0)) throw new IllegalArgumentException("Hull must enclose positive volume");
        mx /= volume; my /= volume; mz /= volume;
        double density = mass / volume;
        InertiaTensor inertia = new InertiaTensor(density * (yy + zz) - mass * (my * my + mz * mz),
                density * (xx + zz) - mass * (mx * mx + mz * mz), density * (xx + yy) - mass * (mx * mx + my * my),
                -density * xy + mass * mx * my, -density * xz + mass * mx * mz, -density * yz + mass * my * mz);
        return new GeometryMassProperties(volume, new Point(reference.x + mx, reference.y + my, reference.z + mz), inertia);
    }

    private static double second(double ax, double bx, double cx, double ay, double by, double cy) {
        return (2 * (ax * ay + bx * by + cx * cy) + ax * by + ax * cy + bx * ay + bx * cy + cx * ay + cx * by) / 20;
    }
}
