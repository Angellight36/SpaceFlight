package com.angellight.spacegame.snapshot;

// TODO [DAMAGE-REWORK] Review this code when reworking damage and collision results.

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import com.angellight.spacegame.GameState;
import com.angellight.spacegame.geometry.Circle;
import com.angellight.spacegame.geometry.Point;
import com.angellight.spacegame.math.Vec2;
import com.angellight.spacegame.orbit.OrbitalCalculator;
import com.angellight.spacegame.physics.ReferenceFrame;
import com.angellight.spacegame.physics.PhysicalBody;
import com.angellight.spacegame.physics.PhysicsRegistry;
import com.angellight.spacegame.physics.StructuralIntegrity;
import com.angellight.spacegame.ship.SpaceShip;
import com.angellight.spacegame.ship.SpaceShipIntent;
import com.angellight.spacegame.world.CelestialBody;
import com.angellight.spacegame.world.StarSystem;
import com.angellight.spacegame.world.Universe;
import com.angellight.spacegame.combat.Projectile;

/**
 * Captures components and derives orbital observations outside entities. Call on
 * the simulation thread once per outer update; published values are immutable.
 * Snapshot identities use the persistent owner ID, or the physical ID for bare bodies.
 */
public final class SnapshotGenerator {
    private static final Point ORIGIN = new Point(0, 0);
    private final IdentityHashMap<PhysicalBody, EntityIdentity> identities = new IdentityHashMap<>();
    private final IdentityHashMap<PhysicalBody, ForceSampleSnapshot> prepared = new IdentityHashMap<>();
    private volatile Publication latest = new Publication(Map.of(), List.of());

    /**
     * Samples matching prepared state without an identified ship or clock; callers needing attribution/timestamps use the overload. No full entity snapshots are generated here.
     *
     * @param registry physical registry sampled for this publication
     */
    public void capturePreparedForces(PhysicsRegistry registry) {
        capturePreparedForces(registry, null, SnapshotVector.ZERO, 0);
    }

    /**
     * Retains matching mass/position inputs so on-demand gravity can be compared with recorded force totals without mixing phases.
     *
     * @param registry physical registry sampled for this publication
     * @param player locally assigned ship, or {@code null} for an unassigned observer
     * @param thrust force vector showing thrust on the assigned ship in newtons
     * @param simulationSeconds elapsed simulated seconds at the sampled phase
     */
    public void capturePreparedForces(PhysicsRegistry registry, SpaceShip player, SnapshotVector thrust, double simulationSeconds) {
        capturePreparedForces(registry, singleShip(player, thrust), simulationSeconds);
    }

    /**
     * Captures all registered spacecraft identities/known inputs without assigning a simulation-wide primary player.
     *
     * @param state authoritative game state on the simulation thread
     * @param intents ship control intents keyed by persistent player ID
     * @param simulationSeconds elapsed simulated seconds at the sampled phase
     */
    public void capturePreparedForces(GameState state, Map<Long, SpaceShipIntent> intents, double simulationSeconds) {
        capturePreparedForces(state.physics, spacecraft(state), simulationSeconds);
    }

    /**
     * Copies the force-preparation phase for each registered body before integration mutates
     * acceleration and velocity. Samples are keyed by body identity and retained until publication.
     */
    private void capturePreparedForces(PhysicsRegistry registry, Map<PhysicalBody, ShipState> ships, double simulationSeconds) {
        prepared.clear();
        for (PhysicalBody body : registry.bodies) {
            ShipState ship = ships.get(body);
            SnapshotVector propulsion = ship == null ? SnapshotVector.ZERO : ship.thrust();
            prepared.put(body, new ForceSampleSnapshot(simulationSeconds, body.getMass(), body.getGravitationalMass(), SnapshotVector.copyOf(body.getPosition()), SnapshotVector.copyOf(body.getVelocity()), SnapshotVector.copyOf(body.getAccumulatedForceRef()), body.getAccumulatedTorque(), propulsion));
        }
    }

