package com.angellight.spacegame.construction;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import com.angellight.spacegame.ID;
import com.angellight.spacegame.IDGenerator;
import com.angellight.spacegame.IdentityRegistry;
import com.angellight.spacegame.Registry;
import com.angellight.spacegame.geometry.Geometry;
import com.angellight.spacegame.math.Vec2;
import com.angellight.spacegame.physics.ImmutableReferenceFrame;
import com.angellight.spacegame.physics.ReferenceFrameTransform;

/** Owns component and connection registration without assigning construction or physics behavior. */
public final class ConstructionRegistry {
    private final IDGenerator identification;
    private final IdentityRegistry identities;
    private final ImmutableReferenceFrame rootFrame;
    private final Registry<Component> components = new Registry<>(Component.class);
    private final Registry<Connection> connections = new Registry<>(Connection.class);
    private final Set<ID> retiredIDs = new HashSet<>();

    public ConstructionRegistry(IDGenerator identification, IdentityRegistry identities, ImmutableReferenceFrame rootFrame) {
        this.identification = Objects.requireNonNull(identification, "identification");
        this.identities = Objects.requireNonNull(identities, "identities");
        this.rootFrame = Objects.requireNonNull(rootFrame, "rootFrame");
        if (identities.get(rootFrame.getID()) != rootFrame) {
            throw new IllegalArgumentException("Construction root frame must be registered in the identity registry");
        }
    }

    /** Creates and registers a component in the simulation root frame. */
    public BasicComponent createComponent(Geometry geometry, double mass, Vec2 centerOfMass, double momentOfInertia) {
        BasicComponent component = new BasicComponent(identification, rootFrame.getID(), geometry, mass, centerOfMass, momentOfInertia);
        registerComponent(component);
        return component;
    }

    /** Validates frame, mass and identity state before using the object's standard spawn path. */
    public Component registerComponent(Component component) {
        Objects.requireNonNull(component, "component");
        ID componentID = Objects.requireNonNull(component.getID(), "component.id");
        if (retiredIDs.contains(componentID)) {
            throw new IllegalArgumentException("Retired construction ID cannot be reused: " + componentID);
        }
        identification.requireIssued(componentID.getValue());
        components.requireCompatible(component);
        identities.requireAvailable(component);
        validateComponent(component);
        component.spawn(components);
        identities.register(component);
        return component;
    }

    /** Creates a separate point connection after checking both registered endpoints. */
    public PointConnection createConnection(ID firstComponentID, ID secondComponentID, Vec2 firstAttachmentPoint, Vec2 secondAttachmentPoint, double maximumForce, double stiffness) {
        validateConnectionDefinition(firstComponentID, secondComponentID, firstAttachmentPoint, secondAttachmentPoint, maximumForce, stiffness);
        PointConnection connection = new PointConnection(identification, firstComponentID, secondComponentID, firstAttachmentPoint, secondAttachmentPoint, maximumForce, stiffness);
        registerConnection(connection);
        return connection;
    }

    /** Validates endpoint membership and physical properties before registering a connection. */
    public Connection registerConnection(Connection connection) {
        Objects.requireNonNull(connection, "connection");
        ID connectionID = Objects.requireNonNull(connection.getID(), "connection.id");
        if (retiredIDs.contains(connectionID)) {
            throw new IllegalArgumentException("Retired construction ID cannot be reused: " + connectionID);
        }
        identification.requireIssued(connectionID.getValue());
        connections.requireCompatible(connection);
        identities.requireAvailable(connection);
        validateConnectionDefinition(connection.getFirstComponentID(), connection.getSecondComponentID(), connection.getFirstAttachmentPoint(), connection.getSecondAttachmentPoint(), connection.getMaximumForce(), connection.getStiffness());
        connection.spawn(connections);
        identities.register(connection);
        return connection;
    }

    /** Returns the currently registered component for an ID, or {@code null}. */
    public Component getComponent(ID id) {
        if (id == null) {
            return null;
        }
        Component component = identities.get(id, Component.class);
        return component != null && components.contains(component) ? component : null;
    }

    /** Returns the currently registered connection for an ID, or {@code null}. */
    public Connection getConnection(ID id) {
        if (id == null) {
            return null;
        }
        Connection connection = identities.get(id, Connection.class);
        return connection != null && connections.contains(connection) ? connection : null;
    }

    /** Removes one connection and retires its ID without affecting other connections. */
    public boolean removeConnection(ID id) {
        Connection connection = getConnection(id);
        if (connection == null) {
            return false;
        }
        connections.remove(connection);
        identities.remove(connection);
        retiredIDs.add(connection.getID());
        return true;
    }

    /** Removes a component and each attached connection, rejecting removal while it parents another component. */
    public boolean removeComponent(ID id) {
        Component component = getComponent(id);
        if (component == null) {
            return false;
        }
        for (Component candidate : components) {
            if (candidate != component && id.equals(candidate.getParentID())) {
                throw new IllegalStateException("Reparent child components before removing their reference frame");
            }
        }
        List<Connection> attached = new ArrayList<>();
        for (Connection connection : connections) {
            if (id.equals(connection.getFirstComponentID()) || id.equals(connection.getSecondComponentID())) {
                attached.add(connection);
            }
        }
        for (Connection connection : attached) {
            removeConnection(connection.getID());
        }
        components.remove(component);
        identities.remove(component);
        retiredIDs.add(component.getID());
        return true;
    }

    /** {@return a read-only iteration view of registered components} */
    public Iterable<Component> getComponents() {
        return components;
    }

    /** {@return a read-only iteration view of registered connections} */
    public Iterable<Connection> getConnections() {
        return connections;
    }

    public int componentCount() {
        return components.size();
    }

    public int connectionCount() {
        return connections.size();
    }

    private void validateComponent(Component component) {
        Objects.requireNonNull(component.getGeometry(), "component.geometry");
        requirePositiveFinite(component.getMass(), "component.mass");
        requirePositiveFinite(component.getMomentOfInertia(), "component.momentOfInertia");
        PointConnection.copyFinite(component.getCenterOfMass(), "component.centerOfMass");
        ID parentID = component.getParentID();
        if (parentID == null) {
            throw new IllegalArgumentException("Construction components must have a registered reference-frame parent");
        }
        ImmutableReferenceFrame parent = identities.require(parentID, ImmutableReferenceFrame.class);
        List<ImmutableReferenceFrame> path = ReferenceFrameTransform.pathToRoot(parent, identities);
        ID resolvedRootID = path.get(path.size() - 1).getID();
        if (!rootFrame.getID().equals(resolvedRootID)) {
            throw new IllegalArgumentException("Construction component parent must belong to this simulation root");
        }
    }

    private void validateConnectionDefinition(ID firstComponentID, ID secondComponentID, Vec2 firstAttachmentPoint, Vec2 secondAttachmentPoint, double maximumForce, double stiffness) {
        PointConnection.requireEndpoints(firstComponentID, secondComponentID);
        if (getComponent(firstComponentID) == null || getComponent(secondComponentID) == null) {
            throw new IllegalArgumentException("Both connection endpoints must be registered components");
        }
        PointConnection.copyFinite(firstAttachmentPoint, "firstAttachmentPoint");
        PointConnection.copyFinite(secondAttachmentPoint, "secondAttachmentPoint");
        requirePositiveFinite(maximumForce, "maximumForce");
        requirePositiveFinite(stiffness, "stiffness");
    }

    private static void requirePositiveFinite(double value, String property) {
        if (!Double.isFinite(value) || value <= 0) {
            throw new IllegalArgumentException(property + " must be positive and finite");
        }
    }
}
