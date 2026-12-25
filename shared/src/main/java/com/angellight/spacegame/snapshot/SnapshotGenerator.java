package com.angellight.spacegame.snapshot;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.function.ToLongFunction;

import com.angellight.spacegame.ID;
import com.angellight.spacegame.physics.ImmutableReferenceFrame;

import com.angellight.spacegame.GameState;
import com.angellight.spacegame.IdentityRegistry;
import com.angellight.spacegame.Registry;
import com.angellight.spacegame.construction.Component;
import com.angellight.spacegame.construction.ForceComponent;
import com.angellight.spacegame.geometry.Sphere;
import com.angellight.spacegame.geometry.Point;
import com.angellight.spacegame.math.Quaternion;
import com.angellight.spacegame.math.Vec3;
import com.angellight.spacegame.orbit.OrbitalCalculator;
import com.angellight.spacegame.physics.PhysicalBody;
import com.angellight.spacegame.physics.KinematicTransform;
import com.angellight.spacegame.physics.ReferenceFrameTransform;
import com.angellight.spacegame.world.CelestialBody;

/** Captures immutable observations of registered celestial bodies for clients and inspection. */
public final class SnapshotGenerator {
    private final IdentityHashMap<PhysicalBody, EntityIdentity> identities = new IdentityHashMap<>();
    private final IdentityHashMap<PhysicalBody, ForceSampleSnapshot> prepared = new IdentityHashMap<>();
    private final KinematicTransform bodyToRoot = new KinematicTransform();
    private final Vec3 noLocalMotion = new Vec3(0, 0, 0);
    private final Quaternion rotation = new Quaternion();
    private Publication latest = new Publication(Map.of(), List.of());

    private static void addConnection(Map<Long, List<Point>> result, GameState state, com.angellight.spacegame.ID id, Vec3 point) {
        Component component = state.construction.getComponent(id);
        if (component == null) return;
        Vec3 center = component.getCenterOfMass();
        List<Point> points = result.get(id.getValue());
        if (points == null) {
            points = new ArrayList<>();
            result.put(id.getValue(), points);
        }
        points.add(new Point(point.x - center.x, point.y - center.y, point.z - center.z));
    }

    /** Captures prepared force totals before the physics registry consumes them. */
    public void capturePreparedForces(Registry<PhysicalBody> registry, IdentityRegistry frameIdentities, double simulationSeconds) {
        prepared.clear();
        for (PhysicalBody body : registry) {
            ReferenceFrameTransform.resolveKinematicToRoot(body, frameIdentities, bodyToRoot);
            Vec3 center = body.getCenterOfMass();
            Vec3 position = new Vec3(0, 0, 0);
            Vec3 velocity = new Vec3(0, 0, 0);
            bodyToRoot.transformPosition(center, position);
            bodyToRoot.transformVelocity(center, noLocalMotion, velocity);
            Vec3 force = forceInRootAxes(body);
            prepared.put(body, new ForceSampleSnapshot(simulationSeconds, body.getMass(), body.getGravitationalMass(), SnapshotVector.copyOf(position), SnapshotVector.copyOf(velocity), SnapshotVector.copyOf(force), SnapshotVector.copyOf(directionInRootAxes(body, body.getAccumulatedTorque())), SnapshotVector.ZERO));
        }
    }

    /**
     * Publishes the completed outer update; entity, force and reference states share one context.
     *
     * @param state authoritative game state on the simulation thread
     * @param context shared simulation time, environment and update metadata
     */
    public void publish(GameState state, SnapshotContext context) {
        publish(state, context, SnapshotGenerator::unowned);
    }

    private static long unowned(ID id) { return -1; }

