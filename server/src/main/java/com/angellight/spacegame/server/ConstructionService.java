package com.angellight.spacegame.server;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.angellight.spacegame.GameState;
import com.angellight.spacegame.ID;
import com.angellight.spacegame.construction.Component;
import com.angellight.spacegame.construction.Connection;
import com.angellight.spacegame.construction.ForceComponent;
import com.angellight.spacegame.construction.PhysicalComponent;
import com.angellight.spacegame.geometry.Geometry;
import com.angellight.spacegame.math.Quaternion;
import com.angellight.spacegame.math.Vec3;
import com.angellight.spacegame.math.VectorMath;
import com.angellight.spacegame.network.ConstructionRequest;
import com.angellight.spacegame.network.ConstructionResult;
import com.angellight.spacegame.network.ConstructionSession;
import com.angellight.spacegame.physics.Constants;
import com.angellight.spacegame.physics.ImmutableReferenceFrame;
import com.angellight.spacegame.physics.JoltPlacement;
import com.angellight.spacegame.physics.ReferenceFrameTransform;
import com.angellight.spacegame.snapshot.SnapshotVector;
import com.angellight.spacegame.world.CelestialBody;

/** Validates sandbox edits and owns transient per-connection construction permissions. */
final class ConstructionService {
    private static final double ANCHOR_MARGIN = 0.003;
    private static final double DUPLICATE_DISTANCE = 1e-6;
    private static final double MAX_THRUST = 10_000_000;
    private final Map<Long, Peer> peers = new HashMap<>();
    private final Map<ID, Long> owners = new HashMap<>();
    private GameState state;
    private long generation;
    private boolean claimRestored;
    private int siteIndex;

    ConstructionService(GameState state) { install(state); }

    void install(GameState replacement) {
        state = replacement;
        generation++;
        peers.clear();
        owners.clear();
        claimRestored = true;
        siteIndex = 0;
    }

    ConstructionSession join(long id, long firstUpdate) {
        if (claimRestored) {
            for (Component component : state.construction.getComponents())
                owners.put(component.getID(), id);
            claimRestored = false;
        }
        CelestialBody planet = null;
        for (CelestialBody body : state.universe.bodies) {
            if (body.getKind() == CelestialBody.Kind.PLANET) {
                planet = body;
                break;
            }
        }
        double angle = siteIndex++ * 2.399963229728653;
        SnapshotVector position = SnapshotVector.ZERO;
        long frame = -1;
        if (planet != null) {
            double radius = 1.5 * planet.getRadius();
            frame = planet.getID().getValue();
            position = new SnapshotVector(radius * Math.cos(angle), radius * Math.sin(angle), 0);
        }
        ConstructionSession session = new ConstructionSession(generation, id, firstUpdate, state.universe.getID().getValue(), frame, position);
        peers.put(id, new Peer(session));
        return session;
    }

    long ownerOf(ID component) { return owners.getOrDefault(component, -1L); }

    void close() {
        for (long id : List.copyOf(peers.keySet()))
            disconnect(id);
        owners.clear();
    }

    void disconnect(long id) {
        peers.remove(id);
        for (var entry : owners.entrySet()) {
            if (entry.getValue() == id && state.construction.getComponent(entry.getKey()) instanceof ForceComponent thruster)
                thruster.setThrottle(0);
        }
    }

    ConstructionResult apply(long player, ConstructionRequest request) {
        Peer peer = peers.get(player);
        if (peer == null || request.generation() != generation || request.sequence() <= peer.sequence) {
            return result(request, false, -1, "Stale construction request");
        }
        peer.sequence = request.sequence();
        try {
            ConstructionRequest.Edit edit = request.edit();
            if (edit instanceof ConstructionRequest.Place place)
                return result(request, true, create(player, peer, place), "Component placed");
            if (edit instanceof ConstructionRequest.Move move)
                relocate(player, move);
            else if (edit instanceof ConstructionRequest.Remove remove)
                remove(player, remove.component());
            else if (edit instanceof ConstructionRequest.Attach attach)
                attach(player, attach);
            else if (edit instanceof ConstructionRequest.Detach detach)
                detach(player, detach);
            else if (edit instanceof ConstructionRequest.Configure configure)
                configure(player, configure);
            else if (edit instanceof ConstructionRequest.Throttle throttle)
                throttle(player, throttle);
            return result(request, true, -1, "Construction updated");
        } catch (IllegalArgumentException invalid) {
            return result(request, false, -1, invalid.getMessage());
        }
    }

