package com.angellight.spacegame.construction;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import com.angellight.spacegame.ID;
import com.angellight.spacegame.IDGenerator;
import com.angellight.spacegame.IdentityRegistry;
import com.angellight.spacegame.Registry;
import com.angellight.spacegame.collision.Collidable;
import com.angellight.spacegame.collision.Collider;
import com.angellight.spacegame.geometry.Geometry;
import com.angellight.spacegame.math.Vec3;
import com.angellight.spacegame.math.InertiaTensor;
import com.angellight.spacegame.physics.AbstractPhysicalBody;
import com.angellight.spacegame.physics.ImmutableReferenceFrame;
import com.angellight.spacegame.physics.PhysicalBody;
import com.angellight.spacegame.physics.ReferenceFrameTransform;

/** Owns construction creation and lifecycle across component, connection, physics and identity registries. */
public final class ConstructionRegistry {
    private final IDGenerator identification;
    private final IdentityRegistry identities;
    private final ImmutableReferenceFrame rootFrame;
    private final Registry<Component> components = new Registry<>(Component.class);
    private final Registry<Connection> connections = new Registry<>(Connection.class);
    private final Registry<PhysicalBody> physicalBodies;
    private final Registry<Collidable> collidables;

    public ConstructionRegistry(IDGenerator identification, IdentityRegistry identities, ImmutableReferenceFrame rootFrame, Registry<PhysicalBody> physicalBodies, Registry<Collidable> collidables) {
        this.identification = Objects.requireNonNull(identification, "identification");
        this.identities = Objects.requireNonNull(identities, "identities");
        this.rootFrame = Objects.requireNonNull(rootFrame, "rootFrame");
        this.physicalBodies = Objects.requireNonNull(physicalBodies, "physicalBodies");
        this.collidables = Objects.requireNonNull(collidables, "collidables");
        if (identities.get(rootFrame.getID()) != rootFrame) {
            throw new IllegalArgumentException("Construction root frame must be registered in the identity registry");
        }
    }

    /** Creates a nonphysical construction component in the simulation root frame. */
    public BasicComponent createComponent(Geometry geometry, double mass, Vec3 centerOfMass, InertiaTensor momentOfInertia) {
        return createComponent(rootFrame.getID(), geometry, mass, centerOfMass, momentOfInertia);
    }

    /** Creates a nonphysical component in the supplied registered reference frame. */
    public BasicComponent createComponent(ID parentID, Geometry geometry, double mass, Vec3 centerOfMass, InertiaTensor momentOfInertia) {
        validateComponentDefinition(parentID, geometry, mass, centerOfMass, momentOfInertia);
        return registerComponent(new BasicComponent(identification, geometry, mass, centerOfMass, momentOfInertia), parentID);
    }

    /** Creates a physical-capable component in the simulation root frame without enrolling it in physics. */
    public PhysicalComponent createPhysicalComponent(Geometry geometry, double mass, Vec3 centerOfMass, InertiaTensor momentOfInertia) {
        return createPhysicalComponent(rootFrame.getID(), geometry, mass, centerOfMass, momentOfInertia);
    }

    /** Creates a physical-capable component in the supplied frame; call {@link #registerForPhysics(Component)} to integrate it. */
    public PhysicalComponent createPhysicalComponent(ID parentID, Geometry geometry, double mass, Vec3 centerOfMass, InertiaTensor momentOfInertia) {
        validateComponentDefinition(parentID, geometry, mass, centerOfMass, momentOfInertia);
        PhysicalComponent component = new PhysicalComponent(identification, geometry, mass, centerOfMass, momentOfInertia);
        return registerComponent(component, parentID);
    }

    /** Creates a force-producing component in the supplied frame. Physics and collision enrollment remain explicit. */
    public ForceComponent createForceComponent(ID parentID, Geometry geometry, double mass, Vec3 centerOfMass, InertiaTensor momentOfInertia, Vec3 applicationPoint, Vec3 direction, double maximumForce) {
        validateComponentDefinition(parentID, geometry, mass, centerOfMass, momentOfInertia);
        ForceComponent component = new ForceComponent(identification, geometry, mass, centerOfMass, momentOfInertia, applicationPoint, direction, maximumForce);
        return registerComponent(component, parentID);
    }

