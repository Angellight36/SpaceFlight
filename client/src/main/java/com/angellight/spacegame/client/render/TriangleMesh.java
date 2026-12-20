package com.angellight.spacegame.client.render;

import java.util.ArrayList;
import java.util.List;

import com.angellight.spacegame.geometry.Box;
import com.angellight.spacegame.geometry.CompoundGeometry;
import com.angellight.spacegame.geometry.ConvexHull;
import com.angellight.spacegame.geometry.Geometry;
import com.angellight.spacegame.geometry.Point;
import com.angellight.spacegame.geometry.Sphere;
import com.angellight.spacegame.math.Quaternion;
import com.angellight.spacegame.math.Vec3;

/** Local-space triangles built when a published shape changes. */
final class TriangleMesh {
    final double[] vertices;
    final int[] faces;

    private TriangleMesh(List<Vec3> points, List<Integer> indices) {
        vertices = new double[points.size() * 3];
        for (int i = 0; i < points.size(); i++) {
            Vec3 p = points.get(i);
            vertices[3 * i] = p.x; vertices[3 * i + 1] = p.y; vertices[3 * i + 2] = p.z;
        }
        faces = new int[indices.size()];
        for (int i = 0; i < indices.size(); i++) faces[i] = indices.get(i);
    }

    static TriangleMesh build(Geometry geometry) {
        List<Vec3> points = new ArrayList<>();
        List<Integer> faces = new ArrayList<>();
        append(geometry, new Vec3(0, 0, 0), new Quaternion(), points, faces);
        return new TriangleMesh(points, faces);
    }

    private static void append(Geometry geometry, Vec3 position, Quaternion rotation, List<Vec3> points, List<Integer> faces) {
        if (geometry instanceof CompoundGeometry compound) {
            for (CompoundGeometry.Part part : compound.parts()) {
                Vec3 offset = rotation.rotate(part.position());
                offset.set(offset.x + position.x, offset.y + position.y, offset.z + position.z);
                Quaternion combined = new Quaternion();
                Quaternion.multiply(rotation, part.rotation(), combined);
                append(part.geometry(), offset, combined, points, faces);
            }
            return;
        }
        int start = points.size();
        if (geometry instanceof Box box) {
            for (int i = 0; i < 8; i++) add(points, new Vec3((i & 1) == 0 ? -box.halfX() : box.halfX(), (i & 2) == 0 ? -box.halfY() : box.halfY(), (i & 4) == 0 ? -box.halfZ() : box.halfZ()), position, rotation);
            int[] triangles = {0,2,1, 1,2,3, 4,5,6, 5,7,6, 0,1,4, 1,5,4, 2,6,3, 3,6,7, 0,4,2, 2,4,6, 1,3,5, 3,7,5};
            for (int index : triangles) faces.add(start + index);
        } else if (geometry instanceof ConvexHull hull) {
            for (Point point : hull.vertices()) add(points, point.vector(), position, rotation);
            for (ConvexHull.Face face : hull.faces()) triangle(faces, start + face.a(), start + face.b(), start + face.c());
        } else if (geometry instanceof Sphere sphere) {
            int latitudes = 16, longitudes = 32;
            for (int lat = 0; lat <= latitudes; lat++) {
                double a = Math.PI * lat / latitudes;
                for (int lon = 0; lon < longitudes; lon++) {
                    double b = 2 * Math.PI * lon / longitudes;
                    add(points, new Vec3(sphere.radius() * Math.sin(a) * Math.cos(b), sphere.radius() * Math.sin(a) * Math.sin(b), sphere.radius() * Math.cos(a)), position, rotation);
                }
            }
            for (int lat = 0; lat < latitudes; lat++) for (int lon = 0; lon < longitudes; lon++) {
                int a = start + lat * longitudes + lon, b = start + lat * longitudes + (lon + 1) % longitudes;
                int c = a + longitudes, d = b + longitudes;
                if (lat > 0) triangle(faces, a, c, b);
                if (lat < latitudes - 1) triangle(faces, b, c, d);
            }
        }
    }

    private static void add(List<Vec3> points, Vec3 point, Vec3 position, Quaternion rotation) {
        Vec3 transformed = rotation.rotate(point);
        transformed.set(transformed.x + position.x, transformed.y + position.y, transformed.z + position.z);
        points.add(transformed);
    }
    private static void triangle(List<Integer> faces, int a, int b, int c) { faces.add(a); faces.add(b); faces.add(c); }
}