    private ConstructionResult result(ConstructionRequest request, boolean accepted, long entity, String message) {
        return new ConstructionResult(request.generation(), request.sequence(), accepted, entity, message);
    }

    private long create(long player, Peer peer, ConstructionRequest.Place request) {
        if (request.preset() == null)
            throw new IllegalArgumentException("Choose a component definition");
        ImmutableReferenceFrame parent = frame(player, request.frame());
        Vec3 position = coordinates(request.position());
        Quaternion rotation = orientation(request.rotation());
        Vec3 orbitalVelocity = null;
        if (request.orbit()) {
            if (peer.session.orbitFrame() != request.frame() || !(parent instanceof CelestialBody planet))
                throw new IllegalArgumentException("This frame has no assigned orbit site");
            Vec3 site = peer.session.orbitPosition().vector();
            VectorMath.add(position, site, position);
            orbitalVelocity = orbitalVelocity(planet, position);
        }
        JoltPlacement.requireClear(state, parent, position, rotation, request.preset().geometry(), null);
        PhysicalComponent body = request.preset().create(state.construction, parent.getID());
        body.setPosition(position);
        body.setOrientation(rotation);
        if (orbitalVelocity != null)
            body.setVelocity(orbitalVelocity);
        state.construction.registerForPhysics(body);
        state.construction.registerForCollision(body);
        owners.put(body.getID(), player);
        return body.getID().getValue();
    }

    private Vec3 orbitalVelocity(CelestialBody planet, Vec3 position) {
        Vec3 radial = VectorMath.subtract(position, planet.getCenterOfMass());
        double radius = radial.length();
        if (!(radius > planet.getRadius()))
            throw new IllegalArgumentException("Orbit site must remain above the surface");
        Vec3 tangent = VectorMath.cross(new Vec3(0, 0, 1), radial);
        if (tangent.length() < radius * 1e-8)
            tangent = VectorMath.cross(new Vec3(0, 1, 0), radial);
        var spin = ReferenceFrameTransform.resolveKinematic(planet, state.universe, state.identities).getAngularVelocity();
        Quaternion axes = ReferenceFrameTransform.transformOrientation(planet, state.universe, new Quaternion(), state.identities);
        Vec3 surfaceVelocity = VectorMath.cross(axes.inverseRotate(spin), radial);
        return VectorMath.subtract(VectorMath.scale(VectorMath.normalize(tangent), Math.sqrt(Constants.GravitationalConstant * planet.getGravitationalMass() / radius)), surfaceVelocity);
    }

    private void relocate(long player, ConstructionRequest.Move request) {
        PhysicalComponent body = owned(player, request.component());
        if (!attached(body.getID()).isEmpty())
            throw new IllegalArgumentException("Disconnect the component before moving it");
        if (!body.getChildIDs().isEmpty())
            throw new IllegalArgumentException("Move requires a component without child reference frames");
        var parent = frame(player, request.frame());
        if (parent == body)
            throw new IllegalArgumentException("Choose a different reference frame");
        Vec3 position = coordinates(request.position());
        Quaternion rotation = orientation(request.rotation());
        JoltPlacement.requireClear(state, parent, position, rotation, body.getGeometry(), body);
        body.changeParentID(parent.getID(), state.identities);
        // Compensate for moving the origin through a rotating parent while preserving its inertial derivatives.
        var carrier = ReferenceFrameTransform.resolveKinematic(parent, state.universe, state.identities);
        Quaternion carrierAxes = new Quaternion();
        carrier.getRotation(carrierAxes);
        Vec3 omega = carrierAxes.inverseRotate(carrier.getAngularVelocity());
        Vec3 alpha = carrierAxes.inverseRotate(carrier.getAngularAcceleration());
        Vec3 delta = VectorMath.subtract(position, body.getPosition());
        Vec3 carrierVelocityChange = VectorMath.cross(omega, delta);
        Vec3 velocityChange = VectorMath.scale(carrierVelocityChange, -1);
        Vec3 carrierAccelerationChange = VectorMath.add(VectorMath.cross(alpha, delta), VectorMath.cross(omega, carrierVelocityChange));
        carrierAccelerationChange = VectorMath.add(carrierAccelerationChange, VectorMath.scale(VectorMath.cross(omega, velocityChange), 2));
        body.setVelocity(VectorMath.add(body.getVelocity(), velocityChange));
        body.setAcceleration(VectorMath.subtract(body.getAcceleration(), carrierAccelerationChange));
        body.setPosition(position);
        body.setOrientation(rotation);
    }

