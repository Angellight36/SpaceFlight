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
import com.angellight.spacegame.GameState;
import com.angellight.spacegame.math.Vec2;
import com.angellight.spacegame.orbit.OrbitalCalculator;
import com.angellight.spacegame.physics.ReferenceFrame;
import com.angellight.spacegame.physics.PhysicalBody;
import com.angellight.spacegame.physics.PhysicsRegistry;
import com.angellight.spacegame.ship.SpaceShip;
import com.angellight.spacegame.ship.SpaceShipIntent;
import com.angellight.spacegame.world.CelestialBody;
import com.angellight.spacegame.world.StarSystem;
import com.angellight.spacegame.world.Universe;

/**
 * Captures components and derives orbital observations outside entities. Call on
 * the simulation thread once per outer update; published values are immutable.
 * Stable IDs last for a body's current registration lifetime, not persistence.
 */
public final class SnapshotGenerator {
    private final IdentityHashMap<PhysicalBody, EntityIdentity> identities = new IdentityHashMap<>();
    private final IdentityHashMap<PhysicalBody, ForceSampleSnapshot> prepared = new IdentityHashMap<>();
    private volatile Publication latest = new Publication(Map.of(), List.of());
    private long nextId = 1;

    /** Samples matching prepared state without an identified ship or clock; callers needing attribution/timestamps use the overload. No full entity snapshots are generated here. */
    public void capturePreparedForces(PhysicsRegistry registry) {
        capturePreparedForces(registry, null, SnapshotVector.ZERO, 0);
    }

    /** Retains matching mass/position inputs so on-demand gravity can be compared with recorded force totals without mixing phases. */
    public void capturePreparedForces(PhysicsRegistry registry, SpaceShip player, SnapshotVector thrust, double simulationSeconds) {
        capturePreparedForces(registry, singleShip(player, thrust), simulationSeconds);
    }

    /** Captures all registered spacecraft identities/known inputs without assigning a simulation-wide primary player. */
    public void capturePreparedForces(GameState state, Map<Long, SpaceShipIntent> intents, double simulationSeconds) {
        capturePreparedForces(state.physics, spacecraftThrust(state, intents), simulationSeconds);
    }

    private void capturePreparedForces(PhysicsRegistry registry, Map<PhysicalBody, SnapshotVector> shipThrust, double simulationSeconds) {
        prepared.clear();
        for (PhysicalBody body : registry.bodies) {
            SnapshotVector propulsion = shipThrust.getOrDefault(body, SnapshotVector.ZERO);
            prepared.put(body, new ForceSampleSnapshot(simulationSeconds, body.getMass(), body.getGravitationalMass(), SnapshotVector.copyOf(body.getPositionRef()), SnapshotVector.copyOf(body.getVelocityRef()), SnapshotVector.copyOf(body.getAccumulatedForceRef()), body.getAccumulatedTorque(), propulsion));
        }
    }

    /** Publishes the completed outer update; component state and all reference-body states share the same stamp. */
    public void publish(PhysicsRegistry registry, Universe universe, SpaceShip player, SnapshotVector thrust, SnapshotContext context) {
        publish(registry, universe, singleShip(player, thrust), context);
    }

    public void publish(GameState state, Map<Long, SpaceShipIntent> intents, SnapshotContext context) {
        publish(state.physics, state.universe, spacecraftThrust(state, intents), context);
    }

    private void publish(PhysicsRegistry registry, Universe universe, Map<PhysicalBody, SnapshotVector> shipThrust, SnapshotContext context) {
        IdentityHashMap<PhysicalBody, CelestialBody> celestial = new IdentityHashMap<>();
        for (StarSystem system : universe.starSystems) {
            for (CelestialBody body : system.bodies) celestial.put(body.physicalBody, body);
        }
        IdentityHashMap<PhysicalBody, PhysicsSnapshot> physics = new IdentityHashMap<>();
        for (PhysicalBody body : registry.bodies) {
            if (!identities.containsKey(body)) {
                String kind = shipThrust.containsKey(body) ? "SHIP" : celestial.containsKey(body) ? celestial.get(body).getKind().name() : "BODY";
                long id = nextId++;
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
                    references.add(new BodyReference(identities.get(body.physicalBody), state, state.collisionRadius().orElse(body.getRadius())));
                }
            }
        }

