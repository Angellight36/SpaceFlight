package com.angellight.spacegame.world;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import com.angellight.spacegame.ID;
import com.angellight.spacegame.IDGenerator;
import com.angellight.spacegame.IdentityRegistry;
import com.angellight.spacegame.Identification;
import com.angellight.spacegame.Registry;
import com.angellight.spacegame.collision.Collidable;
import com.angellight.spacegame.collision.Collider;
import com.angellight.spacegame.math.Quaternion;
import com.angellight.spacegame.math.Vec3;
import com.angellight.spacegame.physics.FrameHierarchy;
import com.angellight.spacegame.physics.ImmutableReferenceFrame;
import com.angellight.spacegame.physics.PhysicalBody;
import com.angellight.spacegame.physics.ReferenceFrameTransform;
import com.angellight.spacegame.serialization.DataNode;
import com.angellight.spacegame.serialization.SerializationBuffer;
import com.angellight.spacegame.serialization.SerializationCodec;
import com.angellight.spacegame.serialization.Storable;

/** Root reference frame and owner of the simulation's celestial entities. */
public final class Universe implements ImmutableReferenceFrame, Storable<Universe> {
    private static final Codec CODEC = new Codec();
    private final ID id;
    private final FrameHierarchy frameHierarchy = new FrameHierarchy();
    private final IDGenerator identification;
    private final IdentityRegistry identities;
    private final Registry<CelestialBody> registeredBodies;
    private final Registry<PhysicalBody> physicsRegistry;
    private final Registry<Collidable> collidables;

    public Universe(IDGenerator identification, IdentityRegistry identities, Registry<CelestialBody> registeredBodies, Registry<PhysicalBody> physicsRegistry, Registry<Collidable> collidables) {
        this.identification = Objects.requireNonNull(identification, "identification");
        this.identities = Objects.requireNonNull(identities, "identities");
        this.registeredBodies = Objects.requireNonNull(registeredBodies, "registeredBodies");
        this.physicsRegistry = Objects.requireNonNull(physicsRegistry, "physicsRegistry");
        this.collidables = Objects.requireNonNull(collidables, "collidables");
        id = new ID(identification.nextID());
        identities.register(this);
    }

    private Universe(IDGenerator identification, IdentityRegistry identities, Registry<CelestialBody> registeredBodies, Registry<PhysicalBody> physicsRegistry, Registry<Collidable> collidables, long restoredID) {
        this.identification = Objects.requireNonNull(identification, "identification");
        this.identities = Objects.requireNonNull(identities, "identities");
        this.registeredBodies = Objects.requireNonNull(registeredBodies, "registeredBodies");
        this.physicsRegistry = Objects.requireNonNull(physicsRegistry, "physicsRegistry");
        this.collidables = Objects.requireNonNull(collidables, "collidables");
        id = new ID(identification.requireIssued(restoredID));
        identities.register(this);
    }

    /** {@return the state-owned identity allocator} */
    public IDGenerator getIdentification() {
        return identification;
    }

    /** {@return the identity resolver used by frame transformations} */
    public IdentityRegistry getIdentityRegistry() {
        return identities;
    }

    /** {@return the typed physical-body registry associated with this world} */
    public Registry<PhysicalBody> getPhysicalBodyRegistry() {
        return physicsRegistry;
    }

    /** {@return the explicit collision-participant registry shared by this game state} */
    public Registry<Collidable> getCollidableRegistry() {
        return collidables;
    }

    /** Live ordered membership of celestial entities directly owned by the universe. */
    public final Iterable<CelestialBody> bodies = new BodyView(this);

    @Override
    public ID getID() {
        return id;
    }

    @Override
    public FrameHierarchy getFrameHierarchy() {
        return frameHierarchy;
    }

    @Override
    public Vec3 getPosition() {
        return new Vec3(0, 0, 0);
    }

    @Override
    public void getPosition(Vec3 output) {
        output.x = 0;
        output.y = 0;
        output.z = 0;
    }

    @Override
    public Quaternion getOrientation() {
        return new Quaternion();
    }

    @Override
    public void getOrientation(Quaternion output) {
        output.set(0, 0, 0, 1);
    }

    @Override
    public void getVelocity(Vec3 output) {
        output.x = 0;
        output.y = 0;
        output.z = 0;
    }

    @Override
    public void getAcceleration(Vec3 output) {
        output.x = 0;
        output.y = 0;
        output.z = 0;
    }