    private void remove(long player, long id) {
        PhysicalComponent body = owned(player, id);
        List<Component> children = new ArrayList<>();
        for (ID child : body.getChildIDs())
            children.add(owned(player, child.getValue()));
        for (Component child : children)
            child.changeParentID(body.getParentID(), state.identities);
        state.construction.removeComponent(body.getID());
        owners.remove(body.getID());
    }

    private void attach(long player, ConstructionRequest.Attach request) {
        PhysicalComponent first = owned(player, request.first());
        PhysicalComponent second = owned(player, request.second());
        if (first == second)
            throw new IllegalArgumentException("Select two different components");
        if (!state.physics.contains(first) || !state.physics.contains(second))
            throw new IllegalArgumentException("Both components must participate in physics");
        if (request.joint() == null)
            throw new IllegalArgumentException("Choose a connection type");
        Vec3 point = coordinates(request.point());
        Vec3 normal = VectorMath.normalize(coordinates(request.normal()));
        if (normal.length() == 0)
            throw new IllegalArgumentException("Attachment plane needs a normal");
        Vec3 basis = Math.abs(normal.z) < 0.8 ? new Vec3(0, 0, 1) : new Vec3(0, 1, 0);
        Vec3 u = VectorMath.normalize(VectorMath.cross(normal, basis));
        Vec3 v = VectorMath.cross(normal, u);
        int count = request.joint().ordinal() + 1;
        double spacing = Math.min(0.03, Math.min(first.getGeometry().boundingRadius(), second.getGeometry().boundingRadius()) * 0.08);
        var toSecond = ReferenceFrameTransform.resolveSpatial(first, second, state.identities);
        List<Connection> existing = between(first.getID(), second.getID());
        Vec3[] points = new Vec3[count];
        Vec3[] matching = new Vec3[count];
        for (int index = 0; index < count; index++) {
            points[index] = index == 0 ? point : VectorMath.add(point, VectorMath.scale(index == 1 ? u : v, spacing));
            matching[index] = new Vec3(0, 0, 0);
            toSecond.transformPosition(points[index], matching[index]);
            if (!near(first.getGeometry(), points[index]) || !near(second.getGeometry(), matching[index]))
                throw new IllegalArgumentException("Pick a shared contact patch within both component shapes");
            for (Connection link : existing) {
                Vec3 anchor = first.getID().equals(link.getFirstComponentID()) ? link.getFirstAttachmentPoint() : link.getSecondAttachmentPoint();
                if (VectorMath.distance(anchor, points[index]) < DUPLICATE_DISTANCE)
                    throw new IllegalArgumentException("An attachment already exists at that point");
            }
            Vec3 roundTrip = ReferenceFrameTransform.transformPosition(second, first, matching[index], state.identities);
            if (VectorMath.distance(roundTrip, points[index]) > Connection.ACTIVATION_TOLERANCE_METERS)
                throw new IllegalArgumentException("Attachment precision is insufficient in these frames");
        }
        // All validation precedes registration. Roll back the group if a registration still fails.
        List<ID> created = new ArrayList<>();
        try {
            for (int i = 0; i < count; i++)
                created.add(state.construction.createConnection(first.getID(), second.getID(), points[i], matching[i], Double.MAX_VALUE).getID());
        } catch (IllegalArgumentException invalid) {
            for (ID id : created)
                state.construction.removeConnection(id);
            throw invalid;
        }
    }

