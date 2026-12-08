package com.angellight.spacegame.ship;

import com.angellight.engine.render.Renderable;
import com.angellight.spacegame.Identification;
import com.angellight.spacegame.IDGenerator;
import com.angellight.spacegame.physics.PhysicalBody;
import com.angellight.spacegame.physics.Collider;
import com.angellight.spacegame.geometry.Geometry;
import com.angellight.spacegame.geometry.OrientedBox;
import com.angellight.spacegame.geometry.Point;
import java.util.List;
import com.angellight.spacegame.physics.PhysicsRegistry;
import com.angellight.spacegame.physics.StarterMaterials;
import com.angellight.spacegame.physics.StructuralMaterials;
import com.angellight.spacegame.physics.StructuralLoad;
import com.angellight.spacegame.render.RenderableRegistry;
import com.angellight.spacegame.render.ShipRenderable;
import com.angellight.spacegame.serialization.SerializationBuffer;
import com.angellight.spacegame.serialization.Storable;
import com.angellight.spacegame.serialization.DataNode;
import com.angellight.spacegame.serialization.SerializationCodec;
import com.angellight.spacegame.math.Angle2D;
import com.angellight.spacegame.math.Vec2;

/** Owns the spacecraft's physical body and mounted propulsion. */
public class SpaceShip implements SpaceShipView, Identification, Storable<SpaceShip> {
    public static final Geometry STARTER_GEOMETRY = new OrientedBox(0.5, 0.3);
    public static final double MAX_THRUST_NEWTONS = 5;
    private static final Codec CODEC = new Codec();
    private final long id;
    private final IDGenerator identification;
    private final PhysicsRegistry physicsRegistry;
    private final RenderableRegistry renderables;
    private boolean wreck;
    private final List<Thruster> thrusters = List.of(new Thruster(new Point(-0.4, 0.28), new Point(1, 0), MAX_THRUST_NEWTONS / 2), new Thruster(new Point(-0.4, -0.28), new Point(1, 0), MAX_THRUST_NEWTONS / 2));
    private final FlightController flightController;
    private final ThrusterAllocator thrusterAllocator = new ThrusterAllocator(thrusters);
    private final Vec2 thrust = new Vec2(0, 0);
    private final Vec2 preparedPropulsionForce = new Vec2(0, 0);
    private double structuralThrustMagnitude;
    private double structuralTorqueMagnitude;
    private double preparedPropulsionTorque;
    /** Placeholder mass is 1 kg until construction determines the ship's actual mass. */
    public final PhysicalBody physicalBody;

    /** Derived client view of this ship's physical state; not authoritative state to serialize. */
    public final Renderable renderable;

    /** Creates the same ship without registering any client visuals; physics is registered explicitly by spawn/state. */
    public SpaceShip(IDGenerator identification, PhysicsRegistry physicsRegistry) {
        this(identification, physicsRegistry, null, identification.nextID(), new PhysicalBody(identification, 1), true, FlightController.Configuration.STARTER);
    }

    public SpaceShip(IDGenerator identification, PhysicsRegistry physicsRegistry, RenderableRegistry renderables) {
        this(identification, physicsRegistry, renderables, identification.nextID(), new PhysicalBody(identification, 1), true, FlightController.Configuration.STARTER);
    }

    /** Creates a ship with explicit server-side steering gains and no renderer registration. */
    public SpaceShip(IDGenerator identification, PhysicsRegistry physicsRegistry, FlightController.Configuration controllerConfiguration) {
        this(identification, physicsRegistry, null, identification.nextID(), new PhysicalBody(identification, 1), true, controllerConfiguration);
    }

    /** Creates a ship with explicit server-side steering gains. */
    public SpaceShip(IDGenerator identification, PhysicsRegistry physicsRegistry, RenderableRegistry renderables, FlightController.Configuration controllerConfiguration) {
        this(identification, physicsRegistry, renderables, identification.nextID(), new PhysicalBody(identification, 1), true, controllerConfiguration);
    }

