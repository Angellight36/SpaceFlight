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
import com.angellight.spacegame.geometry.Circle;
import com.angellight.spacegame.geometry.Point;
import com.angellight.spacegame.math.Vec2;
import com.angellight.spacegame.orbit.OrbitalCalculator;
import com.angellight.spacegame.physics.PhysicalBody;
import com.angellight.spacegame.physics.PhysicsRegistry;
import com.angellight.spacegame.physics.ReferenceFrame;
import com.angellight.spacegame.world.CelestialBody;
import com.angellight.spacegame.world.StarSystem;

/** Captures immutable observations of registered celestial bodies for clients and inspection. */
public final class SnapshotGenerator {
    private final IdentityHashMap<PhysicalBody, EntityIdentity> identities = new IdentityHashMap<>();
    private final IdentityHashMap<PhysicalBody, ForceSampleSnapshot> prepared = new IdentityHashMap<>();
    private Publication latest = new Publication(Map.of(), List.of());

    /** Captures prepared force totals before the physics registry consumes them. */
    public void capturePreparedForces(PhysicsRegistry registry, double simulationSeconds) {
        prepared.clear();
        for (PhysicalBody body : registry.bodies) {
            prepared.put(body, new ForceSampleSnapshot(simulationSeconds, body.getMass(), body.getGravitationalMass(), SnapshotVector.copyOf(body.getPosition()), SnapshotVector.copyOf(body.getVelocity()), SnapshotVector.copyOf(body.getAccumulatedForceRef()), body.getAccumulatedTorque(), SnapshotVector.ZERO));
        }
    }

    /**
     * Publishes the completed outer update; entity, force and reference states share one context.
     *
     * @param state authoritative game state on the simulation thread
     * @param context shared simulation time, environment and update metadata
     */
    public void publish(GameState state, SnapshotContext context) {
        IdentityHashMap<PhysicalBody, CelestialBody> celestial = celestialBodies(state);
        IdentityHashMap<PhysicalBody, PhysicsSnapshot> physics = new IdentityHashMap<>();
        for (PhysicalBody body : state.physics.bodies) {
            CelestialBody owner = celestial.get(body);
            long id = owner == null ? body.getID() : owner.getID();
            String kind = owner == null ? "BODY" : owner.getKind().name();
            EntityIdentity identity = identities.get(body);
            if (identity == null || identity.id() != id) {
                identity = new EntityIdentity(id, kind + " #" + id);
                identities.put(body, identity);
            }
            physics.put(body, capturePhysics(body, owner));
        }
        identities.keySet().retainAll(physics.keySet());
        prepared.keySet().retainAll(physics.keySet());

        List<BodyReference> references = new ArrayList<>();
        for (PhysicalBody body : state.physics.bodies) {
            CelestialBody owner = celestial.get(body);
            if (owner != null) {
                references.add(new BodyReference(identities.get(body), physics.get(body), owner.getRadius()));
            }
        }

        IdentityHashMap<PhysicalBody, EntitySnapshot> byBody = new IdentityHashMap<>();
        for (PhysicalBody body : state.physics.bodies) {
            PhysicsSnapshot physical = physics.get(body);
            EntityIdentity identity = identities.get(body);
            Map<Class<? extends SnapshotComponent>, SnapshotComponent> components = new HashMap<>();
            components.put(PhysicsSnapshot.class, physical);
            ForceSampleSnapshot forceSample = prepared.get(body);
            if (forceSample != null) {
                components.put(ForceSampleSnapshot.class, forceSample);
            }
            CelestialBody owner = celestial.get(body);
            if (owner != null) {
                components.put(CelestialSnapshot.class, new CelestialSnapshot(owner.getKind(), owner.getRadius()));
                components.put(VisualSnapshot.class, new VisualSnapshot(new Circle(owner.getRadius()), Point.ORIGIN, celestialColor(owner.getKind()), 0, false, List.of()));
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
        for (PhysicalBody body : state.physics.bodies) {
            entities.add(byBody.get(body));
        }
        latest = new Publication(Collections.unmodifiableMap(byBody), List.copyOf(entities));
    }

    /** Finds celestial owners without introducing a second entity registry. */
    private static IdentityHashMap<PhysicalBody, CelestialBody> celestialBodies(GameState state) {
        IdentityHashMap<PhysicalBody, CelestialBody> result = new IdentityHashMap<>();
        for (StarSystem system : state.universe.starSystems) {
            for (CelestialBody body : system.bodies) {
                result.put(body.physicalBody, body);
            }
        }
        return result;
    }

    /** Captures current inertial state and the surface radius needed for orbital clearance. */
    private PhysicsSnapshot capturePhysics(PhysicalBody body, CelestialBody owner) {
        double mass = body.getMass();
        Vec2 position = body.getUniversePosition();
        Vec2 velocity = body.getUniverseVelocity();
        ForceSampleSnapshot sample = prepared.get(body);
        SnapshotVector force = sample == null ? SnapshotVector.copyOf(body.getAccumulatedForceRef()) : sample.force();
        double torque = sample == null ? body.getAccumulatedTorque() : sample.torque();
        double heading = body.getUniverseHeading().getTheta();
        if (heading < 0) {
            heading += Math.PI * 2;
        }
        OptionalDouble surfaceRadius = owner == null ? OptionalDouble.empty() : OptionalDouble.of(owner.getRadius());
        return new PhysicsSnapshot(mass, body.getGravitationalMass(), SnapshotVector.copyOf(position), SnapshotVector.copyOf(velocity), SnapshotVector.copyOf(body.getAcceleration()), force, new SnapshotVector(mass * velocity.x, mass * velocity.y), heading, body.getAngularVelocity(), body.getAngularAcceleration(), torque, body.getMomentOfInertia() * body.getAngularVelocity(), body.getMomentOfInertia(), surfaceRadius);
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
                orbit = Optional.of(OrbitalCalculator.calculate(entity.physics(), reference));
            }
        }
        OptionalDouble separation = orbit.isPresent() ? orbit.get().surfaceSeparation() : OptionalDouble.empty();
        InspectionSnapshot inspection = new InspectionSnapshot(Optional.ofNullable(reference), frame.getPos(entity.physics()), frame.getVel(entity.physics()), frame.getAccel(entity.physics()), separation, orbit);
        Map<Class<? extends SnapshotComponent>, SnapshotComponent> components = new HashMap<>(entity.components());
        components.put(InspectionSnapshot.class, inspection);
        return new EntitySnapshot(entity.identity(), entity.context(), components, entity.orbits());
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
