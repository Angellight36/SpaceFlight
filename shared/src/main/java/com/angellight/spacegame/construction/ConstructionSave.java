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
import com.angellight.spacegame.physics.ImmutableReferenceFrame;
import com.angellight.spacegame.physics.PhysicalBody;
import com.angellight.spacegame.serialization.DataNode;
import com.angellight.spacegame.serialization.SerializationBuffer;

/** Reads and writes construction domain state at an authoritative save boundary. */
public final class ConstructionSave {
    private ConstructionSave() { }

    public static SerializationBuffer write(GameState state) {
        SerializationBuffer data = new SerializationBuffer();
        SerializationBuffer bodies = new SerializationBuffer();
        int index = 0;
        for (Component component : state.construction.getComponents()) bodies.put("Entry" + index++, writeComponent(state, component));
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
            if (physical.getMassGeometry() != null) data.put("MassGeometry", GeometryCodec.INSTANCE.serialize(physical.getMassGeometry()));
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
        Map<ID, List<DataNode>> children = new HashMap<>();
        Set<ID> ids = new HashSet<>();
        ArrayDeque<ID> parents = new ArrayDeque<>();
        parents.add(state.universe.getID());
        for (var body : state.universe.bodies) parents.add(body.getID());
        for (DataNode entry : data.get("Components").entries()) {
            ID id = new ID(state.identification.requireIssued(entry.get("ID").asLong()));
            if (!ids.add(id) || state.identities.get(id) != null) throw new IllegalArgumentException("Duplicate component ID " + id);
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
            if (siblings == null) continue;
            for (DataNode entry : siblings) parents.add(restoreComponent(state, parent, entry).getID());
        }
        if (!children.isEmpty()) throw new IllegalArgumentException("Construction has missing or cyclic frame parents");
        for (DataNode entry : data.get("Connections").entries()) {
            state.construction.restoreConnection(entry.get("ID").asLong(), new ID(entry.get("First").asLong()), new ID(entry.get("Second").asLong()), vector(entry, "FirstPoint"), vector(entry, "SecondPoint"), entry.get("MaximumForce").asDouble());
        }
    }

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
            if (!(body instanceof ForceComponent force)) throw new IllegalArgumentException("Only a thruster can have a control channel");
            force.setBinding(new ThrottleBinding(data.get("Channel").asEnum(ThrottleBinding.Channel.class), Math.toIntExact(data.get("Polarity").asLong())));
        }
        state.construction.registerComponent(body, parent);
        if (data.get("Physics").asBoolean()) state.construction.registerForPhysics(body);
        if (data.get("Collision").asBoolean()) state.construction.registerForCollision(body);
        return body;
    }

    private static Vec3 vector(DataNode data, String name) { return data.get(name).asObject(Vec3.class); }

    private enum Kind { BASIC, PHYSICAL, THRUSTER }
}