    private SpaceShip(IDGenerator identification, PhysicsRegistry physicsRegistry, RenderableRegistry renderables, long id, PhysicalBody physicalBody, boolean defaultCollider, FlightController.Configuration controllerConfiguration) {
        this.identification = java.util.Objects.requireNonNull(identification, "identification");
        this.id = id;
        this.physicsRegistry = java.util.Objects.requireNonNull(physicsRegistry, "physicsRegistry");
        if (physicsRegistry.getIdentification() != identification || physicalBody.getIdentification() != identification) {
            throw new IllegalArgumentException("Spacecraft, body and registry must share an IDGenerator");
        }
        this.renderables = renderables;
        this.physicalBody = java.util.Objects.requireNonNull(physicalBody, "physicalBody");
        flightController = new FlightController(controllerConfiguration);
        if (defaultCollider) {
            physicalBody.setCollider(new Collider(STARTER_GEOMETRY));
            physicalBody.setMassGeometry(STARTER_GEOMETRY);
            StarterMaterials.configureSpacecraft(physicalBody.getCollider());
        }
        StructuralMaterials.configureSpacecraft(this.physicalBody);
        renderable = new ShipRenderable(physicalBody.getPositionView(), physicalBody);
    }

    /** Registers physics and any legacy visual sink. GameState owns authoritative spacecraft membership. */
    public SpaceShip spawn() {
        physicsRegistry.bodies.add(physicalBody);
        if (renderables != null) {
            renderables.add(renderable, true);
        }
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
        java.util.Objects.requireNonNull(intent, "intent");
        if (wreck || intent.power() == 0) {
            clearThrust();
            return;
        }
        double requestedTorque = flightController.requestTorque(physicalBody, intent);
        thrusterAllocator.allocate(intent.power() * MAX_THRUST_NEWTONS, requestedTorque);
        thrust.x = 0;
        thrust.y = 0;
        structuralThrustMagnitude = 0;
        structuralTorqueMagnitude = 0;
        for (int index = 0; index < thrusters.size(); index++) {
            Thruster thruster = thrusters.get(index);
            thruster.setThrottle(thruster.maximumThrust() == 0 ? 0 : thrusterAllocator.getAllocatedForce(index) / thruster.maximumThrust());
            Vec2 force = thruster.apply(physicalBody);
            thrust.x += force.x;
            thrust.y += force.y;
            preparedPropulsionForce.x += force.x;
            preparedPropulsionForce.y += force.y;
            structuralThrustMagnitude += Math.hypot(force.x, force.y);
            Vec2 mountOffset = physicalBody.getHeading().rotate(new Vec2(thruster.mount().x(), thruster.mount().y()));
            double moment = mountOffset.x * force.y - mountOffset.y * force.x;
            structuralTorqueMagnitude += Math.abs(moment);
            preparedPropulsionTorque += moment;
        }
    }

    /** Returns local visual geometry independently of the loaded collision proxy. */
    public Geometry getVisualGeometry() { return STARTER_GEOMETRY; }

    /** Returns a read-only list of the mounted engines. */
    public List<Thruster> getThrusters() { return thrusters; }

    /** Returns the immutable tuning used by this ship's server-side PD controller. */
    public FlightController.Configuration getFlightControllerConfiguration() { return flightController.configuration(); }

    /** Returns the total force actually produced at the latest force preparation. */
    public Vec2 getThrust() { return new Vec2(thrust.x, thrust.y); }

    /** Returns non-cancelling magnitudes of this ship's prepared engine loads for damage estimation. */
    public StructuralLoad getPreparedStructuralLoad() {
        if (physicalBody.getStructuralIntegrity() == null) {
            return null;
        }
        return new StructuralLoad(physicalBody, structuralThrustMagnitude, structuralTorqueMagnitude, "propulsion");
    }

    /** Returns the sum of the mounted thrusters' rated force in newtons. */
    public double getMaximumThrust() {
        double maximum = 0;
        for (Thruster thruster : thrusters) maximum += thruster.maximumThrust();
        return maximum;
    }

