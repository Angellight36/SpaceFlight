package com.angellight.spacegame.construction;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.angellight.spacegame.GameState;
import com.angellight.spacegame.ID;
import com.angellight.spacegame.collision.Collidable;
import com.angellight.spacegame.geometry.Geometry;
import com.angellight.spacegame.geometry.GeometryCodec;
import com.angellight.spacegame.math.InertiaTensor;
import com.angellight.spacegame.math.Quaternion;
import com.angellight.spacegame.math.Vec3;
import com.angellight.spacegame.math.VectorMath;
import com.angellight.spacegame.physics.PhysicalBody;
import com.angellight.spacegame.serialization.DataNode;
import com.angellight.spacegame.serialization.SerializationBuffer;

/** Reads and writes construction domain state at an authoritative save boundary. */
public final class ConstructionSave {
    private ConstructionSave() { }

    public static SerializationBuffer write(GameState state) {
        SerializationBuffer data = new SerializationBuffer();
        data.put("Version", 1);
        SerializationBuffer bodies = new SerializationBuffer();
        int index = 0;
        for (Component component : state.construction.getComponents())
            bodies.put("Entry" + index++, writeComponent(state, component));
        bodies.put("Size", index);
        data.put("Components", bodies);
        SerializationBuffer links = new SerializationBuffer();
        index = 0;
        for (Connection link : state.construction.getConnections()) {
            SerializationBuffer entry = new SerializationBuffer();
            entry.put("ID", link.getID().getValue());
            entry.put("First", link.getFirstComponentID().getValue());
            entry.put("Second", link.getSecondComponentID().getValue());
            entry.put("FirstPoint", link.getFirstAttachmentPoint());
            entry.put("SecondPoint", link.getSecondAttachmentPoint());
            entry.put("MaximumForce", link.getMaximumForce());
            links.put("Entry" + index++, entry);
        }
        links.put("Size", index);
        data.put("Connections", links);
        return data;
    }

    private static SerializationBuffer writeComponent(GameState state, Component body) {
        SerializationBuffer data = new SerializationBuffer();
        data.put("ID", body.getID().getValue());
        data.put("Parent", body.getParentID().getValue());
        data.put("Kind", body instanceof ForceComponent ? Kind.THRUSTER : body instanceof PhysicalComponent ? Kind.PHYSICAL : Kind.BASIC);
        data.put("Geometry", GeometryCodec.INSTANCE.serialize(body.getGeometry()));
        data.put("Mass", body.getMass());
        data.put("Center", body.getCenterOfMass());
        data.put("Inertia", body.getInertiaTensor());
        data.put("Position", body.getPosition());
        data.put("Orientation", body.getOrientation());
        data.put("Velocity", body.getVelocity());
        data.put("Acceleration", body.getAcceleration());
        data.put("AngularVelocity", body.getAngularVelocity());
        data.put("AngularAcceleration", body.getAngularAcceleration());
        data.put("Physics", body instanceof PhysicalBody physical && state.physics.contains(physical));
        data.put("Collision", body instanceof Collidable collider && state.collidables.contains(collider));
        if (body instanceof PhysicalComponent physical) {
            data.put("Friction", physical.getFrictionCoefficient());
            data.put("Restitution", physical.getRestitutionCoefficient());
            if (physical.getMassGeometry() != null)
                data.put("MassGeometry", GeometryCodec.INSTANCE.serialize(physical.getMassGeometry()));
        }
        if (body instanceof ForceComponent force) {
            data.put("ApplicationPoint", force.getApplicationPoint());
            data.put("Direction", force.getDirection());
            data.put("MaximumThrust", force.getMaximumForce());
            if (force.getBinding() != null) {
                data.put("Channel", force.getBinding().channel());
                data.put("Polarity", force.getBinding().polarity());
            }
        }
        return data;
    }

