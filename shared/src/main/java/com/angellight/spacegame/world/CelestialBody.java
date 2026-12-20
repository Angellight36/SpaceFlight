package com.angellight.spacegame.world;

import java.util.Objects;

import com.angellight.spacegame.ID;
import com.angellight.spacegame.IDGenerator;
import com.angellight.spacegame.IdentityRegistry;
import com.angellight.spacegame.collision.Collidable;
import com.angellight.spacegame.collision.Collider;
import com.angellight.spacegame.geometry.Sphere;
import com.angellight.spacegame.geometry.Geometry;
import com.angellight.spacegame.geometry.GeometryCodec;
import com.angellight.spacegame.math.Quaternion;
import com.angellight.spacegame.math.InertiaTensor;
import com.angellight.spacegame.math.Vec3;
import com.angellight.spacegame.physics.AbstractPhysicalBody;
import com.angellight.spacegame.physics.FrameHierarchy;
import com.angellight.spacegame.serialization.DataNode;
import com.angellight.spacegame.serialization.SerializationBuffer;
import com.angellight.spacegame.serialization.SerializationCodec;
import com.angellight.spacegame.serialization.Storable;

/** A celestial entity whose single identity also identifies its physical frame and mass. */
public class CelestialBody extends AbstractPhysicalBody implements Storable<CelestialBody>, Collidable, Collider {
    private static final Codec CODEC = new Codec();

    /** Classification used by the current celestial appearance and world-generation presets. */
    public enum Kind {
        STAR,
        PLANET,
        ASTEROID,
        MOON
    }

    private final Kind kind;
    private final double radius;
    private final Sphere collisionGeometry;
    private Universe universe;

    public CelestialBody(IDGenerator identification, Kind kind, double mass, double radius) {
        super(identification, mass);
        this.kind = Objects.requireNonNull(kind, "kind");
        this.radius = requirePositiveFinite(radius, "radius");
        collisionGeometry = new Sphere(radius);
    }

    private CelestialBody(IDGenerator identification, Kind kind, double mass, double radius, long restoredID) {
        super(identification, mass, restoredID);
        this.kind = Objects.requireNonNull(kind, "kind");
        this.radius = requirePositiveFinite(radius, "radius");
        collisionGeometry = new Sphere(radius);
    }

    /** {@return this body's world-generation classification} */
    public Kind getKind() {
        return kind;
    }

    /** {@return the owning universe, or null before the body is spawned} */
    public Universe getUniverse() {
        return universe;
    }

    void claimUniverse(Universe universe) {
        Objects.requireNonNull(universe, "universe");
        if (this.universe != null && this.universe != universe) {
            throw new IllegalStateException("Celestial body already belongs to another universe");
        }
        this.universe = universe;
        bindIdentityRegistry(universe.getIdentityRegistry());
    }

    /** {@return geometric radius in meters} */
    public double getRadius() {
        return radius;
    }

    @Override
    public Collider getCollider() {
        return this;
    }

    @Override
    public Geometry getGeometry() {
        return collisionGeometry;
    }

    /** Prepares this body's forces before the shared physics phase. */
    public void updateForces() {
        // Celestial bodies currently have no non-gravitational force producers.
    }

    private static double requirePositiveFinite(double value, String property) {
        if (!Double.isFinite(value) || value <= 0) {
            throw new IllegalArgumentException(property + " must be positive and finite");
        }
        return value;
    }

    @Override
    public SerializationCodec<CelestialBody> getCodec() {
        return CODEC;
    }

    /** Stores celestial and physical state together so each entity has one serialized identity. */
    public static final class Codec implements SerializationCodec<CelestialBody> {
        @Override
        public SerializationBuffer serialize(CelestialBody body) {
            SerializationBuffer data = new SerializationBuffer();
            data.put("ID", body.getID().getValue());
            data.put("Kind", body.kind);
            data.put("Radius", body.radius);
            data.put("Mass", body.getMass());
            data.put("Inertia", body.getInertiaTensor());
            data.put("Position", body.getPosition());
            data.put("Orientation", body.getOrientation());
            data.put("Velocity", body.getVelocity());
            data.put("Acceleration", body.getAcceleration());
            data.put("AngularVelocity", body.getAngularVelocity());
            data.put("AngularAcceleration", body.getAngularAcceleration());
            data.put("CenterOfMass", body.getCenterOfMass());
            data.put("AccumulatedForce", body.getAccumulatedForce());
            data.put("AccumulatedTorque", body.getAccumulatedTorque());
            data.put("RestitutionCoefficient", body.getRestitutionCoefficient());
            data.put("FrictionCoefficient", body.getFrictionCoefficient());
            if (body.getMassGeometry() != null) {
                data.put("MassGeometry", GeometryCodec.INSTANCE.serialize(body.getMassGeometry()));
            }
            if (body.getParentID() == null) {
                data.putNull("ParentID");
            } else {
                data.put("ParentID", body.getParentID().getValue());
            }
            if (body.universe == null) {
                data.putNull("UniverseID");
            } else {
                data.put("UniverseID", body.universe.getID().getValue());
            }
            return data;
        }

        @Override
        public CelestialBody deserialize(DataNode data) {
            IDGenerator identification = data.context().requireService(IDGenerator.class);
            CelestialBody body = new CelestialBody(identification, data.get("Kind").asEnum(Kind.class), data.get("Mass").asDouble(), data.get("Radius").asDouble(), identification.requireIssued(data.get("ID").asLong()));
            body.setPosition(data.get("Position").asObject(Vec3.class));
            body.setOrientation(data.get("Orientation").asObject(Quaternion.class));
            body.setVelocity(data.get("Velocity").asObject(Vec3.class));
            body.setAcceleration(data.get("Acceleration").asObject(Vec3.class));
            body.setAngularVelocity(data.get("AngularVelocity").asObject(Vec3.class));
            body.setAngularAcceleration(data.get("AngularAcceleration").asObject(Vec3.class));
            if (data.children().containsKey("MassGeometry")) {
                body.setMassGeometry(data.get("MassGeometry").asObject(Geometry.class));
            }
            body.setInertiaTensor(data.get("Inertia").asObject(InertiaTensor.class));
            body.setRestoredCenterOfMass(data.get("CenterOfMass").asObject(Vec3.class));
            Vec3 accumulatedForce = data.get("AccumulatedForce").asObject(Vec3.class);
            Quaternion orientation = body.getOrientation();
            body.applyForce(orientation.inverseRotate(accumulatedForce));
            body.applyTorque(orientation.inverseRotate(data.get("AccumulatedTorque").asObject(Vec3.class)));
            body.setRestitutionCoefficient(data.get("RestitutionCoefficient").asDouble());
            body.setFrictionCoefficient(data.get("FrictionCoefficient").asDouble());
            if (!data.get("ParentID").isNull()) {
                FrameHierarchy.stageParentID(body, new ID(data.get("ParentID").asLong()), data.context().requireService(IdentityRegistry.class));
            }
            data.context().define(body.getID().getValue(), body);
            if (!data.get("UniverseID").isNull()) {
                body.claimUniverse(data.context().require(data.get("UniverseID").asLong(), Universe.class));
            }
            return body;
        }
    }

    private void setRestoredCenterOfMass(com.angellight.spacegame.math.Vec3 centerOfMass) {
        setCenterOfMass(centerOfMass);
    }
}
