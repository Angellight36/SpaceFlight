package com.angellight.spacegame.physics;

import java.util.ArrayList;
import com.angellight.spacegame.geometry.Box;
import com.angellight.spacegame.geometry.CompoundGeometry;
import com.angellight.spacegame.geometry.ConvexHull;
import com.angellight.spacegame.geometry.Geometry;
import com.angellight.spacegame.geometry.Point;
import com.angellight.spacegame.geometry.Sphere;
import com.angellight.spacegame.math.Quaternion;
import com.angellight.spacegame.math.Vec3;
import com.github.stephengold.joltjni.BoxShapeSettings;
import com.github.stephengold.joltjni.ConvexHullShapeSettings;
import com.github.stephengold.joltjni.OffsetCenterOfMassShapeSettings;
import com.github.stephengold.joltjni.Quat;
import com.github.stephengold.joltjni.ShapeRefC;
import com.github.stephengold.joltjni.ShapeResult;
import com.github.stephengold.joltjni.SphereShapeSettings;
import com.github.stephengold.joltjni.StaticCompoundShapeSettings;

/** Converts component-local volumes to owned Jolt shapes with the requested center of mass. */
final class JoltShapeFactory {
    private JoltShapeFactory() { }

    static ShapeRefC create(Geometry geometry, Vec3 center) {
        try (ShapeRefC shape = createShape(geometry)) {
            com.github.stephengold.joltjni.Vec3 nativeCenter = shape.getCenterOfMass();
            float x = checked(center.x - nativeCenter.getX());
            float y = checked(center.y - nativeCenter.getY());
            float z = checked(center.z - nativeCenter.getZ());
            if (x == 0 && y == 0 && z == 0) return shape.toRefC();
            try (OffsetCenterOfMassShapeSettings settings = new OffsetCenterOfMassShapeSettings(new com.github.stephengold.joltjni.Vec3(x, y, z), shape); ShapeResult result = settings.create()) {
                if (!result.isValid()) throw new IllegalArgumentException("Jolt center of mass: " + result.getError());
                return result.get();
            }
        }
    }

    private static ShapeRefC createShape(Geometry geometry) {
        if (geometry instanceof Sphere sphere) {
            try (SphereShapeSettings settings = new SphereShapeSettings(checked(sphere.radius())); ShapeResult result = settings.create()) {
                if (!result.isValid()) throw new IllegalArgumentException("Jolt sphere: " + result.getError());
                return result.get();
            }
        }
        if (geometry instanceof Box box) {
            try (BoxShapeSettings settings = new BoxShapeSettings(new com.github.stephengold.joltjni.Vec3(checked(box.halfX()), checked(box.halfY()), checked(box.halfZ())), 0); ShapeResult result = settings.create()) {
                if (!result.isValid()) throw new IllegalArgumentException("Jolt box: " + result.getError());
                return result.get();
            }
        }
        if (geometry instanceof ConvexHull hull) {
            com.github.stephengold.joltjni.Vec3[] vertices = new com.github.stephengold.joltjni.Vec3[hull.vertices().size()];
            for (int index = 0; index < vertices.length; index++) {
                Point point = hull.vertices().get(index);
                vertices[index] = new com.github.stephengold.joltjni.Vec3(checked(point.x()), checked(point.y()), checked(point.z()));
            }
            try (ConvexHullShapeSettings settings = new ConvexHullShapeSettings(vertices); ShapeResult result = settings.create()) {
                if (!result.isValid()) throw new IllegalArgumentException("Jolt hull: " + result.getError());
                return result.get();
            }
        }
        if (geometry instanceof CompoundGeometry compound) {
            ArrayList<ShapeRefC> children = new ArrayList<>();
            try (StaticCompoundShapeSettings settings = new StaticCompoundShapeSettings()) {
                for (CompoundGeometry.Part part : compound.parts()) {
                    ShapeRefC child = createShape(part.geometry());
                    children.add(child);
                    Vec3 position = part.position();
                    Quaternion rotation = part.rotation();
                    settings.addShape(new com.github.stephengold.joltjni.Vec3(checked(position.x), checked(position.y), checked(position.z)),
                            new Quat(checked(rotation.x()), checked(rotation.y()), checked(rotation.z()), checked(rotation.w())), child);
                }
                try (ShapeResult result = settings.create()) {
                    if (!result.isValid()) throw new IllegalArgumentException("Jolt compound: " + result.getError());
                    return result.get();
                }
            } finally {
                for (ShapeRefC child : children) child.close();
            }
        }
        throw new IllegalArgumentException("Unsupported geometry " + geometry.getClass().getName());
    }

    private static float checked(double value) {
        if (!Double.isFinite(value) || Math.abs(value) > Float.MAX_VALUE) throw new IllegalArgumentException("Shape coordinate outside float range");
        return (float) value;
    }
}