    /** Resolves construction parents from the already restored celestial hierarchy, then point links. */
    public static void restore(GameState state, DataNode data) {
        if (data.get("Version").asLong() != 1)
            throw new IllegalArgumentException("Unsupported construction save version");
        Map<ID, List<DataNode>> children = new HashMap<>();
        Set<ID> ids = new HashSet<>();
        ArrayDeque<ID> parents = new ArrayDeque<>();
        parents.add(state.universe.getID());
        for (var body : state.universe.bodies)
            parents.add(body.getID());
        for (DataNode entry : data.get("Components").entries()) {
            ID id = new ID(state.identification.requireIssued(entry.get("ID").asLong()));
            if (!ids.add(id) || state.identities.get(id) != null)
                throw new IllegalArgumentException("Duplicate component ID " + id);
            ID parent = new ID(entry.get("Parent").asLong());
            List<DataNode> siblings = children.get(parent);
            if (siblings == null) {
                siblings = new ArrayList<>();
                children.put(parent, siblings);
            }
            siblings.add(entry);
        }
        while (!parents.isEmpty()) {
            ID parent = parents.removeFirst();
            List<DataNode> siblings = children.remove(parent);
            if (siblings == null)
                continue;
            for (DataNode entry : siblings)
                parents.add(restoreComponent(state, parent, entry).getID());
        }
        if (!children.isEmpty())
            throw new IllegalArgumentException("Construction has missing or cyclic frame parents");
        Map<Endpoints, List<Anchors>> layouts = new HashMap<>();
        for (DataNode entry : data.get("Connections").entries()) {
            ID first = new ID(entry.get("First").asLong());
            ID second = new ID(entry.get("Second").asLong());
            Vec3 a = vector(entry, "FirstPoint");
            Vec3 b = vector(entry, "SecondPoint");
            boolean ordered = first.getValue() < second.getValue();
            Endpoints pair = ordered ? new Endpoints(first, second) : new Endpoints(second, first);
            validateAnchors(layouts, pair, ordered ? a : b, ordered ? b : a);
            state.construction.restoreConnection(entry.get("ID").asLong(), first, second, a, b, entry.get("MaximumForce").asDouble());
        }
    }

    private static void validateAnchors(Map<Endpoints, List<Anchors>> layouts, Endpoints pair, Vec3 first, Vec3 second) {
        List<Anchors> previous = layouts.get(pair);
        if (previous == null) {
            previous = new ArrayList<>();
            layouts.put(pair, previous);
        }
        for (Anchors anchor : previous) {
            double a = VectorMath.distance(first, anchor.first);
            double b = VectorMath.distance(second, anchor.second);
            if (a < 1e-9 && b < 1e-9)
                throw new IllegalArgumentException("Duplicate saved point connection");
            if (!Double.isFinite(a) || !Double.isFinite(b) || Math.abs(a - b) > 1e-6)
                throw new IllegalArgumentException("Inconsistent saved attachment spacing");
        }
        previous.add(new Anchors(first, second));
    }

    private record Endpoints(ID first, ID second) { }
    private record Anchors(Vec3 first, Vec3 second) { }

    private static Component restoreComponent(GameState state, ID parent, DataNode data) {
        long id = data.get("ID").asLong();
        Geometry geometry = data.get("Geometry").asObject(Geometry.class);
        double mass = data.get("Mass").asDouble();
        PointConnection.requirePositiveFinite(mass, "mass");
        Vec3 center = vector(data, "Center");
        InertiaTensor inertia = data.get("Inertia").asObject(InertiaTensor.class);
        Component body = switch (data.get("Kind").asEnum(Kind.class)) {
            case BASIC -> new BasicComponent(state.identification, geometry, mass, center, inertia, id);
            case PHYSICAL -> new PhysicalComponent(state.identification, geometry, mass, center, inertia, id);
            case THRUSTER -> new ForceComponent(state.identification, geometry, mass, center, inertia, vector(data, "ApplicationPoint"), vector(data, "Direction"), data.get("MaximumThrust").asDouble(), id);
        };
        body.setPosition(vector(data, "Position"));
        body.setOrientation(data.get("Orientation").asObject(Quaternion.class));
        body.setVelocity(vector(data, "Velocity"));
        body.setAcceleration(vector(data, "Acceleration"));
        body.setAngularVelocity(vector(data, "AngularVelocity"));
        body.setAngularAcceleration(vector(data, "AngularAcceleration"));
        if (body instanceof PhysicalComponent physical) {
            physical.setFrictionCoefficient(data.get("Friction").asDouble());
            physical.setRestitutionCoefficient(data.get("Restitution").asDouble());
            if (data.children().containsKey("MassGeometry")) {
                physical.setMassGeometry(data.get("MassGeometry").asObject(Geometry.class));
                physical.setCenterOfMassForLoad(center);
                physical.setInertiaTensor(inertia);
            }
        }
        if (data.children().containsKey("Channel")) {
            if (!(body instanceof ForceComponent force))
                throw new IllegalArgumentException("Only a thruster can have a control channel");
            long polarity = data.get("Polarity").asLong();
            if (polarity != -1 && polarity != 1)
                throw new IllegalArgumentException("Invalid saved throttle polarity");
            force.setBinding(new ThrottleBinding(data.get("Channel").asEnum(ThrottleBinding.Channel.class), (int) polarity));
        }
        state.construction.registerComponent(body, parent);
        if (data.get("Physics").asBoolean())
            state.construction.registerForPhysics(body);
        if (data.get("Collision").asBoolean())
            state.construction.registerForCollision(body);
        return body;
    }

    private static Vec3 vector(DataNode data, String name) { return data.get(name).asObject(Vec3.class); }

    private enum Kind { BASIC, PHYSICAL, THRUSTER }
}