    /** Publishes the same world to all peers with ownership information for construction UI. */
    public void publish(GameState state, SnapshotContext context, ToLongFunction<ID> ownerOf) {
        IdentityHashMap<PhysicalBody, CelestialBody> celestial = celestialBodies(state);
        IdentityHashMap<PhysicalBody, PhysicsSnapshot> physics = new IdentityHashMap<>();
        for (PhysicalBody body : state.physics) {
            CelestialBody owner = celestial.get(body);
            long id = body.getID().getValue();
            Component component = state.construction.getComponent(body.getID());
            String kind = owner != null ? owner.getKind().name() : component instanceof ForceComponent ? "FORCE" : component != null ? "COMPONENT" : "BODY";
            EntityIdentity identity = identities.get(body);
            if (identity == null || identity.id() != id) {
                identity = new EntityIdentity(id, kind + " #" + id);
                identities.put(body, identity);
            }
            physics.put(body, capturePhysics(body, owner, state.identities));
        }
        identities.keySet().retainAll(physics.keySet());
        prepared.keySet().retainAll(physics.keySet());

        List<BodyReference> references = new ArrayList<>();
        for (PhysicalBody body : state.physics) {
            CelestialBody owner = celestial.get(body);
            if (owner != null) {
                references.add(new BodyReference(identities.get(body), physics.get(body), owner.getRadius()));
            }
        }

        Map<Long, List<Point>> connections = new HashMap<>();
        Map<Long, List<ConstructionSnapshot.Link>> links = new HashMap<>();
        for (var connection : state.construction.getConnections()) {
            long first = connection.getFirstComponentID().getValue(), second = connection.getSecondComponentID().getValue();
            addLink(links, first, new ConstructionSnapshot.Link(connection.getID().getValue(), second));
            addLink(links, second, new ConstructionSnapshot.Link(connection.getID().getValue(), first));
            addConnection(connections, state, connection.getFirstComponentID(), connection.getFirstAttachmentPoint());
            addConnection(connections, state, connection.getSecondComponentID(), connection.getSecondAttachmentPoint());
        }
        IdentityHashMap<PhysicalBody, EntitySnapshot> byBody = new IdentityHashMap<>();
        for (PhysicalBody body : state.physics) {
            PhysicsSnapshot physical = physics.get(body);
            EntityIdentity identity = identities.get(body);
            Map<Class<? extends SnapshotComponent>, SnapshotComponent> components = new HashMap<>();
            components.put(PhysicsSnapshot.class, physical);
            components.put(FrameSnapshot.class, captureFrame(state, body));
            Component component = state.construction.getComponent(body.getID());
            if (component != null) {
                Vec3 center = component.getCenterOfMass();
                List<VisualSnapshot.Emitter> emitters = List.of();
                ConstructionSnapshot.Thruster propulsion = null;
                if (component instanceof ForceComponent force) {
                    Vec3 point = force.getApplicationPoint();
                    Vec3 direction = force.getDirection();
                    double throttle = force.getThrottle();
                    propulsion = new ConstructionSnapshot.Thruster(SnapshotVector.copyOf(direction), SnapshotVector.copyOf(point), force.getMaximumForce(), throttle, force.getBinding());
                    double sign = throttle < 0 ? -1 : 1;
                    emitters = List.of(new VisualSnapshot.Emitter(new Point(point.x - center.x, point.y - center.y, point.z - center.z), new Point(sign * direction.x, sign * direction.y, sign * direction.z), Math.abs(throttle)));
                }
                components.put(ConstructionSnapshot.class, new ConstructionSnapshot(ownerOf.applyAsLong(body.getID()), links.getOrDefault(body.getID().getValue(), List.of()), propulsion));
                components.put(VisualSnapshot.class, new VisualSnapshot(component.getGeometry(), new Point(center.x, center.y, center.z), component instanceof ForceComponent ? 0xffe9a34a : 0xffaab9c6, 0, true, emitters, connections.getOrDefault(body.getID().getValue(), List.of())));
            }
            ForceSampleSnapshot forceSample = prepared.get(body);
            if (forceSample != null) {
                components.put(ForceSampleSnapshot.class, forceSample);
            }
            CelestialBody owner = celestial.get(body);
            if (owner != null) {
                components.put(CelestialSnapshot.class, new CelestialSnapshot(owner.getKind(), owner.getRadius()));
                components.put(VisualSnapshot.class, new VisualSnapshot(new Sphere(owner.getRadius()), Point.ORIGIN, celestialColor(owner.getKind()), 0, false, List.of(), List.of()));
            }
            List<OrbitSnapshot> orbits = new ArrayList<>();
            for (BodyReference reference : references) {
                if (reference.identity().id() != identity.id()) {
                    orbits.add(OrbitalCalculator.calculate(physical, reference));
                }
            }
            orbits.sort(new NearestSurface());
            byBody.put(body, new EntitySnapshot(identity, context, components, orbits));
        }
        List<EntitySnapshot> entities = new ArrayList<>();
        for (PhysicalBody body : state.physics) {
            entities.add(byBody.get(body));
        }
        latest = new Publication(Collections.unmodifiableMap(byBody), List.copyOf(entities));
    }