    /**
     * Publishes the completed outer update; component state and all reference-body states share the same stamp.
     *
     * @param registry physical registry sampled for this publication
     * @param universe celestial hierarchy used to identify and describe reference bodies
     * @param player locally assigned ship, or {@code null} for an unassigned observer
     * @param thrust force vector showing thrust on the assigned ship in newtons
     * @param context shared simulation time, environment and update metadata for the publication
     */
    public void publish(PhysicsRegistry registry, Universe universe, SpaceShip player, SnapshotVector thrust, SnapshotContext context) {
        publish(registry, universe, singleShip(player, thrust), Map.of(), context, Map.of());
    }

    /**
     * Publishes observable entities and their ownership from one authoritative state.
     *
     * @param state authoritative game state on the simulation thread
     * @param intents ship control intents keyed by persistent player ID
     * @param context shared simulation time, environment and update metadata for the publication
     */
    public void publish(GameState state, Map<Long, SpaceShipIntent> intents, SnapshotContext context) {
        publish(state, intents, context, Map.of());
    }

    /**
     * Attaches optional authoritative contact measurements to the same entity publication as physics.
     *
     * @param state authoritative game state on the simulation thread
     * @param intents ship control intents keyed by persistent player ID
     * @param context shared simulation time, environment and update metadata for the publication
     * @param contacts rigid contact snapshots keyed by persistent physical-body ID
     */
    public void publish(GameState state, Map<Long, SpaceShipIntent> intents, SnapshotContext context, Map<Long, CollisionSnapshot> contacts) {
        publish(state.physics, state.universe, spacecraft(state), projectiles(state), context, contacts);
    }

    /**
     * Builds all entity components against one registry sample, then atomically replaces the
     * immutable publication consumed by presentation and networking.
     */
    private void publish(PhysicsRegistry registry, Universe universe, Map<PhysicalBody, ShipState> ships, Map<PhysicalBody, Projectile> projectiles, SnapshotContext context, Map<Long, CollisionSnapshot> contacts) {
        IdentityHashMap<PhysicalBody, CelestialBody> celestial = new IdentityHashMap<>();
        for (StarSystem system : universe.starSystems) {
            for (CelestialBody body : system.bodies) celestial.put(body.physicalBody, body);
        }
        IdentityHashMap<PhysicalBody, PhysicsSnapshot> physics = new IdentityHashMap<>();
        for (PhysicalBody body : registry.bodies) {
            ShipState ship = ships.get(body);
            CelestialBody owner = celestial.get(body);
            Projectile projectile = projectiles.get(body);
            long id = ship != null ? ship.id() : owner != null ? owner.getID() : projectile != null ? projectile.getID() : body.getID();
            EntityIdentity current = identities.get(body);
            if (current == null || current.id() != id) {
                String kind = ship != null ? "SHIP" : owner != null ? owner.getKind().name() : projectile != null ? "PROJECTILE" : "BODY";
                identities.put(body, new EntityIdentity(id, kind + " #" + id));
            }
            physics.put(body, capturePhysics(body));
        }
        identities.keySet().retainAll(physics.keySet());
        prepared.keySet().retainAll(physics.keySet());
        List<BodyReference> references = new ArrayList<>();
        for (StarSystem system : universe.starSystems) {
            for (CelestialBody body : system.bodies) {
                PhysicsSnapshot state = physics.get(body.physicalBody);
                if (state != null) {
                    references.add(new BodyReference(identities.get(body.physicalBody), state, state.collisionRadius().orElse(body.getRadius()), Optional.ofNullable(colliderGeometry(body.physicalBody))));
                }
            }
        }

        IdentityHashMap<PhysicalBody, EntitySnapshot> publication = new IdentityHashMap<>();
        for (PhysicalBody body : registry.bodies) {
            PhysicsSnapshot state = physics.get(body);
            EntityIdentity identity = identities.get(body);
            Map<Class<? extends SnapshotComponent>, SnapshotComponent> components = new HashMap<>();
            components.put(PhysicsSnapshot.class, state);
            CollisionSnapshot collision = contacts.get(body.getID());
            if (collision != null) {
                components.put(CollisionSnapshot.class, collision);
            }
            ColliderGeometrySnapshot collider = colliderGeometry(body);
            if (collider != null) {
                components.put(ColliderGeometrySnapshot.class, collider);
            }
            if (prepared.containsKey(body)) {
                components.put(ForceSampleSnapshot.class, prepared.get(body));
            }
            ShipState ship = ships.get(body);
            Projectile projectile = projectiles.get(body);
            if (ship != null) {
                components.put(ShipSnapshot.class, new ShipSnapshot(ship.thrust(), ship.wreck(), ship.ship().getMaximumThrust(), ship.ship().getMaximumTorque()));
                components.put(VisualSnapshot.class, shipVisual(ship.ship()));
            }
            StructuralIntegrity structuralIntegrity = body.getStructuralIntegrity();
            if (structuralIntegrity != null) {
                components.put(StructuralSnapshot.class, StructuralSnapshot.capture(structuralIntegrity));
            }
            if (projectile != null) {
                double radius = body.getCollider().getRadius();
                components.put(VisualSnapshot.class, new VisualSnapshot(new Circle(radius), body.getCenterOfMass(), 0xffff6738, 2, true, List.of()));
            }
            if (celestial.containsKey(body)) {
                CelestialBody metadata = celestial.get(body);
                components.put(CelestialSnapshot.class, new CelestialSnapshot(metadata.getKind(), metadata.getRadius()));
                components.put(VisualSnapshot.class, new VisualSnapshot(new Circle(metadata.getRadius()), body.getCenterOfMass(), celestialColor(metadata.getKind()), 0, false, List.of()));
            }
            List<OrbitSnapshot> orbits = new ArrayList<>();
            for (BodyReference reference : references) {
                if (reference.identity().id() != identity.id()) {
                    orbits.add(OrbitalCalculator.calculate(state, Optional.ofNullable(collider), reference));
                }
            }
            orbits.sort(new NearestSurface());
            publication.put(body, new EntitySnapshot(identity, context, components, orbits));
        }
        List<EntitySnapshot> entities = new ArrayList<>();
        for (PhysicalBody body : registry.bodies) entities.add(publication.get(body));
        latest = new Publication(Collections.unmodifiableMap(publication), List.copyOf(entities));
    }

