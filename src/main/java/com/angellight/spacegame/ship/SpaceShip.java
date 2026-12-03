package com.angellight.spacegame.ship;

import com.angellight.engine.render.Renderable;
import com.angellight.spacegame.Identification;
import com.angellight.spacegame.IDGenerator;
import com.angellight.spacegame.physics.PhysicalBody;
import com.angellight.spacegame.physics.CircleCollider;
import com.angellight.spacegame.physics.PhysicsRegistry;
import com.angellight.spacegame.render.RenderableRegistry;
import com.angellight.spacegame.render.ShipRenderable;
import com.angellight.spacegame.serialization.SerializationBuffer;
import com.angellight.spacegame.serialization.Storable;
import com.angellight.spacegame.serialization.DataNode;
import com.angellight.spacegame.serialization.SerializationCodec;
import com.angellight.spacegame.math.Angle2D;
import com.angellight.spacegame.math.Vec2;

/** Owns ship state, a configurable circular collision proxy, and force preparation from device-independent intent. */
public class SpaceShip implements SpaceShipView, Identification, Storable<SpaceShip> {
    private static final Codec CODEC = new Codec();
    private final long id;
    private final IDGenerator identification;
    private final PhysicsRegistry physicsRegistry;
    private final RenderableRegistry renderables;
    /** Placeholder mass is 1 kg until construction determines the ship's actual mass. */
    public final PhysicalBody physicalBody;

    /** Derived client view of this ship's physical state; not authoritative state to serialize. */
    public final Renderable renderable;

    /** Creates the same ship without registering any client visuals; physics is registered explicitly by spawn/state. */
    public SpaceShip(IDGenerator identification, PhysicsRegistry physicsRegistry) {
        this(identification, physicsRegistry, null, identification.nextID(), new PhysicalBody(identification, 1), true);
    }

    public SpaceShip(IDGenerator identification, PhysicsRegistry physicsRegistry, RenderableRegistry renderables) {
        this(identification, physicsRegistry, renderables, identification.nextID(), new PhysicalBody(identification, 1), true);
    }

    private SpaceShip(IDGenerator identification, PhysicsRegistry physicsRegistry, RenderableRegistry renderables, long id, PhysicalBody physicalBody, boolean defaultCollider) {
        this.identification = java.util.Objects.requireNonNull(identification, "identification");
        this.id = id;
        this.physicsRegistry = java.util.Objects.requireNonNull(physicsRegistry, "physicsRegistry");
        if (physicsRegistry.getIdentification() != identification || physicalBody.getIdentification() != identification) throw new IllegalArgumentException("Spacecraft, body and registry must share an IDGenerator");
        this.renderables = renderables;
        this.physicalBody = java.util.Objects.requireNonNull(physicalBody, "physicalBody");
        if (defaultCollider) physicalBody.setCollider(new CircleCollider(0.5));
        renderable = new ShipRenderable(physicalBody.getPositionView(), physicalBody.getHeadingRef());
    }

    /** Registers physics and any legacy visual sink; GameState adds authoritative spacecraft membership and WorldPresentation binds client visuals. */
    public SpaceShip spawn() {
        physicsRegistry.bodies.add(physicalBody);
        if (renderables != null)
            renderables.add(renderable, true);
        return this;
    }

    /** Authoritative registration destination, used to reject binding this component to a competing state registry. */
    public PhysicsRegistry getPhysicsRegistry() {
        return physicsRegistry;
    }

    public final IDGenerator getIdentification() { return identification; }

    @Override
    public final long getID() {
        return id;
    }

    @Override
    public Vec2 getPositionView() {
        return physicalBody.getPosition();
    }

    @Override
    public Angle2D getHeading() {
        return physicalBody.getHeading();
    }

    /** Prepares ship forces; only the physics phase advances physical state. */
    public void updateForces(SpaceShipIntent intent) {
        Vec2 offset = physicalBody.getHeadingRef().rotate(intent.getOffset());
        Vec2 force = intent.getForce();

        physicalBody.addForce(force, offset);
    }

    @Override
    public SerializationCodec<SpaceShip> getCodec() {
        return CODEC;
    }

    /** Stores the craft's identity and references to the shared registry and body. */
    public static final class Codec implements SerializationCodec<SpaceShip> {
        @Override
        public SerializationBuffer serialize(SpaceShip object) {
            if (object.getClass() != SpaceShip.class) throw new IllegalArgumentException("Unsupported SpaceShip subtype: " + object.getClass().getName());
            SerializationBuffer data = new SerializationBuffer();
            data.put("ID", object.id);
            data.put("PhysicsRegistryID", object.physicsRegistry.getID());
            data.put("PhysicalBodyID", object.physicalBody.getID());
            return data;
        }

        @Override
        public SpaceShip deserialize(DataNode data) {
            long id = data.get("ID").asLong();
            PhysicsRegistry registry = data.context().require(data.get("PhysicsRegistryID").asLong(), PhysicsRegistry.class);
            PhysicalBody body = data.context().require(data.get("PhysicalBodyID").asLong(), PhysicalBody.class);
            data.context().claimOwnership(body.getID());
            IDGenerator identification = data.context().requireService(IDGenerator.class);
            SpaceShip ship = new SpaceShip(identification, registry, null, identification.requireIssued(id), body, false);
            return data.context().define(id, ship);
        }
    }

}