    /** Validates ownership and destination types, then registers one body in the universe and physics view. */
    public CelestialBody spawn(CelestialBody body) {
        Objects.requireNonNull(body, "body");
        if (body.getUniverse() != null && body.getUniverse() != this) {
            throw new IllegalStateException("Celestial body already belongs to another universe");
        }
        if (body.getIdentification() != identification) {
            throw new IllegalArgumentException("Celestial body and universe must share an ID allocator");
        }
        registeredBodies.requireCompatible(body);
        physicsRegistry.requireCompatible(body);
        collidables.requireCompatible(body);
        identities.requireAvailable(body);
        ID parentID = body.getParentID() == null ? id : body.getParentID();
        ImmutableReferenceFrame parent = identities.require(parentID, ImmutableReferenceFrame.class);
        if (ReferenceFrameTransform.rootOf(parent, identities) != this) {
            throw new IllegalArgumentException("Celestial body parent must belong to this universe");
        }
        identities.register(body);
        body.setParentIDRaw(parentID, identities);
        body.claimUniverse(this);
        body.spawn(registeredBodies, physicsRegistry);
        return body;
    }

    /** Explicitly enrolls one owned celestial body in collision detection. */
    public boolean registerForCollision(CelestialBody body) {
        Objects.requireNonNull(body, "body");
        if (body.getUniverse() != this || !registeredBodies.contains(body)) {
            throw new IllegalArgumentException("Register the celestial body with this universe before enabling collision participation");
        }
        Collider collider = Objects.requireNonNull(body.getCollider(), "collider");
        Objects.requireNonNull(collider.getGeometry(), "collider geometry");
        boolean wasRegistered = collidables.contains(body);
        collidables.add(body);
        return !wasRegistered;
    }

    /** Removes only collision participation; celestial ownership and physics membership remain active. */
    public boolean unregisterFromCollision(CelestialBody body) {
        Objects.requireNonNull(body, "body");
        if (body.getUniverse() != this || !registeredBodies.contains(body) || !collidables.contains(body)) {
            return false;
        }
        collidables.remove(body);
        return true;
    }

    /** Finds the celestial surface nearest a point in inertial universe coordinates. */
    public CelestialBody findNearestBody(Vec3 position) {
        Objects.requireNonNull(position, "position");
        CelestialBody nearest = null;
        double nearestDistance = Double.POSITIVE_INFINITY;
        for (CelestialBody body : registeredBodies) {
            Vec3 center = body.getUniversePosition();
            double distance = com.angellight.spacegame.math.VectorMath.distance(position, center) - body.getRadius();
            if (nearest == null || distance < nearestDistance) {
                nearest = body;
                nearestDistance = distance;
            }
        }
        return nearest;
    }

    public void updateForces() {
        for (CelestialBody body : registeredBodies) {
            body.updateForces();
        }
    }

    @Override
    public SerializationCodec<Universe> getCodec() {
        return CODEC;
    }

    public static final class Codec implements SerializationCodec<Universe> {
        @Override
        public SerializationBuffer serialize(Universe universe) {
            SerializationBuffer data = new SerializationBuffer();
            data.put("ID", universe.id.getValue());
            data.put("CelestialBodies", universe.registeredBodies);
            List<Long> collision = new ArrayList<>();
            for (CelestialBody body : universe.registeredBodies) {
                if (universe.collidables.contains(body)) collision.add(body.getID().getValue());
            }
            data.putIDs("CollisionBodies", collision);
            return data;
        }

        @Override
        public Universe deserialize(DataNode data) {
            IDGenerator identification = data.context().requireService(IDGenerator.class);
            IdentityRegistry identities = data.context().requireService(IdentityRegistry.class);
            Registry<CelestialBody> bodies = new Registry<>(CelestialBody.class);
            Registry<PhysicalBody> physics = new Registry<>(PhysicalBody.class);
            Registry<Collidable> collidables = new Registry<>(Collidable.class);
            Universe universe = new Universe(identification, identities, bodies, physics, collidables, data.get("ID").asLong());
            data.context().define(universe.getID().getValue(), universe);
            List<CelestialBody> restoredBodies = new ArrayList<>();
            for (DataNode entry : data.get("CelestialBodies").entries()) {
                CelestialBody body = entry.asObject(CelestialBody.class);
                if (body.getUniverse() != universe) {
                    throw new IllegalArgumentException("Celestial body's universe does not match its containing universe: " + body.getID());
                }
                restoredBodies.add(body);
            }
            for (CelestialBody body : restoredBodies) {
                identities.register(body);
            }
            FrameHierarchy.restoreTree(universe, restoredBodies, identities);
            for (CelestialBody body : restoredBodies) {
                body.spawn(bodies, physics);
            }
            DataNode collision = data.children().get("CollisionBodies");
            if (collision != null) {
                for (DataNode entry : collision.entries()) {
                    CelestialBody body = identities.require(new ID(entry.asLong()), CelestialBody.class);
                    if (!universe.registerForCollision(body)) throw new IllegalArgumentException("Duplicate celestial collision registration");
                }
            }
            return universe;
        }
    }

    private static final class BodyView implements Iterable<CelestialBody> {
        private final Universe universe;

        private BodyView(Universe universe) {
            this.universe = universe;
        }

        @Override
        public java.util.Iterator<CelestialBody> iterator() {
            return universe.registeredBodies.iterator();
        }
    }
}