    /** Returns the conservative sum of each mounted thruster's maximum torque about the center of mass. */
    public double getMaximumTorque() {
        double maximum = 0;
        for (Thruster thruster : thrusters) maximum += Math.abs(thruster.mount().x() * thruster.direction().y() - thruster.mount().y() * thruster.direction().x()) * thruster.maximumThrust();
        return maximum;
    }

    /** Clears client-visible engine activity without touching already prepared forces. */
    public void clearThrust() {
        for (Thruster thruster : thrusters) thruster.setThrottle(0);
        thrust.x = 0;
        thrust.y = 0;
        structuralThrustMagnitude = 0;
        structuralTorqueMagnitude = 0;
    }

    /** A failed ship remains a physical object but cannot produce thrust. */
    public boolean isWreck() { return wreck; }

    /** Stops prepared propulsion and keeps a failed collision surface as an unbreakable physical wreck. */
    public void becomeWreck() {
        if (wreck) {
            return;
        }
        if (physicalBody.getCollider() != null && physicalBody.getCollider().isFailed()) {
            physicalBody.getCollider().restoreAsWreck();
        }
        wreck = true;
        physicalBody.addForce(-preparedPropulsionForce.x, -preparedPropulsionForce.y);
        physicalBody.addTorque(-preparedPropulsionTorque);
        clearPreparedPropulsionTracking();
        clearThrust();
    }

    /** Clears propulsion bookkeeping after the prepared force has been integrated and consumed. */
    public void clearPreparedPropulsionTracking() {
        preparedPropulsionForce.x = 0;
        preparedPropulsionForce.y = 0;
        preparedPropulsionTorque = 0;
    }

    @Override
    public SerializationCodec<SpaceShip> getCodec() {
        return CODEC;
    }

    /** Stores the craft's identity, wreck status and references to the shared registry and body. */
    public static final class Codec implements SerializationCodec<SpaceShip> {
        @Override
        public SerializationBuffer serialize(SpaceShip object) {
            if (object.getClass() != SpaceShip.class) {
                throw new IllegalArgumentException("Unsupported SpaceShip subtype: " + object.getClass().getName());
            }
            SerializationBuffer data = new SerializationBuffer();
            data.put("ID", object.id);
            data.put("PhysicsRegistryID", object.physicsRegistry.getID());
            data.put("PhysicalBodyID", object.physicalBody.getID());
            data.put("Wreck", object.wreck);
            data.put("FlightControllerProportionalGain", object.flightController.configuration().proportionalGain());
            data.put("FlightControllerDerivativeGain", object.flightController.configuration().derivativeGain());
            return data;
        }

        @Override
        public SpaceShip deserialize(DataNode data) {
            long id = data.get("ID").asLong();
            PhysicsRegistry registry = data.context().require(data.get("PhysicsRegistryID").asLong(), PhysicsRegistry.class);
            PhysicalBody body = data.context().require(data.get("PhysicalBodyID").asLong(), PhysicalBody.class);
            data.context().claimOwnership(body.getID());
            IDGenerator identification = data.context().requireService(IDGenerator.class);
            FlightController.Configuration configuration = FlightController.Configuration.STARTER;
            if (data.children().containsKey("FlightControllerProportionalGain") != data.children().containsKey("FlightControllerDerivativeGain")) {
                throw new IllegalArgumentException("Both flight controller gains are required when either is stored");
            }
            if (data.children().containsKey("FlightControllerProportionalGain")) {
                configuration = new FlightController.Configuration(data.get("FlightControllerProportionalGain").asDouble(), data.get("FlightControllerDerivativeGain").asDouble());
            }
            SpaceShip ship = new SpaceShip(identification, registry, null, identification.requireIssued(id), body, false, configuration);
            boolean savedWreck = data.children().containsKey("Wreck") && data.get("Wreck").asBoolean();
            boolean structuralFailure = body.getStructuralIntegrity() != null && body.getStructuralIntegrity().failed();
            boolean legacyFailure = body.getCollider() != null && body.getCollider().isFailed();
            if (legacyFailure) {
                body.getCollider().restoreAsWreck();
            }
            if (savedWreck || structuralFailure || legacyFailure) {
                ship.becomeWreck();
            }
            return data.context().define(id, ship);
        }
    }

}
