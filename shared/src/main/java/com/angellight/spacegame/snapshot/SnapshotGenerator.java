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
import com.angellight.spacegame.IdentityRegistry;
import com.angellight.spacegame.Registry;
import com.angellight.spacegame.geometry.Circle;
import com.angellight.spacegame.geometry.Point;
import com.angellight.spacegame.math.Vec2;
import com.angellight.spacegame.orbit.OrbitalCalculator;
import com.angellight.spacegame.physics.PhysicalBody;
import com.angellight.spacegame.physics.ImmutableReferenceFrame;
import com.angellight.spacegame.physics.ReferenceFrameTransform;
import com.angellight.spacegame.world.CelestialBody;

/** Captures immutable observations of registered celestial bodies for clients and inspection. */
public final class SnapshotGenerator {
    private final IdentityHashMap<PhysicalBody, EntityIdentity> identities = new IdentityHashMap<>();
    private final IdentityHashMap<PhysicalBody, ForceSampleSnapshot> prepared = new IdentityHashMap<>();
    private Publication latest = new Publication(Map.of(), List.of());

    /** Captures prepared force totals before the physics registry consumes them. */
    public void capturePreparedForces(Registry<PhysicalBody> registry, IdentityRegistry frameIdentities, double simulationSeconds) {
        prepared.clear();
        for (PhysicalBody body : registry) {
            ReferenceFrameTransform.State frame = ReferenceFrameTransform.capture(body, frameIdentities);
            Vec2 position = centerOfMassPosition(body, frame);
            Vec2 velocity = centerOfMassVelocity(body, frame);
            Vec2 force = forceInRootAxes(body, frameIdentities);
            prepared.put(body, new ForceSampleSnapshot(simulationSeconds, body.getMass(), body.getGravitationalMass(), SnapshotVector.copyOf(position), SnapshotVector.copyOf(velocity), SnapshotVector.copyOf(force), body.getAccumulatedTorque(), SnapshotVector.ZERO));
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
        for (PhysicalBody body : state.physics) {
            CelestialBody owner = celestial.get(body);
            long id = body.getID().getValue();
            String kind = owner == null ? "BODY" : owner.getKind().name();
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

        IdentityHashMap<PhysicalBody, EntitySnapshot> byBody = new IdentityHashMap<>();
        for (PhysicalBody body : state.physics) {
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
        for (PhysicalBody body : state.physics) {
            entities.add(byBody.get(body));
        }
        latest = new Publication(Collections.unmodifiableMap(byBody), List.copyOf(entities));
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
        ReferenceFrameTransform.State frame = ReferenceFrameTransform.capture(body, frameIdentities);
        Vec2 position = centerOfMassPosition(body, frame);
        Vec2 velocity = centerOfMassVelocity(body, frame);
        Vec2 acceleration = centerOfMassAcceleration(body, frame);
        ForceSampleSnapshot sample = prepared.get(body);
        SnapshotVector force = sample == null ? SnapshotVector.copyOf(forceInRootAxes(body, frameIdentities)) : sample.force();
        double torque = sample == null ? body.getAccumulatedTorque() : sample.torque();
        double heading = frame.orientation();
        if (heading < 0) {
            heading += Math.PI * 2;
        }
        OptionalDouble surfaceRadius = owner == null ? OptionalDouble.empty() : OptionalDouble.of(owner.getRadius());
        return new PhysicsSnapshot(mass, body.getGravitationalMass(), SnapshotVector.copyOf(position), SnapshotVector.copyOf(velocity), SnapshotVector.copyOf(acceleration), force, new SnapshotVector(mass * velocity.x, mass * velocity.y), heading, frame.angularVelocity(), frame.angularAcceleration(), torque, body.getMomentOfInertia() * frame.angularVelocity(), body.getMomentOfInertia(), surfaceRadius);
    }

    private static Vec2 centerOfMassPosition(PhysicalBody body, ReferenceFrameTransform.State frame) {
        Vec2 offset = rotate(new com.angellight.spacegame.math.Angle2D(frame.orientation()), body.getCenterOfMass());
        return new Vec2(frame.origin().x + offset.x, frame.origin().y + offset.y);
    }

    private static Vec2 centerOfMassVelocity(PhysicalBody body, ReferenceFrameTransform.State frame) {
        Vec2 offset = rotate(new com.angellight.spacegame.math.Angle2D(frame.orientation()), body.getCenterOfMass());
        return new Vec2(frame.velocity().x - frame.angularVelocity() * offset.y, frame.velocity().y + frame.angularVelocity() * offset.x);
    }

    private static Vec2 centerOfMassAcceleration(PhysicalBody body, ReferenceFrameTransform.State frame) {
        Vec2 offset = rotate(new com.angellight.spacegame.math.Angle2D(frame.orientation()), body.getCenterOfMass());
        double omega = frame.angularVelocity();
        double alpha = frame.angularAcceleration();
        return new Vec2(frame.acceleration().x - alpha * offset.y - omega * omega * offset.x,
                frame.acceleration().y + alpha * offset.x - omega * omega * offset.y);
    }

    private static Vec2 forceInRootAxes(PhysicalBody body, IdentityRegistry frameIdentities) {
        List<ImmutableReferenceFrame> path = ReferenceFrameTransform.pathToRoot(body, frameIdentities);
        ImmutableReferenceFrame root = path.get(path.size() - 1);
        ImmutableReferenceFrame parent = frameIdentities.require(body.getParentID(), ImmutableReferenceFrame.class);
        return ReferenceFrameTransform.transformDirection(parent, root, body.getAccumulatedForce(), frameIdentities);
    }

    private static Vec2 rotate(com.angellight.spacegame.math.Angle2D angle, Vec2 vector) {
        return new Vec2(angle.rotateX(vector.x, vector.y), angle.rotateY(vector.x, vector.y));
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
        if (reference == null) {
            return body.position();
        }
        return rotate(subtract(body.position(), reference.physics().position()), -reference.physics().heading());
    }

    private static SnapshotVector inspectVelocity(PhysicsSnapshot body, BodyReference reference) {
        if (reference == null) {
            return body.velocity();
        }
        PhysicsSnapshot frame = reference.physics();
        SnapshotVector relative = rotate(subtract(body.velocity(), frame.velocity()), -frame.heading());
        SnapshotVector rotating = cross(frame.angularVelocity(), inspectPosition(body, reference));
        return new SnapshotVector(relative.x() - rotating.x(), relative.y() - rotating.y());
    }

    private static SnapshotVector inspectAcceleration(PhysicsSnapshot body, BodyReference reference) {
        if (reference == null) {
            return body.acceleration();
        }
        PhysicsSnapshot frame = reference.physics();
        SnapshotVector position = inspectPosition(body, reference);
        SnapshotVector velocity = inspectVelocity(body, reference);
        SnapshotVector acceleration = rotate(subtract(body.acceleration(), frame.acceleration()), -frame.heading());
        SnapshotVector coriolis = cross(frame.angularVelocity(), velocity);
        SnapshotVector alpha = cross(frame.angularAcceleration(), position);
        double centrifugal = frame.angularVelocity() * frame.angularVelocity();
        return new SnapshotVector(acceleration.x() - 2 * coriolis.x() - alpha.x() + centrifugal * position.x(),
                acceleration.y() - 2 * coriolis.y() - alpha.y() + centrifugal * position.y());
    }

    private static SnapshotVector subtract(SnapshotVector first, SnapshotVector second) {
        return new SnapshotVector(first.x() - second.x(), first.y() - second.y());
    }

    private static SnapshotVector rotate(SnapshotVector vector, double angle) {
        double cosine = Math.cos(angle);
        double sine = Math.sin(angle);
        return new SnapshotVector(vector.x() * cosine - vector.y() * sine, vector.x() * sine + vector.y() * cosine);
    }

    private static SnapshotVector cross(double angularVelocity, SnapshotVector vector) {
        return new SnapshotVector(-angularVelocity * vector.y(), angularVelocity * vector.x());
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
