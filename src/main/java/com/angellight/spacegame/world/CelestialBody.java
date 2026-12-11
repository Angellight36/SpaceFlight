package com.angellight.spacegame.world;

// TODO [DAMAGE-REWORK] Review this code when reworking damage and collision results.

import java.util.Objects;

import com.angellight.engine.Registry;
import com.angellight.engine.render.Renderable;
import com.angellight.spacegame.Identification;
import com.angellight.spacegame.IDGenerator;
import com.angellight.spacegame.physics.PhysicalBody;
import com.angellight.spacegame.physics.CircleCollider;
import com.angellight.spacegame.physics.StructuralMaterials;
import com.angellight.spacegame.client.render.BodyRenderable;
import com.angellight.spacegame.serialization.SerializationBuffer;
import com.angellight.spacegame.serialization.Storable;
import com.angellight.spacegame.serialization.DataNode;
import com.angellight.spacegame.serialization.SerializationCodec;

/**
 * Owns one celestial object's classification, geometry, and physical component.
 * Mass and motion live in PhysicalBody; celestial-specific systems will determine
 * the forces and mass changes applied to that component.
 */
public class CelestialBody implements Identification, Storable<CelestialBody> {
    private static final Codec CODEC = new Codec();
    private final long id;
    private final IDGenerator identification;

    /** Identifies the creation preset without selecting a different physics implementation. */
    public enum Kind {
        /** Stellar body using the star appearance and starter settings. */
        STAR,
        /** Planetary body using the planet appearance and starter settings. */
        PLANET,
        /** Asteroid using the small-body appearance and starter settings. */
        ASTEROID,
        /** Moon using the satellite appearance and starter settings. */
        MOON;
    }

    private final Kind kind;
    private final double radius;
    private StarSystem starSystem;
    /** Authoritative physical component owned by this celestial entity. */
    public final PhysicalBody physicalBody;
    /** Derived primary visual, centered on the owned body; not authoritative state to serialize. */
    public final BodyRenderable renderable;
    /** Owned visual components, including the primary body visual. */
    public final Registry<Renderable> renderables = new Registry<>();

    /**
     * Creates its own unregistered physical body; inertial mass is in kilograms and radius in meters.
     *
     * @param identification state-owned allocator for persistent IDs
     * @param kind classification used to configure the celestial body's appearance and material
     * @param mass inertial mass in kilograms
     * @param radius geometric radius in meters
     */
    public CelestialBody(IDGenerator identification, Kind kind, double mass, double radius) {
        this(identification, kind, new PhysicalBody(identification, mass), radius);
    }

    /**
     * Takes ownership of an unregistered physical component, allowing custom mass
     * getters. Supplies a radius-matched circle collider if none exists, retaining
     * an explicitly configured collider. The component must not be shared between entities.
     *
     * @param identification state-owned allocator for persistent IDs
     * @param kind classification used to configure the celestial body's appearance and material
     * @param physicalBody existing unregistered physical body to adopt as this body's owned component
     * @param radius geometric radius in meters
     */
    public CelestialBody(IDGenerator identification, Kind kind, PhysicalBody physicalBody, double radius) {
        this(identification, kind, physicalBody, radius, identification.nextID(), true);
    }

    private CelestialBody(IDGenerator identification, Kind kind, PhysicalBody physicalBody, double radius, long id, boolean defaultCollider) {
        this.identification = Objects.requireNonNull(identification, "identification");
        this.id = id;
        this.kind = Objects.requireNonNull(kind, "kind cannot be null");
        requirePositiveFinite(radius, "radius");
        this.radius = radius;
        this.physicalBody = Objects.requireNonNull(physicalBody, "physicalBody cannot be null");
        if (physicalBody.getIdentification() != identification) {
            throw new IllegalArgumentException("Celestial body and physical body must share an IDGenerator");
        }
        if (defaultCollider && physicalBody.getCollider() == null) {
            physicalBody.setCollider(new CircleCollider(radius));
        }
        renderable = new BodyRenderable(physicalBody.getPositionView(), radius, BodyRenderable.defaultColor(kind));
        renderables.add(renderable);
    }

    /**
     * Identifies the configured celestial category.
     *
     * @return category supplying the body's appearance and starter material
     */
    public Kind getKind() {
        return kind;
    }

    /**
     * Exposes the allocator shared by this entity and its physical component.
     *
     * @return state-owned persistent ID allocator
     */
    public final IDGenerator getIdentification() { return identification; }

    @Override
    public final long getID() {
        return id;
    }

    /** {@return the owning system, or null until this body is spawned} */
    public StarSystem getStarSystem() {
        return starSystem;
    }

    /** Records ownership for StarSystem.spawn without permitting automatic transfers. */
    void claimSystem(StarSystem starSystem) {
        Objects.requireNonNull(starSystem, "starSystem cannot be null");
        if (this.starSystem != null && this.starSystem != starSystem) {
            throw new IllegalStateException("Celestial body already belongs to another star system.");
        }
        this.starSystem = starSystem;
    }

    /** {@return the geometric radius in meters} */
    public double getRadius() {
        return radius;
    }

    /** Prepares this body's forces before the shared physics phase. */
    public void updateForces() {
        // TODO Prepare celestial-body forces once the simulation mechanics are defined.

    }

    private static void requirePositiveFinite(double value, String property) {
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException(property + " must be finite.");
        }
        if (value <= 0) {
            throw new IllegalArgumentException(property + " must be positive.");
        }
    }


    @Override
    public SerializationCodec<CelestialBody> getCodec() {
        return CODEC;
    }

    /** Stores the entity and refers to its separately defined physical component and owning system. */
    public static final class Codec implements SerializationCodec<CelestialBody> {
        @Override
        public SerializationBuffer serialize(CelestialBody object) {
            if (object.getClass() != CelestialBody.class) {
                throw new IllegalArgumentException("Unsupported CelestialBody subtype: " + object.getClass().getName());
            }
            SerializationBuffer data = new SerializationBuffer();
            data.put("ID", object.id);
            data.put("Kind", object.kind);
            data.put("radius", object.radius);
            if (object.starSystem == null) {
                data.putNull("StarSystemID");
            }
            else {
                data.put("StarSystemID", object.starSystem.getID());
            }
            data.put("PhysicalBodyID", object.physicalBody.getID());
            return data;
        }

        @Override
        public CelestialBody deserialize(DataNode data) {
            long id = data.get("ID").asLong();
            PhysicalBody physical = data.context().require(data.get("PhysicalBodyID").asLong(), PhysicalBody.class);
            data.context().claimOwnership(physical.getID());
            IDGenerator identification = data.context().requireService(IDGenerator.class);
            CelestialBody body = new CelestialBody(identification, data.get("Kind").asEnum(Kind.class), physical, data.get("radius").asDouble(), identification.requireIssued(id), false);
            StructuralMaterials.configureCelestial(body);
            data.context().define(id, body);
            if (!data.get("StarSystemID").isNull()) {
                body.claimSystem(data.context().require(data.get("StarSystemID").asLong(), StarSystem.class));
            }
            return body;
        }
    }
}