    /** Explicitly adds a registered physical component to the integration registry. */
    public boolean registerForPhysics(Component component) {
        Objects.requireNonNull(component, "component");
        if (getComponent(component.getID()) != component) {
            throw new IllegalArgumentException("Register the component before enabling its physics participation");
        }
        if (!(component instanceof PhysicalBody body)) {
            throw new IllegalArgumentException("Only components implementing PhysicalBody can participate in physics");
        }
        physicalBodies.requireCompatible(body);
        if (physicalBodies.contains(body)) {
            return false;
        }
        validateConnectionsActivatedBy(body);
        body.spawn(physicalBodies);
        return true;
    }

    /** Removes only physics participation; construction membership and identity remain active. */
    public boolean unregisterFromPhysics(Component component) {
        Objects.requireNonNull(component, "component");
        if (getComponent(component.getID()) != component || !(component instanceof PhysicalBody body) || !physicalBodies.contains(body)) {
            return false;
        }
        physicalBodies.remove(body);
        return true;
    }

    /** Explicitly enrolls a registered physical component in collision detection. */
    public boolean registerForCollision(Component component) {
        Objects.requireNonNull(component, "component");
        if (getComponent(component.getID()) != component) {
            throw new IllegalArgumentException("Register the component before enabling its collision participation");
        }
        if (!(component instanceof Collidable collidable)) {
            throw new IllegalArgumentException("Only components implementing Collidable can participate in collision detection");
        }
        collidables.requireCompatible(collidable);
        Collider collider = Objects.requireNonNull(collidable.getCollider(), "collider");
        Objects.requireNonNull(collider.getGeometry(), "collider geometry");
        boolean wasRegistered = collidables.contains(collidable);
        collidables.add(collidable);
        return !wasRegistered;
    }

    /** Removes only collision participation; construction and physics membership remain active. */
    public boolean unregisterFromCollision(Component component) {
        Objects.requireNonNull(component, "component");
        if (getComponent(component.getID()) != component || !(component instanceof Collidable collidable) || !collidables.contains(collidable)) {
            return false;
        }
        collidables.remove(collidable);
        return true;
    }

    /** Creates one independently identified point attachment between two registered components. */
    public PointConnection createConnection(ID firstComponentID, ID secondComponentID, Vec3 firstAttachmentPoint, Vec3 secondAttachmentPoint, double maximumForce) {
        validateConnectionDefinition(firstComponentID, secondComponentID, firstAttachmentPoint, secondAttachmentPoint, maximumForce);
        PointConnection connection = new PointConnection(identification, firstComponentID, secondComponentID, firstAttachmentPoint, secondAttachmentPoint, maximumForce);
        connection.spawn(connections);
        identities.register(connection);
        return connection;
    }