    private static void addLink(Map<Long, List<ConstructionSnapshot.Link>> all, long body, ConstructionSnapshot.Link link) {
        List<ConstructionSnapshot.Link> links = all.get(body);
        if (links == null) {
            links = new ArrayList<>();
            all.put(body, links);
        }
        links.add(link);
    }

    private static FrameSnapshot captureFrame(GameState state, PhysicalBody body) {
        var parent = state.identities.require(body.getParentID(), ImmutableReferenceFrame.class);
        boolean immediate = parent == state.universe || parent instanceof PhysicalBody physical && state.physics.contains(physical);
        if (immediate) return new FrameSnapshot(parent.getID().getValue(), SnapshotVector.copyOf(body.getPosition()), SnapshotRotation.copyOf(body.getOrientation()));
        while (parent != state.universe && !(parent instanceof PhysicalBody physical && state.physics.contains(physical))) {
            parent = state.identities.require(parent.getParentID(), ImmutableReferenceFrame.class);
        }
        var pose = ReferenceFrameTransform.resolveSpatial(body, parent, state.identities);
        Vec3 position = new Vec3(0, 0, 0);
        Quaternion rotation = new Quaternion();
        pose.getTranslation(position);
        pose.getRotation(rotation);
        return new FrameSnapshot(parent.getID().getValue(), SnapshotVector.copyOf(position), SnapshotRotation.copyOf(rotation));
    }

    /** Finds celestial owners without introducing a second entity registry. */
    private static IdentityHashMap<PhysicalBody, CelestialBody> celestialBodies(GameState state) {
        IdentityHashMap<PhysicalBody, CelestialBody> result = new IdentityHashMap<>();
        for (CelestialBody body : state.universe.bodies) {
            result.put(body, body);
        }
        return result;
    }

    /** Captures current inertial state and the surface radius needed for orbital clearance. */
    private PhysicsSnapshot capturePhysics(PhysicalBody body, CelestialBody owner, IdentityRegistry frameIdentities) {
        double mass = body.getMass();
        ReferenceFrameTransform.resolveKinematicToRoot(body, frameIdentities, bodyToRoot);
        Vec3 center = body.getCenterOfMass();
        Vec3 position = new Vec3(0, 0, 0);
        Vec3 velocity = new Vec3(0, 0, 0);
        Vec3 acceleration = new Vec3(0, 0, 0);
        bodyToRoot.transformPosition(center, position);
        bodyToRoot.transformVelocity(center, noLocalMotion, velocity);
        bodyToRoot.transformAcceleration(center, noLocalMotion, noLocalMotion, acceleration);
        ForceSampleSnapshot sample = prepared.get(body);
        SnapshotVector force = sample == null ? SnapshotVector.copyOf(forceInRootAxes(body)) : sample.force();
        SnapshotVector torque = sample == null ? SnapshotVector.copyOf(directionInRootAxes(body, body.getAccumulatedTorque())) : sample.torque();
        bodyToRoot.getRotation(rotation);
        Vec3 omega = bodyToRoot.getAngularVelocity();
        Vec3 alpha = bodyToRoot.getAngularAcceleration();
        Vec3 localOmega = rotation.inverseRotate(omega);
        Vec3 momentum = new Vec3(0, 0, 0);
        body.getInertiaTensor().multiply(localOmega, momentum);
        rotation.rotate(momentum, momentum);
        OptionalDouble surfaceRadius = owner == null ? OptionalDouble.empty() : OptionalDouble.of(owner.getRadius());
        return new PhysicsSnapshot(mass, body.getGravitationalMass(), SnapshotVector.copyOf(position), SnapshotVector.copyOf(velocity), SnapshotVector.copyOf(acceleration), force, SnapshotVector.copyOf(new Vec3(mass * velocity.x, mass * velocity.y, mass * velocity.z)), SnapshotRotation.copyOf(rotation), SnapshotVector.copyOf(omega), SnapshotVector.copyOf(alpha), torque, SnapshotVector.copyOf(momentum), body.getInertiaTensor(), surfaceRadius);
    }

