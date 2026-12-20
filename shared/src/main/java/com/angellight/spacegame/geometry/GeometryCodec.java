package com.angellight.spacegame.geometry;

import java.util.ArrayList;
import java.util.List;
import com.angellight.spacegame.math.Quaternion;
import com.angellight.spacegame.math.Vec3;
import com.angellight.spacegame.serialization.DataNode;
import com.angellight.spacegame.serialization.SerializationBuffer;
import com.angellight.spacegame.serialization.SerializationCodec;

/** Shared save and network representation of component geometry. */
public final class GeometryCodec implements SerializationCodec<Geometry> {
    public static final GeometryCodec INSTANCE = new GeometryCodec();
    private enum Kind { SPHERE, BOX, HULL, COMPOUND }
    private GeometryCodec() { }

    @Override public SerializationBuffer serialize(Geometry geometry) {
        SerializationBuffer data = new SerializationBuffer();
        if (geometry instanceof Sphere sphere) {
            data.put("Kind", Kind.SPHERE);
            data.put("Radius", sphere.radius());
        } else if (geometry instanceof Box box) {
            data.put("Kind", Kind.BOX);
            data.put("HalfX", box.halfX());
            data.put("HalfY", box.halfY());
            data.put("HalfZ", box.halfZ());
        } else if (geometry instanceof ConvexHull hull) {
            data.put("Kind", Kind.HULL);
            SerializationBuffer vertices = new SerializationBuffer();
            int index = 0;
            for (Point point : hull.vertices()) vertices.put("Entry" + index++, point.vector());
            vertices.put("Size", index);
            data.put("Vertices", vertices);
            SerializationBuffer faces = new SerializationBuffer();
            index = 0;
            for (ConvexHull.Face face : hull.faces()) {
                SerializationBuffer entry = new SerializationBuffer();
                entry.put("A", face.a()); entry.put("B", face.b()); entry.put("C", face.c());
                faces.put("Entry" + index++, entry);
            }
            faces.put("Size", index);
            data.put("Faces", faces);
        } else if (geometry instanceof CompoundGeometry compound) {
            data.put("Kind", Kind.COMPOUND);
            SerializationBuffer parts = new SerializationBuffer();
            int index = 0;
            for (CompoundGeometry.Part part : compound.parts()) {
                SerializationBuffer entry = new SerializationBuffer();
                entry.put("Shape", serialize(part.geometry()));
                entry.put("Position", part.position());
                entry.put("Rotation", part.rotation());
                parts.put("Entry" + index++, entry);
            }
            parts.put("Size", index);
            data.put("Parts", parts);
        } else throw new IllegalArgumentException("Unsupported geometry " + geometry.getClass().getName());
        return data;
    }

    @Override public Geometry deserialize(DataNode data) {
        return switch (data.get("Kind").asEnum(Kind.class)) {
            case SPHERE -> new Sphere(data.get("Radius").asDouble());
            case BOX -> new Box(data.get("HalfX").asDouble(), data.get("HalfY").asDouble(), data.get("HalfZ").asDouble());
            case HULL -> readHull(data);
            case COMPOUND -> readCompound(data);
        };
    }

    private ConvexHull readHull(DataNode data) {
        List<Point> vertices = new ArrayList<>();
        for (DataNode entry : data.get("Vertices").entries()) {
            Vec3 point = entry.asObject(Vec3.class);
            vertices.add(new Point(point.x, point.y, point.z));
        }
        List<ConvexHull.Face> faces = new ArrayList<>();
        for (DataNode entry : data.get("Faces").entries()) faces.add(new ConvexHull.Face(Math.toIntExact(entry.get("A").asLong()), Math.toIntExact(entry.get("B").asLong()), Math.toIntExact(entry.get("C").asLong())));
        return new ConvexHull(vertices, faces);
    }

    private CompoundGeometry readCompound(DataNode data) {
        List<CompoundGeometry.Part> parts = new ArrayList<>();
        for (DataNode part : data.get("Parts").entries()) parts.add(new CompoundGeometry.Part(deserialize(part.get("Shape")), part.get("Position").asObject(Vec3.class), part.get("Rotation").asObject(Quaternion.class)));
        return new CompoundGeometry(parts);
    }
}
