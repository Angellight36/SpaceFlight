package com.angellight.spacegame.world;

import java.util.Objects;

import com.angellight.engine.Registry;
import com.angellight.spacegame.Identification;
import com.angellight.spacegame.IDGenerator;
import com.angellight.spacegame.math.Vec2;
import com.angellight.spacegame.physics.PhysicsRegistry;
import com.angellight.spacegame.serialization.SerializationBuffer;
import com.angellight.spacegame.serialization.Storable;
import com.angellight.spacegame.serialization.DataNode;
import com.angellight.spacegame.serialization.SerializationCodec;

/** Owns celestial entities and registers their physical components for simulation. */
public class Universe implements Identification, Storable<Universe> {
    private static final Codec CODEC = new Codec();
    private final long id;
    private final IDGenerator identification;
    private final PhysicsRegistry physicsRegistry;
    private final Registry<CelestialBody> registeredBodies = new Registry<>();
    /** Live, read-only iteration over celestial entities owned by this universe. */
    public final Iterable<CelestialBody> bodies = registeredBodies;

    /**
     * Creates an empty universe backed by the supplied identity allocator and physics registry.
     *
     * @param identification state-owned allocator for persistent IDs
     * @param physicsRegistry authoritative registry in which owned celestial bodies participate in simulation
     */
    public Universe(IDGenerator identification, PhysicsRegistry physicsRegistry) {
        this.identification = Objects.requireNonNull(identification, "identification");
        this.physicsRegistry = Objects.requireNonNull(physicsRegistry, "physicsRegistry");
        requireSharedIdentification();
        id = identification.nextID();
    }

    private Universe(IDGenerator identification, PhysicsRegistry physicsRegistry, long id) {
        this.identification = Objects.requireNonNull(identification, "identification");
        this.physicsRegistry = Objects.requireNonNull(physicsRegistry, "physicsRegistry");
        requireSharedIdentification();
        this.id = identification.requireIssued(id);
    }

    private void requireSharedIdentification() {
        if (physicsRegistry.getIdentification() != identification) {
            throw new IllegalArgumentException("Universe and physics registry must share an IDGenerator");
        }
    }

    /**
     * Exposes the allocator used by this universe and its members.
     *
     * @return state-owned persistent ID allocator
     */
    public final IDGenerator getIdentification() { return identification; }

    /** {@return the authoritative physics registry used when celestial entities are spawned} */
    public final PhysicsRegistry getPhysicsRegistry() { return physicsRegistry; }

    @Override
    public final long getID() { return id; }

    /**
     * Claims a celestial entity and registers its physical component exactly once.
     * Repeated spawning into this universe is safe; a different universe cannot claim the same entity.
     *
     * @param body unclaimed celestial entity, or an existing member of this universe
     * @return the registered celestial entity
     * @throws IllegalArgumentException if the entity uses a different ID allocator
     * @throws IllegalStateException if the entity already belongs to another universe
     */
    public CelestialBody spawn(CelestialBody body) {
        Objects.requireNonNull(body, "body cannot be null");
        if (body.getIdentification() != identification) {
            throw new IllegalArgumentException("Celestial body and universe must share an IDGenerator");
        }
        body.claimUniverse(this);
        registeredBodies.add(body);
        physicsRegistry.bodies.add(body.physicalBody);
        return body;
    }

    /**
     * Finds the nearest celestial surface using live positions and geometric radii.
     * Signed surface distance favors a containing body; ties retain registration order.
     * Returns null in an empty universe. This query changes no world state.
     *
     * @param position query point in inertial universe coordinates, in meters
     * @return nearest celestial body by surface distance, or {@code null} if the universe is empty
     */
    public CelestialBody findNearestBody(Vec2 position) {
        Objects.requireNonNull(position, "position");
        CelestialBody nearest = null;
        double nearestDistance = Double.POSITIVE_INFINITY;
        for (CelestialBody body : bodies) {
            Vec2 center = body.physicalBody.getPosition();
            double radius = body.getRadius();
            double distance = Math.hypot(position.x - center.x, position.y - center.y) - radius;
            if (nearest == null || distance < nearestDistance) {
                nearest = body;
                nearestDistance = distance;
            }
        }
        return nearest;
    }

    /** Prepares forces for owned celestial entities before the shared physics phase. */
    public void updateForces() {
        for (CelestialBody body : bodies) {
            body.updateForces();
        }
    }

    @Override
    public SerializationCodec<Universe> getCodec() { return CODEC; }

    /** Serializes direct entity ownership; physical definitions remain in the enclosing state. */
    public static final class Codec implements SerializationCodec<Universe> {
        @Override
        public SerializationBuffer serialize(Universe object) {
            if (object.getClass() != Universe.class) {
                throw new IllegalArgumentException("Unsupported Universe subtype: " + object.getClass().getName());
            }
            SerializationBuffer data = new SerializationBuffer();
            data.put("ID", object.id);
            data.put("PhysicsRegistryID", object.physicsRegistry.getID());
            data.put("CelestialBodies", object.registeredBodies);
            return data;
        }

        @Override
        public Universe deserialize(DataNode data) {
            long id = data.get("ID").asLong();
            IDGenerator identification = data.context().requireService(IDGenerator.class);
            PhysicsRegistry physics = data.context().require(data.get("PhysicsRegistryID").asLong(), PhysicsRegistry.class);
            Universe universe = new Universe(identification, physics, id);
            data.context().define(id, universe);
            for (DataNode entry : data.get("CelestialBodies").entries()) {
                CelestialBody body = entry.asObject(CelestialBody.class);
                if (body.getUniverse() != universe) {
                    throw new IllegalArgumentException("Celestial body's universe does not match its containing universe: " + body.getID());
                }
                if (!universe.registeredBodies.add(body)) {
                    throw new IllegalArgumentException("Duplicate universe body: " + body.getID());
                }
            }
            return universe;
        }
    }
}
