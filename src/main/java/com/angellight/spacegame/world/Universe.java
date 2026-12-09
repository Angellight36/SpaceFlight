package com.angellight.spacegame.world;

import com.angellight.engine.Registry;
import com.angellight.spacegame.Identification;
import com.angellight.spacegame.IDGenerator;
import com.angellight.spacegame.math.Vec2;
import com.angellight.spacegame.physics.Collider;
import com.angellight.spacegame.serialization.SerializationBuffer;
import com.angellight.spacegame.serialization.Storable;
import com.angellight.spacegame.serialization.DataNode;
import com.angellight.spacegame.serialization.SerializationCodec;

/** Owns star systems and delegates their force preparation before the physics phase. */
public class Universe implements Identification, Storable<Universe> {
    private static final Codec CODEC = new Codec();
    private final long id;
    private final IDGenerator identification;
    /** Live registry of star systems owned by this universe. */
    public final Registry<StarSystem> starSystems = new Registry<>();

    /**
     * Creates an empty celestial hierarchy backed by the game state's allocator.
     *
     * @param identification state-owned allocator for persistent IDs
     */
    public Universe(IDGenerator identification) {
        this.identification = java.util.Objects.requireNonNull(identification, "identification");
        id = identification.nextID();
    }

    private Universe(IDGenerator identification, long id) {
        this.identification = java.util.Objects.requireNonNull(identification, "identification");
        this.id = identification.requireIssued(id);
    }

    /**
     * Exposes the allocator used by this hierarchy and its systems.
     *
     * @return state-owned persistent ID allocator
     */
    public final IDGenerator getIdentification() { return identification; }

    @Override
    public final long getID() { return id; }

    /**
     * Finds the nearest celestial surface across all systems, using live double
     * positions and collider radii (geometric radius when collisions are disabled).
     * Signed surface distance favors a containing body; ties retain registration
     * order. Returns null in an empty universe. This query changes no world state.
     *
     * @param position query point in inertial universe coordinates, in meters
     * @return nearest celestial body by surface distance, or {@code null} if the hierarchy is empty
     */
    public CelestialBody findNearestBody(Vec2 position) {
        java.util.Objects.requireNonNull(position, "position");
        CelestialBody nearest = null;
        double nearestDistance = Double.POSITIVE_INFINITY;
        for (StarSystem system : starSystems) {
            for (CelestialBody body : system.bodies) {
                Vec2 center = body.physicalBody.getPosition();
                Collider collider = body.physicalBody.getCollider();
                double radius = collider == null ? body.getRadius() : collider.getRadius();
                double distance = Math.hypot(position.x - center.x, position.y - center.y) - radius;
                if (nearest == null || distance < nearestDistance) {
                    nearest = body;
                    nearestDistance = distance;
                }
            }
        }
        return nearest;
    }

    /** Prepares forces throughout the owned hierarchy without integrating or rendering it. */
    public void updateForces() {
        for (StarSystem starSystem : starSystems) {
            starSystem.updateForces();
        }
    }

    @Override
    public SerializationCodec<Universe> getCodec() { return CODEC; }

    /** Serializes the hierarchy; referenced physical objects are resolved by the enclosing load context. */
    public static final class Codec implements SerializationCodec<Universe> {
        @Override
        public SerializationBuffer serialize(Universe object) {
            if (object.getClass() != Universe.class) {
                throw new IllegalArgumentException("Unsupported Universe subtype: " + object.getClass().getName());
            }
            SerializationBuffer data = new SerializationBuffer();
            data.put("ID", object.id);
            data.put("StarSystems", object.starSystems);
            return data;
        }

        @Override
        public Universe deserialize(DataNode data) {
            long id = data.get("ID").asLong();
            IDGenerator identification = data.context().requireService(IDGenerator.class);
            Universe universe = new Universe(identification, id);
            data.context().define(id, universe);
            for (DataNode entry : data.get("StarSystems").entries()) universe.starSystems.add(entry.asObject(StarSystem.class));
            return universe;
        }
    }
}