        IdentityHashMap<PhysicalBody, EntitySnapshot> publication = new IdentityHashMap<>();
        for (PhysicalBody body : registry.bodies) {
            PhysicsSnapshot state = physics.get(body);
            EntityIdentity identity = identities.get(body);
            Map<Class<? extends SnapshotComponent>, SnapshotComponent> components = new HashMap<>();
            components.put(PhysicsSnapshot.class, state);
            if (prepared.containsKey(body)) components.put(ForceSampleSnapshot.class, prepared.get(body));
            if (shipThrust.containsKey(body)) {
                components.put(ShipSnapshot.class, new ShipSnapshot(shipThrust.get(body)));
            }
            if (celestial.containsKey(body)) {
                CelestialBody metadata = celestial.get(body);
                components.put(CelestialSnapshot.class, new CelestialSnapshot(metadata.getKind(), metadata.getRadius()));
            }
            List<OrbitSnapshot> orbits = new ArrayList<>();
            for (BodyReference reference : references) {
                if (reference.identity().id() != identity.id()) {
                    orbits.add(OrbitalCalculator.calculate(state, reference));
                }
            }
            orbits.sort(new NearestSurface());
            publication.put(body, new EntitySnapshot(identity, context, components, orbits));
        }
        List<EntitySnapshot> entities = new ArrayList<>();
        for (PhysicalBody body : registry.bodies) entities.add(publication.get(body));
        latest = new Publication(Collections.unmodifiableMap(publication), List.copyOf(entities));
    }

    private static Map<PhysicalBody, SnapshotVector> singleShip(SpaceShip player, SnapshotVector thrust) {
        IdentityHashMap<PhysicalBody, SnapshotVector> result = new IdentityHashMap<>();
        if (player != null) result.put(player.physicalBody, thrust);
        return result;
    }

    private static Map<PhysicalBody, SnapshotVector> spacecraftThrust(GameState state, Map<Long, SpaceShipIntent> intents) {
        IdentityHashMap<PhysicalBody, SnapshotVector> result = new IdentityHashMap<>();
        for (SpaceShip ship : state.spacecraft) result.put(ship.physicalBody, SnapshotVector.ZERO);
        for (GameState.Player player : state.players) {
            SpaceShipIntent intent = intents.get(player.id());
            if (intent != null) result.put(player.spacecraft().physicalBody, SnapshotVector.copyOf(intent.getForce()));
        }
        return result;
    }

    public Optional<EntitySnapshot> snapshotOf(PhysicalBody body) {
        return Optional.ofNullable(latest.byBody().get(body));
    }

    public List<EntitySnapshot> snapshots() {
        return latest.entities();
    }

    /** Copies an observation into a selected frozen frame; reference must belong to the same publication, or be null for the universe. */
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
            if (orbit.isEmpty()) orbit = Optional.of(OrbitalCalculator.calculate(entity.physics(), reference));
        }
        OptionalDouble separation = orbit.isPresent() ? orbit.get().surfaceSeparation() : OptionalDouble.empty();
        InspectionSnapshot inspection = new InspectionSnapshot(Optional.ofNullable(reference), frame.getPos(entity.physics()), frame.getVel(entity.physics()), frame.getAccel(entity.physics()), separation, orbit);
        Map<Class<? extends SnapshotComponent>, SnapshotComponent> components = new HashMap<>(entity.components());
        components.put(InspectionSnapshot.class, inspection);
        return new EntitySnapshot(entity.identity(), entity.context(), components, entity.orbits());
    }

    private PhysicsSnapshot capturePhysics(PhysicalBody body) {
        double mass = body.getMass();
        Vec2 velocity = body.getVelocityRef();
        ForceSampleSnapshot sample = prepared.get(body);
        SnapshotVector force = sample == null ? SnapshotVector.copyOf(body.getAccumulatedForceRef()) : sample.force();
        double torque = sample == null ? body.getAccumulatedTorque() : sample.torque();
        double heading = Math.atan2(body.getHeadingRef().getSin(), body.getHeadingRef().getCos());
        if (heading < 0) heading += Math.PI * 2;
        OptionalDouble radius = body.getCollider() == null ? OptionalDouble.empty() : OptionalDouble.of(body.getCollider().getRadius());
        return new PhysicsSnapshot(mass, body.getGravitationalMass(), SnapshotVector.copyOf(body.getPositionRef()), SnapshotVector.copyOf(velocity), SnapshotVector.copyOf(body.getAccelerationRef()), force, new SnapshotVector(mass * velocity.x, mass * velocity.y), heading, body.getAngularVelocity(), body.getAngularAcceleration(), torque, body.getMomentOfInertia() * body.getAngularVelocity(), body.getMomentOfInertia(), radius);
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