    private Vec3 forceInRootAxes(PhysicalBody body) {
        return directionInRootAxes(body, body.getAccumulatedForce());
    }

    private Vec3 directionInRootAxes(PhysicalBody body, Vec3 direction) {
        body.getOrientation().inverseRotate(direction, direction);
        bodyToRoot.transformDirection(direction, direction);
        return direction;
    }

    /**
     * Looks up a body in the latest immutable publication.
     *
     * @param body physical body whose snapshot is requested by object identity
     * @return frozen entity snapshot, or empty when the body was not published
     */
    public Optional<EntitySnapshot> snapshotOf(PhysicalBody body) {
        return Optional.ofNullable(latest.byBody().get(body));
    }

    /** Returns the most recent immutable entity publication. */
    public List<EntitySnapshot> snapshots() {
        return latest.entities();
    }

    /** Copies an observation into a selected frozen frame; null selects universe coordinates. */
    public static EntitySnapshot inspect(EntitySnapshot entity, BodyReference reference) {
        Optional<OrbitSnapshot> orbit = Optional.empty();
        if (reference != null && reference.identity().id() != entity.identity().id()) {
            for (OrbitSnapshot existing : entity.orbits()) {
                if (existing.reference().identity().id() == reference.identity().id()) {
                    orbit = Optional.of(existing);
                    break;
                }
            }
            if (orbit.isEmpty()) {
                orbit = Optional.of(OrbitalCalculator.calculate(entity.physics(), reference));
            }
        }
        OptionalDouble separation = orbit.isPresent() ? orbit.get().surfaceSeparation() : OptionalDouble.empty();
        InspectionSnapshot inspection = new InspectionSnapshot(Optional.ofNullable(reference), inspectPosition(entity.physics(), reference), inspectVelocity(entity.physics(), reference), inspectAcceleration(entity.physics(), reference), separation, orbit);
        Map<Class<? extends SnapshotComponent>, SnapshotComponent> components = new HashMap<>(entity.components());
        components.put(InspectionSnapshot.class, inspection);
        return new EntitySnapshot(entity.identity(), entity.context(), components, entity.orbits());
    }

    private static SnapshotVector inspectPosition(PhysicsSnapshot body, BodyReference reference) {
        if (reference == null) return body.position();
        return reference.physics().orientation().inverseRotate(body.position().subtract(reference.physics().position()));
    }

    private static SnapshotVector inspectVelocity(PhysicsSnapshot body, BodyReference reference) {
        if (reference == null) return body.velocity();
        PhysicsSnapshot frame = reference.physics();
        SnapshotVector relative = frame.orientation().inverseRotate(body.velocity().subtract(frame.velocity()));
        SnapshotVector omega = frame.orientation().inverseRotate(frame.angularVelocity());
        return relative.subtract(omega.cross(inspectPosition(body, reference)));
    }

    private static SnapshotVector inspectAcceleration(PhysicsSnapshot body, BodyReference reference) {
        if (reference == null) return body.acceleration();
        PhysicsSnapshot frame = reference.physics();
        SnapshotVector position = inspectPosition(body, reference);
        SnapshotVector velocity = inspectVelocity(body, reference);
        SnapshotVector acceleration = frame.orientation().inverseRotate(body.acceleration().subtract(frame.acceleration()));
        SnapshotVector omega = frame.orientation().inverseRotate(frame.angularVelocity());
        SnapshotVector alpha = frame.orientation().inverseRotate(frame.angularAcceleration());
        return acceleration.subtract(omega.cross(velocity).scale(2)).subtract(alpha.cross(position)).subtract(omega.cross(omega.cross(position)));
    }

    private static int celestialColor(CelestialBody.Kind kind) {
        return switch (kind) {
            case STAR -> 0xffffff00;
            case PLANET -> 0xff0000ff;
            case ASTEROID -> 0xff808080;
            case MOON -> 0xffc0c0c0;
        };
    }

    private record Publication(Map<PhysicalBody, EntitySnapshot> byBody, List<EntitySnapshot> entities) {
    }

    private static final class NearestSurface implements Comparator<OrbitSnapshot> {
        @Override
        public int compare(OrbitSnapshot a, OrbitSnapshot b) {
            return Double.compare(a.prediction().relativePosition().length() - a.reference().surfaceRadius(), b.prediction().relativePosition().length() - b.reference().surfaceRadius());
        }
    }
}
