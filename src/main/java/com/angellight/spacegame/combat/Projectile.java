package com.angellight.spacegame.combat;

// TODO [DAMAGE-REWORK] Review this code when reworking damage and collision results.

import java.util.Objects;

import com.angellight.spacegame.IDGenerator;
import com.angellight.spacegame.Identification;
import com.angellight.spacegame.geometry.Circle;
import com.angellight.spacegame.physics.Collider;
import com.angellight.spacegame.physics.PhysicalBody;
import com.angellight.spacegame.physics.PhysicsRegistry;
import com.angellight.spacegame.physics.StructuralMaterials;
import com.angellight.spacegame.serialization.DataNode;
import com.angellight.spacegame.serialization.SerializationBuffer;
import com.angellight.spacegame.serialization.SerializationCodec;
import com.angellight.spacegame.serialization.Storable;

/** Owns the physical and finite-lifetime state of a temporary fixed-launch projectile. */
public final class Projectile implements Identification, Storable<Projectile> {
    private static final Codec CODEC = new Codec();
    private final long id;
    private final PhysicsRegistry physicsRegistry;
    private final PhysicalBody physicalBody;
    private double ageSeconds;

    /** Creates an unregistered projectile body for the server launcher. */
    Projectile(IDGenerator identification, PhysicsRegistry registry, double mass, double radius) {
        this(identification, registry, identification.nextID(), new PhysicalBody(identification, mass), 0);
        physicalBody.setCollider(new Collider(new Circle(radius)));
        physicalBody.setMassGeometry(new Circle(radius));
    }

    private Projectile(IDGenerator identification, PhysicsRegistry registry, long id, PhysicalBody physicalBody, double ageSeconds) {
        Objects.requireNonNull(identification, "identification");
        Objects.requireNonNull(registry, "registry");
        if (registry.getIdentification() != identification || physicalBody.getIdentification() != identification) {
            throw new IllegalArgumentException("Projectile, body and registry must share an IDGenerator");
        }
        if (!Double.isFinite(ageSeconds) || ageSeconds < 0) {
            throw new IllegalArgumentException("Projectile age must be finite and nonnegative");
        }
        this.id = id;
        this.physicsRegistry = registry;
        this.physicalBody = Objects.requireNonNull(physicalBody, "physicalBody");
        this.ageSeconds = ageSeconds;
        StructuralMaterials.configureProjectile(this.physicalBody);
    }

    /** Returns the projectile's persistent identity. */
    @Override public long getID() { return id; }
    /** {@return the registry responsible for integrating the projectile body} */
    public PhysicsRegistry getPhysicsRegistry() { return physicsRegistry; }
    /** {@return the authoritative physical body associated with this projectile} */
    public PhysicalBody getPhysicalBody() { return physicalBody; }
    /** {@return the projectile's simulated age in seconds} */
    public double getAgeSeconds() { return ageSeconds; }
    /**
     * Adds a finite, nonnegative duration to the projectile's simulated age.
     *
     * @param seconds simulated seconds elapsed since the previous age update
     */
    public void advanceAge(double seconds) {
        if (!Double.isFinite(seconds) || seconds < 0) {
            throw new IllegalArgumentException("Projectile age increment must be finite and nonnegative");
        }
        ageSeconds += seconds;
    }
    @Override public SerializationCodec<Projectile> getCodec() { return CODEC; }

    /** Stores projectile identity, its shared physical body reference and simulated age. */
    public static final class Codec implements SerializationCodec<Projectile> {
        @Override public SerializationBuffer serialize(Projectile projectile) {
            SerializationBuffer data = new SerializationBuffer();
            data.put("ID", projectile.id);
            data.put("PhysicalBodyID", projectile.physicalBody.getID());
            data.put("PhysicsRegistryID", projectile.physicsRegistry.getID());
            data.put("AgeSeconds", projectile.ageSeconds);
            return data;
        }

        @Override public Projectile deserialize(DataNode data) {
            long id = data.get("ID").asLong();
            long bodyID = data.get("PhysicalBodyID").asLong();
            IDGenerator identification = data.context().requireService(IDGenerator.class);
            PhysicsRegistry registry = data.context().require(data.get("PhysicsRegistryID").asLong(), PhysicsRegistry.class);
            PhysicalBody body = data.context().require(bodyID, PhysicalBody.class);
            data.context().claimOwnership(bodyID);
            if (body.getCollider() == null || !(body.getCollider().getGeometry() instanceof Circle)) {
                throw new IllegalArgumentException("Projectile requires a circular collider");
            }
            return data.context().define(id, new Projectile(identification, registry, identification.requireIssued(id), body, data.get("AgeSeconds").asDouble()));
        }
    }
}
