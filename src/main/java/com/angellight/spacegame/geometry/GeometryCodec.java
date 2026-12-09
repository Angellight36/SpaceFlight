package com.angellight.spacegame.geometry;

import java.util.ArrayList;
import java.util.List;

import com.angellight.spacegame.serialization.DataNode;
import com.angellight.spacegame.serialization.SerializationBuffer;
import com.angellight.spacegame.serialization.SerializationCodec;

/** Explicit shared vocabulary for save-file and remote geometry descriptions. */
public final class GeometryCodec implements SerializationCodec<Geometry> {
    /** Shared codec used to encode and decode supported geometry types. */
    public static final GeometryCodec INSTANCE = new GeometryCodec();

    private enum Kind { CIRCLE, POLYGON, BOX, COMPOUND }

    private GeometryCodec() { }

    @Override
    public SerializationBuffer serialize(Geometry geometry) {
        SerializationBuffer data = new SerializationBuffer();
        if (geometry instanceof Circle circle) {
            data.put("Kind", Kind.CIRCLE);
            data.put("Radius", circle.radius());
        } else if (geometry instanceof ConvexPolygon polygon) {
            data.put("Kind", Kind.POLYGON);
            List<SerializationBuffer> vertices = new ArrayList<>();
            for (Point point : polygon.vertices()) {
                SerializationBuffer vertex = new SerializationBuffer();
                vertex.put("X", point.x());
                vertex.put("Y", point.y());
                vertices.add(vertex);
            }
            putEntries(data, "Vertices", vertices);
        } else if (geometry instanceof OrientedBox box) {
            data.put("Kind", Kind.BOX);
            data.put("HalfWidth", box.halfWidth());
            data.put("HalfHeight", box.halfHeight());
            data.put("X", box.x());
            data.put("Y", box.y());
            data.put("Angle", box.angle());
        } else if (geometry instanceof CompoundGeometry compound) {
            data.put("Kind", Kind.COMPOUND);
            List<SerializationBuffer> parts = new ArrayList<>();
            for (var part : compound.parts()) {
                SerializationBuffer entry = new SerializationBuffer();
                entry.put("Shape", serialize(part.geometry()));
                entry.put("X", part.x());
                entry.put("Y", part.y());
                entry.put("Angle", part.angle());
                parts.add(entry);
            }
            putEntries(data, "Parts", parts);
        } else {
            throw new IllegalArgumentException("Unknown geometry");
        }
        return data;
    }

    private static void putEntries(SerializationBuffer data, String name, List<SerializationBuffer> entries) {
        SerializationBuffer list = new SerializationBuffer();
        for (int i = 0; i < entries.size(); i++) list.put("Entry" + i, entries.get(i));
        list.put("Size", entries.size());
        data.put(name, list);
    }

    @Override
    public Geometry deserialize(DataNode data) {
        Kind kind = data.get("Kind").asEnum(Kind.class);
        return switch (kind) {
            case CIRCLE -> new Circle(data.get("Radius").asDouble());
            case BOX -> new OrientedBox(data.get("HalfWidth").asDouble(), data.get("HalfHeight").asDouble(), data.get("X").asDouble(), data.get("Y").asDouble(), data.get("Angle").asDouble());
            case POLYGON -> readPolygon(data);
            case COMPOUND -> readCompound(data);
        };
    }

    private static ConvexPolygon readPolygon(DataNode data) {
        List<Point> vertices = new ArrayList<>();
        for (DataNode vertex : data.get("Vertices").entries()) vertices.add(new Point(vertex.get("X").asDouble(), vertex.get("Y").asDouble()));
        return new ConvexPolygon(vertices);
    }

    private CompoundGeometry readCompound(DataNode data) {
        List<CompoundGeometry.Part> parts = new ArrayList<>();
        for (DataNode part : data.get("Parts").entries()) parts.add(new CompoundGeometry.Part(deserialize(part.get("Shape")), part.get("X").asDouble(), part.get("Y").asDouble(), part.get("Angle").asDouble()));
        return new CompoundGeometry(parts);
    }
}