    void restoreConnection(long id, ID first, ID second, Vec3 a, Vec3 b, double force) {
        if (getComponent(first) == null || getComponent(second) == null) throw new IllegalArgumentException("Missing saved connection endpoint");
        PointConnection link = new PointConnection(identification, first, second, a, b, force, id);
        identities.requireAvailable(link);
        identities.register(link);
        link.spawn(connections);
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

    /** Removes one connection without affecting other connections between the same components. */
    public boolean removeConnection(ID id) {
        Connection connection = getConnection(id);
        if (connection == null) {
            return false;
        }
        connections.remove(connection);
        identities.remove(connection);
        return true;
    }

    /** Removes attached connections and all registrations after confirming no frame depends on this component. */
    public boolean removeComponent(ID id) {
        Component component = getComponent(id);
        if (component == null) {
            return false;
        }
        if (!component.getChildIDs().isEmpty()) {
            throw new IllegalStateException("Reparent child frames before removing their reference frame");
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
        if (component instanceof PhysicalBody body) {
            physicalBodies.remove(body);
        }
        if (component instanceof Collidable collidable) {
            collidables.remove(collidable);
        }
        components.remove(component);
        identities.remove(component);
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

    /** {@return the revision of the immutable point-connection membership} */
    public long getConnectionRevision() {
        return connections.getRevision();
    }

    <T extends Component> T registerComponent(T component, ID parentID) {
        identification.requireIssued(component.getID().getValue());
        components.requireCompatible(component);
        identities.requireAvailable(component);
        identities.register(component);
        component.setParentIDRaw(parentID, identities);
        if (component instanceof AbstractPhysicalBody body) {
            body.bindIdentityRegistry(identities);
        }
        component.spawn(components);
        return component;
    }

    private void validateComponentDefinition(ID parentID, Geometry geometry, double mass, Vec3 centerOfMass, InertiaTensor momentOfInertia) {
        Objects.requireNonNull(geometry, "geometry");
        requirePositiveFinite(mass, "mass");
        PointConnection.copyFinite(centerOfMass, "centerOfMass");
        Objects.requireNonNull(momentOfInertia, "inertia");
        if (parentID == null) {
            throw new IllegalArgumentException("Construction components must have a registered reference-frame parent");
        }
        ImmutableReferenceFrame parent = identities.require(parentID, ImmutableReferenceFrame.class);
        if (ReferenceFrameTransform.rootOf(parent, identities) != rootFrame) {
            throw new IllegalArgumentException("Construction component parent must belong to this simulation root");
        }
    }

    private void validateConnectionDefinition(ID firstComponentID, ID secondComponentID, Vec3 firstAttachmentPoint, Vec3 secondAttachmentPoint, double maximumForce) {
        PointConnection.requireEndpoints(firstComponentID, secondComponentID);
        Component firstComponent = getComponent(firstComponentID);
        Component secondComponent = getComponent(secondComponentID);
        if (firstComponent == null || secondComponent == null) {
            throw new IllegalArgumentException("Both connection endpoints must be registered components");
        }
        Vec3 firstPoint = PointConnection.copyFinite(firstAttachmentPoint, "firstAttachmentPoint");
        Vec3 secondPoint = PointConnection.copyFinite(secondAttachmentPoint, "secondAttachmentPoint");
        requirePositiveFinite(maximumForce, "maximumForce");
        if (firstComponent instanceof PhysicalBody firstBody && secondComponent instanceof PhysicalBody secondBody
                && physicalBodies.contains(firstBody) && physicalBodies.contains(secondBody)) {
            requireCoincidentAttachmentPoints(firstBody, firstPoint, secondBody, secondPoint);
        }
    }

    private void validateConnectionsActivatedBy(PhysicalBody component) {
        for (Connection connection : connections) {
            boolean isFirst = component.getID().equals(connection.getFirstComponentID());
            boolean isSecond = component.getID().equals(connection.getSecondComponentID());
            if (!isFirst && !isSecond) {
                continue;
            }
            ID otherComponentID = isFirst ? connection.getSecondComponentID() : connection.getFirstComponentID();
            Component otherComponent = getComponent(otherComponentID);
            if (!(otherComponent instanceof PhysicalBody otherBody) || !physicalBodies.contains(otherBody)) {
                continue;
            }
            Vec3 componentPoint = isFirst ? connection.getFirstAttachmentPoint() : connection.getSecondAttachmentPoint();
            Vec3 otherPoint = isFirst ? connection.getSecondAttachmentPoint() : connection.getFirstAttachmentPoint();
            requireCoincidentAttachmentPoints(component, componentPoint, otherBody, otherPoint);
        }
    }

    private void requireCoincidentAttachmentPoints(PhysicalBody firstBody, Vec3 firstPoint, PhysicalBody secondBody, Vec3 secondPoint) {
        Vec3 secondInFirst = ReferenceFrameTransform.transformPosition(secondBody, firstBody, secondPoint, identities);
        double separation = com.angellight.spacegame.math.VectorMath.distance(firstPoint, secondInFirst);
        if (!Double.isFinite(separation) || separation > Connection.ACTIVATION_TOLERANCE_METERS) {
            throw new IllegalArgumentException("Physically active connection endpoints must coincide within " + Connection.ACTIVATION_TOLERANCE_METERS + " meters; separation is " + separation + " meters");
        }
    }

    private static void requirePositiveFinite(double value, String property) {
        if (!Double.isFinite(value) || value <= 0) {
            throw new IllegalArgumentException(property + " must be positive and finite");
        }
    }
}