    /** Adapts the legacy single-player publication call to the shared body-keyed ship view. */
    private static Map<PhysicalBody, ShipState> singleShip(SpaceShip player, SnapshotVector thrust) {
        IdentityHashMap<PhysicalBody, ShipState> result = new IdentityHashMap<>();
        if (player != null) {
            result.put(player.physicalBody, new ShipState(player, player.isWreck() ? SnapshotVector.ZERO : thrust));
        }
        return result;
    }

    /** Captures each registered ship and its currently applied thrust without assigning a primary ship. */
    private static Map<PhysicalBody, ShipState> spacecraft(GameState state) {
        IdentityHashMap<PhysicalBody, ShipState> result = new IdentityHashMap<>();
        for (SpaceShip ship : state.spacecraft) {
            SnapshotVector thrust = ship.isWreck() ? SnapshotVector.ZERO : SnapshotVector.copyOf(ship.getThrust());
            result.put(ship.physicalBody, new ShipState(ship, thrust));
        }
        return result;
    }

    /** Builds a body-identity lookup for projectile-specific snapshot components. */
    private static Map<PhysicalBody, Projectile> projectiles(GameState state) {
        IdentityHashMap<PhysicalBody, Projectile> result = new IdentityHashMap<>();
        for (Projectile projectile : state.projectiles) result.put(projectile.getPhysicalBody(), projectile);
        return result;
    }

    /** Captures the ship's immutable hull and thruster appearance for remote rendering. */
    private static VisualSnapshot shipVisual(SpaceShip ship) {
        List<VisualSnapshot.Emitter> emitters = new ArrayList<>();
        for (var thruster : ship.getThrusters()) {
            emitters.add(new VisualSnapshot.Emitter(thruster.mount(), thruster.direction(), ship.isWreck() ? 0 : thruster.throttle()));
        }
        int hullColor = ship.isWreck() ? 0xff88817a : 0xffffc800;
        return new VisualSnapshot(ship.getVisualGeometry(), ship.physicalBody.getCenterOfMass(), hullColor, 8, true, emitters);
    }

    /** Omits redundant origin-centered circle data while retaining offset collider geometry. */
    private static ColliderGeometrySnapshot colliderGeometry(PhysicalBody body) {
        if (body.getCollider() == null) {
            return null;
        }
        var geometry = body.getCollider().getGeometry();
        Point center = body.getCenterOfMass();
        if (geometry instanceof Circle && center.equals(ORIGIN)) {
            return null;
        }
        return new ColliderGeometrySnapshot(geometry, center);
    }

