package com.angellight.spacegame.physics;

import java.util.ArrayList;
import java.util.List;

import com.angellight.spacegame.geometry.Circle;
import com.angellight.spacegame.geometry.CompoundGeometry;
import com.angellight.spacegame.geometry.ConvexPolygon;
import com.angellight.spacegame.geometry.Geometry;
import com.angellight.spacegame.geometry.OrientedBox;
import com.angellight.spacegame.geometry.Point;
import com.angellight.spacegame.math.Vec2;
import com.github.stephengold.joltjni.ConvexHullShapeSettings;
import com.github.stephengold.joltjni.JoltPhysicsObject;
import com.github.stephengold.joltjni.OffsetCenterOfMassShapeSettings;
import com.github.stephengold.joltjni.ShapeRefC;
import com.github.stephengold.joltjni.ShapeResult;
import com.github.stephengold.joltjni.SphereShape;
import com.github.stephengold.joltjni.StaticCompoundShapeSettings;
import com.github.stephengold.joltjni.Vec3;

/** Converts SpaceFlight's local 2D geometry into thin, independently owned Jolt shapes. */
final class JoltShapeFactory {
    private static final double HALF_DEPTH = 0.05;

    private JoltShapeFactory() { }

    static ShapeRefC create(Geometry geometry, Vec2 centerOfMass) {
        StaticCompoundShapeSettings compound = new StaticCompoundShapeSettings();
        List<JoltPhysicsObject> children = new ArrayList<>();
        try {
            append(geometry, 0, 0, 0, compound, children);
            try (ShapeResult result = compound.create()) {
                if (!result.isValid()) {
                    throw new IllegalArgumentException("Jolt could not create collision geometry: " + result.getError());
                }
                try (ShapeRefC base = result.get()) {
                    Vec3 nativeCenter = base.getCenterOfMass();
                    if (centerOfMass.x == nativeCenter.getX() && centerOfMass.y == nativeCenter.getY() && nativeCenter.getZ() == 0) {
                        return base.toRefC();
                    }
                    Vec3 offset = new Vec3(toFloat(centerOfMass.x - nativeCenter.getX(), "center of mass x"), toFloat(centerOfMass.y - nativeCenter.getY(), "center of mass y"), -nativeCenter.getZ());
                    try (OffsetCenterOfMassShapeSettings settings = new OffsetCenterOfMassShapeSettings(offset, base); ShapeResult centered = settings.create()) {
                        if (!centered.isValid()) {
                            throw new IllegalArgumentException("Jolt could not set the center of mass: " + centered.getError());
                        }
                        return centered.get();
                    }
                }
            }
        } finally {
            for (JoltPhysicsObject child : children) {
                child.close();
            }
            compound.close();
        }
    }

    private static void append(Geometry geometry, double tx, double ty, double angle, StaticCompoundShapeSettings compound, List<JoltPhysicsObject> children) {
        if (geometry instanceof CompoundGeometry nested) {
            for (CompoundGeometry.Part part : nested.parts()) {
                double cos = Math.cos(angle);
                double sin = Math.sin(angle);
                double childX = tx + cos * part.x() - sin * part.y();
                double childY = ty + sin * part.x() + cos * part.y();
                append(part.geometry(), childX, childY, angle + part.angle(), compound, children);
            }
            return;
        }
        if (geometry instanceof Circle circle) {
            SphereShape shape = new SphereShape(toFloat(circle.radius(), "circle radius"));
            children.add(shape);
            compound.addShape(toFloat(tx, "circle center x"), toFloat(ty, "circle center y"), 0, shape);
            return;
        }
        List<Point> vertices;
        if (geometry instanceof OrientedBox box) {
            vertices = box.vertices();
        } else if (geometry instanceof ConvexPolygon polygon) {
            vertices = polygon.vertices();
        } else {
            throw new IllegalArgumentException("Jolt shape conversion does not support " + geometry.getClass().getName());
        }
        Vec3[] points = new Vec3[vertices.size() * 2];
        double cos = Math.cos(angle);
        double sin = Math.sin(angle);
        int index = 0;
        for (Point vertex : vertices) {
            double x = tx + cos * vertex.x() - sin * vertex.y();
            double y = ty + sin * vertex.x() + cos * vertex.y();
            points[index++] = new Vec3(toFloat(x, "shape vertex x"), toFloat(y, "shape vertex y"), toFloat(-HALF_DEPTH, "shape depth"));
            points[index++] = new Vec3(toFloat(x, "shape vertex x"), toFloat(y, "shape vertex y"), toFloat(HALF_DEPTH, "shape depth"));
        }
        ConvexHullShapeSettings settings = new ConvexHullShapeSettings(points);
        try (ShapeResult result = settings.create()) {
            if (!result.isValid()) {
                throw new IllegalArgumentException("Jolt could not create convex geometry: " + result.getError());
            }
            ShapeRefC shape = result.get();
            children.add(shape);
            compound.addShape(0, 0, 0, shape);
        } finally {
            settings.close();
        }
    }

    private static float toFloat(double value, String property) {
        if (!Double.isFinite(value) || Math.abs(value) > Float.MAX_VALUE) {
            throw new IllegalArgumentException(property + " is outside Jolt's float shape range");
        }
        return (float) value;
    }
}