    private static boolean near(Geometry shape, Vec3 point) {
        if (shape.contains(point))
            return true;
        for (int x = -1; x <= 1; x++) for (int y = -1; y <= 1; y++) for (int z = -1; z <= 1; z++) {
            if (shape.contains(new Vec3(point.x + x * ANCHOR_MARGIN, point.y + y * ANCHOR_MARGIN, point.z + z * ANCHOR_MARGIN)))
                return true;
        }
        return false;
    }

    private void detach(long player, ConstructionRequest.Detach request) {
        PhysicalComponent first = owned(player, request.first());
        PhysicalComponent second = owned(player, request.second());
        List<Connection> links = between(first.getID(), second.getID());
        boolean removed = false;
        for (Connection link : links) {
            if (request.point() == -1 || link.getID().getValue() == request.point()) {
                state.construction.removeConnection(link.getID());
                removed = true;
            }
        }
        if (!removed)
            throw new IllegalArgumentException("No matching connection");
    }

    private void configure(long player, ConstructionRequest.Configure request) {
        if (!(owned(player, request.component()) instanceof ForceComponent force))
            throw new IllegalArgumentException("Select a thruster");
        Vec3 direction = coordinates(request.direction());
        if (direction.length() == 0 || !Double.isFinite(request.maximumForce()) || request.maximumForce() < 0 || request.maximumForce() > MAX_THRUST) {
            throw new IllegalArgumentException("Enter a nonzero direction and thrust between 0 and 10,000,000 N");
        }
        force.setDirection(direction);
        force.setMaximumForce(request.maximumForce());
        force.setBinding(request.binding());
    }

    private void throttle(long player, ConstructionRequest.Throttle request) {
        double value = request.value();
        if (!Double.isFinite(value) || Math.abs(value) > 1)
            throw new IllegalArgumentException("Throttle must be in [-1, 1]");
        if (request.channel() == null) {
            if (!(owned(player, request.component()) instanceof ForceComponent force))
                throw new IllegalArgumentException("Select a thruster");
            force.setThrottle(value);
            return;
        }
        for (var entry : owners.entrySet()) {
            if (entry.getValue() != player || !(state.construction.getComponent(entry.getKey()) instanceof ForceComponent force))
                continue;
            var binding = force.getBinding();
            if (binding != null && binding.channel() == request.channel())
                force.setThrottle(value * binding.polarity());
        }
    }

    private List<Connection> attached(ID component) {
        List<Connection> links = new ArrayList<>();
        for (Connection link : state.construction.getConnections()) {
            if (component.equals(link.getFirstComponentID()) || component.equals(link.getSecondComponentID()))
                links.add(link);
        }
        return links;
    }

    private List<Connection> between(ID a, ID b) {
        List<Connection> matches = new ArrayList<>();
        for (Connection link : attached(a)) {
            if (b.equals(link.getFirstComponentID()) || b.equals(link.getSecondComponentID()))
                matches.add(link);
        }
        return matches;
    }

    private PhysicalComponent owned(long player, long id) {
        ID identity = new ID(id);
        if (!(state.construction.getComponent(identity) instanceof PhysicalComponent component))
            throw new IllegalArgumentException("Unknown physical component #" + id);
        if (ownerOf(identity) != player)
            throw new IllegalArgumentException("Component #" + id + " belongs to another session");
        return component;
    }

    private ImmutableReferenceFrame frame(long player, long id) {
        var frame = state.identities.get(new ID(id), ImmutableReferenceFrame.class);
        if (frame == null)
            throw new IllegalArgumentException("Unknown placement reference frame #" + id);
        if (frame instanceof Component && ownerOf(frame.getID()) != player)
            throw new IllegalArgumentException("Choose a public celestial frame or one of your components");
        return frame;
    }

    private static Vec3 coordinates(SnapshotVector value) {
        if (value == null || !value.isFinite())
            throw new IllegalArgumentException("Coordinates must be finite");
        return value.vector();
    }

    private static Quaternion orientation(com.angellight.spacegame.snapshot.SnapshotRotation value) {
        if (value == null)
            throw new IllegalArgumentException("Orientation is required");
        return value.quaternion();
    }

    private static final class Peer {
        private final ConstructionSession session;
        private long sequence;

        private Peer(ConstructionSession session) { this.session = session; }
    }
}