    /** Maps the existing celestial classification to its stable presentation color. */
    private static int celestialColor(CelestialBody.Kind kind) {
        return switch (kind) {
            case STAR -> 0xffffff00;
            case PLANET -> 0xff0000ff;
            case ASTEROID -> 0xff808080;
            case MOON -> 0xffc0c0c0;
        };
    }

    private record ShipState(SpaceShip ship, SnapshotVector thrust) {
        long id() { return ship.getID(); }
        boolean wreck() { return ship.isWreck(); }
    }

    /**
     * Looks up a body in the most recent immutable publication.
     *
     * @param body physical body whose snapshot is requested by object identity
     * @return frozen entity snapshot, or an empty optional if that body was not published
     */
    public Optional<EntitySnapshot> snapshotOf(PhysicalBody body) {
        return Optional.ofNullable(latest.byBody().get(body));
    }

    /**
     * Exposes the most recent immutable entity publication.
     *
     * @return snapshot list from the latest publication, empty before the first
     */
    public List<EntitySnapshot> snapshots() {
        return latest.entities();
    }

    /**
     * Copies an observation into a selected frozen frame; reference must belong to the same publication, or be null for the universe.
     *
     * @param entity frozen publication entry supplying identity and observable components
     * @param reference reference from the same publication, or {@code null} for universe coordinates
     * @return observed entity with a new inspection component in the selected coordinate frame
     */
    public static EntitySnapshot inspect(EntitySnapshot entity, BodyReference reference) {
        ReferenceFrame.State frame = reference == null ? ReferenceFrame.universe().capture() : ReferenceFrame.capture(reference.physics());
        Optional<OrbitSnapshot> orbit = Optional.empty();
        if (reference != null && reference.identity().id() != entity.identity().id()) {
            for (OrbitSnapshot existing : entity.orbits()) {
                if (existing.reference().identity().id() == reference.identity().id()) {
                    orbit = Optional.of(existing);
                    break;
                }
            }
            if (orbit.isEmpty()) {
                orbit = Optional.of(OrbitalCalculator.calculate(entity.physics(), entity.component(ColliderGeometrySnapshot.class), reference));
            }
        }
        OptionalDouble separation = orbit.isPresent() ? orbit.get().surfaceSeparation() : OptionalDouble.empty();
        InspectionSnapshot inspection = new InspectionSnapshot(Optional.ofNullable(reference), frame.getPos(entity.physics()), frame.getVel(entity.physics()), frame.getAccel(entity.physics()), separation, orbit);
        Map<Class<? extends SnapshotComponent>, SnapshotComponent> components = new HashMap<>(entity.components());
        components.put(InspectionSnapshot.class, inspection);
        return new EntitySnapshot(entity.identity(), entity.context(), components, entity.orbits());
    }

    /**
     * Copies one body's physical values and uses its prepared-force sample when available,
     * keeping force diagnostics tied to the same pre-integration observation.
     */
    private PhysicsSnapshot capturePhysics(PhysicalBody body) {
        double mass = body.getMass();
        Vec2 position = body.getPosition();
        Vec2 velocity = body.getVelocity();
        ForceSampleSnapshot sample = prepared.get(body);
        SnapshotVector force = sample == null ? SnapshotVector.copyOf(body.getAccumulatedForceRef()) : sample.force();
        double torque = sample == null ? body.getAccumulatedTorque() : sample.torque();
        double heading = body.getHeading().getTheta();
        if (heading < 0) {
            heading += Math.PI * 2;
        }
        Point center = body.getCenterOfMass();
        OptionalDouble radius = body.getCollider() == null ? OptionalDouble.empty() : OptionalDouble.of(body.getCollider().getRadius() + Math.hypot(center.x(), center.y()));
        return new PhysicsSnapshot(mass, body.getGravitationalMass(), SnapshotVector.copyOf(position), SnapshotVector.copyOf(velocity), SnapshotVector.copyOf(body.getAcceleration()), force, new SnapshotVector(mass * velocity.x, mass * velocity.y), heading, body.getAngularVelocity(), body.getAngularAcceleration(), torque, body.getMomentOfInertia() * body.getAngularVelocity(), body.getMomentOfInertia(), radius);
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
