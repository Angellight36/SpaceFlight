package com.angellight.spacegame.world;

import java.util.Objects;

import com.angellight.engine.Registry;
import com.angellight.engine.render.Renderable;
import com.angellight.spacegame.Identification;
import com.angellight.spacegame.IDGenerator;
import com.angellight.spacegame.physics.PhysicsRegistry;
import com.angellight.spacegame.client.render.RenderableRegistry;
import com.angellight.spacegame.serialization.SerializationBuffer;
import com.angellight.spacegame.serialization.Storable;
import com.angellight.spacegame.serialization.DataNode;
import com.angellight.spacegame.serialization.SerializationCodec;

/**
 * Owns celestial bodies and delegates their force preparation. Spawning adds
 * hierarchy membership and registers the same physical state. Client visuals are
 * bound separately, with the two-registry constructor retained for legacy callers.
 * Body iteration is read-only so spawning cannot
 * bypass the single-system ownership check.
 */
public class StarSystem implements Identification, Storable<StarSystem> {
    private static final Codec CODEC = new Codec();
    private final long id;
    private final IDGenerator identification;
    private final Registry<CelestialBody> registeredBodies = new Registry<>();
    /** Live, read-only iteration over bodies spawned into this system. */
    public final Iterable<CelestialBody> bodies = registeredBodies;
    private final PhysicsRegistry physicsRegistry;
    private final RenderableRegistry renderables;

    /**
     * Uses only physical registration; a client can bind the existing visual views separately.
     *
     * @param identification state-owned allocator for persistent IDs
     * @param physicsRegistry authoritative registry in which celestial bodies are registered
     */
    public StarSystem(IDGenerator identification, PhysicsRegistry physicsRegistry) {
        this.identification = Objects.requireNonNull(identification, "identification");
        if (physicsRegistry.getIdentification() != identification) {
            throw new IllegalArgumentException("Star system and physics registry must share an IDGenerator");
        }
        id = identification.nextID();
        this.physicsRegistry = Objects.requireNonNull(physicsRegistry, "physicsRegistry");
        this.renderables = null;
    }

    /**
     * Shared physical destination, used to validate a hierarchy adopted by GameState.
     *
     * @return authoritative physical registry shared with the containing state
     */
    public PhysicsRegistry getPhysicsRegistry() {
        return physicsRegistry;
    }

    @Override
    public final long getID() {
        return id;
    }

    /**
     * Uses the existing shared registries for bodies spawned into this system.
     *
     * @param identification state-owned allocator for persistent IDs
     * @param physicsRegistry authoritative registry in which celestial bodies are registered
     * @param renderables client render registry for bodies created in this world
     */
    public StarSystem(IDGenerator identification, PhysicsRegistry physicsRegistry, RenderableRegistry renderables) {
        this.identification = Objects.requireNonNull(identification, "identification");
        if (physicsRegistry.getIdentification() != identification) {
            throw new IllegalArgumentException("Star system and physics registry must share an IDGenerator");
        }
        id = identification.nextID();
        this.physicsRegistry = Objects.requireNonNull(physicsRegistry, "physicsRegistry cannot be null");
        this.renderables = Objects.requireNonNull(renderables, "renderables cannot be null");
    }

    private StarSystem(IDGenerator identification, PhysicsRegistry physicsRegistry, long id) {
        this.identification = Objects.requireNonNull(identification, "identification");
        if (physicsRegistry.getIdentification() != identification) {
            throw new IllegalArgumentException("Star system and physics registry must share an IDGenerator");
        }
        this.id = identification.requireIssued(id);
        this.physicsRegistry = Objects.requireNonNull(physicsRegistry, "physicsRegistry");
        this.renderables = null;
    }

    /**
     * Exposes the allocator shared with this system's members.
     *
     * @return state-owned persistent ID allocator
     */
    public final IDGenerator getIdentification() { return identification; }

    /**
     * Claims and registers a body and its components. Repeated spawning into this
     * system is safe; a different owner is rejected before registration changes.
     *
     * @param body unclaimed body, or an existing member of this same system, using the shared allocator
     * @return the registered celestial entity
     * @throws IllegalStateException if the body already belongs to another system
     * @throws IllegalArgumentException if the body and system use different allocators
     */
    public CelestialBody spawn(CelestialBody body) {
        Objects.requireNonNull(body, "body cannot be null");
        if (body.getIdentification() != identification) {
            throw new IllegalArgumentException("Celestial body and system must share an IDGenerator");
        }
        body.claimSystem(this);
        registeredBodies.add(body);
        physicsRegistry.bodies.add(body.physicalBody);
        if (renderables != null) {
            for (Renderable renderable : body.renderables)
                renderables.add(renderable);
        }
        return body;
    }

    /**
     * Prepares each owned body's forces. Shared gravity and physics integration
     * run in their own phases over the physical registry.
     */
    public void updateForces() {
        for (CelestialBody body : bodies) {
            body.updateForces();
        }
    }

    @Override
    public SerializationCodec<StarSystem> getCodec() {
        return CODEC;
    }

    /** Restores ownership separately from the already reconstructed physical registry membership. */
    public static final class Codec implements SerializationCodec<StarSystem> {
        @Override
        public SerializationBuffer serialize(StarSystem object) {
            if (object.getClass() != StarSystem.class) {
                throw new IllegalArgumentException("Unsupported StarSystem subtype: " + object.getClass().getName());
            }
            SerializationBuffer data = new SerializationBuffer();
            data.put("ID", object.id);
            data.put("Bodies", object.registeredBodies);
            data.put("PhysicsRegistryID", object.physicsRegistry.getID());
            return data;
        }

        @Override
        public StarSystem deserialize(DataNode data) {
            long id = data.get("ID").asLong();
            PhysicsRegistry physics = data.context().require(data.get("PhysicsRegistryID").asLong(), PhysicsRegistry.class);
            IDGenerator identification = data.context().requireService(IDGenerator.class);
            StarSystem system = new StarSystem(identification, physics, id);
            data.context().define(id, system);
            for (DataNode entry : data.get("Bodies").entries()) {
                CelestialBody body = entry.asObject(CelestialBody.class);
                if (body.getStarSystem() != system) {
                    throw new IllegalArgumentException("Celestial body's system does not match containing system: " + body.getID());
                }
                if (!system.registeredBodies.add(body)) {
                    throw new IllegalArgumentException("Duplicate system body: " + body.getID());
                }
            }
            return system;
        }
    }
}
