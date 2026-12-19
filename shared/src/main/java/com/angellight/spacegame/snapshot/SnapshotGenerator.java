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
import com.angellight.spacegame.construction.Component;
import com.angellight.spacegame.construction.ForceComponent;
import com.angellight.spacegame.geometry.Circle;
import com.angellight.spacegame.geometry.Point;
import com.angellight.spacegame.math.Angle2D;
import com.angellight.spacegame.math.Vec2;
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
    private final Vec2 noLocalMotion = new Vec2(0, 0);
    private final Angle2D heading = new Angle2D();
    private Publication latest = new Publication(Map.of(), List.of());

    /** Captures prepared force totals before the physics registry consumes them. */
    public void capturePreparedForces(Registry<PhysicalBody> registry, IdentityRegistry frameIdentities, double simulationSeconds) {
        prepared.clear();
        for (PhysicalBody body : registry) {
            ReferenceFrameTransform.resolveKinematicToRoot(body, frameIdentities, bodyToRoot);
            Vec2 center = body.getCenterOfMass();
            Vec2 position = new Vec2(0, 0);
            Vec2 velocity = new Vec2(0, 0);
            bodyToRoot.transformPosition(center, position);
            bodyToRoot.transformVelocity(center, noLocalMotion, velocity);
            Vec2 force = forceInRootAxes(body);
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

        IdentityHashMap<PhysicalBody, EntitySnapshot> byBody = new IdentityHashMap<>();
        for (PhysicalBody body : state.physics) {
            PhysicsSnapshot physical = physics.get(body);
            EntityIdentity identity = identities.get(body);
            Map<Class<? extends SnapshotComponent>, SnapshotComponent> components = new HashMap<>();
            components.put(PhysicsSnapshot.class, physical);
            Component component = state.construction.getComponent(body.getID());
            if (component != null) {
                Vec2 center = component.getCenterOfMass();
                List<VisualSnapshot.Emitter> emitters = List.of();
                if (component instanceof ForceComponent force) {
                    Vec2 point = force.getApplicationPoint();
                    Vec2 direction = force.getDirection();
                    double throttle = force.getThrottle();
                    double sign = throttle < 0 ? -1 : 1;
                    emitters = List.of(new VisualSnapshot.Emitter(new Point(point.x - center.x, point.y - center.y), new Point(sign * direction.x, sign * direction.y), Math.abs(throttle)));
                }
                components.put(VisualSnapshot.class, new VisualSnapshot(component.getGeometry(), new Point(center.x, center.y), component instanceof ForceComponent ? 0xffe9a34a : 0xffaab9c6, 0, true, emitters));
            }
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
        ReferenceFrameTransform.resolveKinematicToRoot(body, frameIdentities, bodyToRoot);
        Vec2 center = body.getCenterOfMass();
        Vec2 position = new Vec2(0, 0);
        Vec2 velocity = new Vec2(0, 0);
        Vec2 acceleration = new Vec2(0, 0);
        bodyToRoot.transformPosition(center, position);
        bodyToRoot.transformVelocity(center, noLocalMotion, velocity);
        bodyToRoot.transformAcceleration(center, noLocalMotion, noLocalMotion, acceleration);
        ForceSampleSnapshot sample = prepared.get(body);
        SnapshotVector force = sample == null ? SnapshotVector.copyOf(forceInRootAxes(body)) : sample.force();
        double torque = sample == null ? body.getAccumulatedTorque() : sample.torque();
        bodyToRoot.getRotation(heading);
        double angularVelocity = bodyToRoot.getAngularVelocity();
        OptionalDouble surfaceRadius = owner == null ? OptionalDouble.empty() : OptionalDouble.of(owner.getRadius());
        return new PhysicsSnapshot(mass, body.getGravitationalMass(), SnapshotVector.copyOf(position), SnapshotVector.copyOf(velocity), SnapshotVector.copyOf(acceleration), force, new SnapshotVector(mass * velocity.x, mass * velocity.y), heading.getTheta(), angularVelocity, bodyToRoot.getAngularAcceleration(), torque, body.getMomentOfInertia() * angularVelocity, body.getMomentOfInertia(), surfaceRadius);
    }

    private Vec2 forceInRootAxes(PhysicalBody body) {
        Vec2 force = body.getAccumulatedForce();
        if (body.getDepth() > 1) {
            // The force starts in parent axes. Undo the body's local rotation before using bodyToRoot.
            body.getOrientation(heading);
            double localX = heading.inverseRotateX(force.x, force.y);
            double localY = heading.inverseRotateY(force.x, force.y);
            force.x = localX;
            force.y = localY;
            bodyToRoot.transformDirection(force, force);
        }
        return force;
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
