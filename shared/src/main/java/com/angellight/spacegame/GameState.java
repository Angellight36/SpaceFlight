package com.angellight.spacegame;

import java.util.Objects;

import com.angellight.spacegame.construction.ConstructionRegistry;
import com.angellight.spacegame.collision.Collidable;
import com.angellight.spacegame.physics.PhysicalBody;
import com.angellight.spacegame.serialization.DataNode;
import com.angellight.spacegame.serialization.SerializationBuffer;
import com.angellight.spacegame.serialization.SerializationCodec;
import com.angellight.spacegame.serialization.Storable;
import com.angellight.spacegame.world.CelestialBody;
import com.angellight.spacegame.world.SimulationEnvironment;
import com.angellight.spacegame.world.Universe;

/** Owns one simulation's identity resolver, registries, universe and elapsed-time clock. */
public final class GameState implements Identification, Storable<GameState> {
    private static final Codec CODEC = new Codec();
    public final IDGenerator identification;
    public final IdentityRegistry identities;
    private final ID id;
    public final Universe universe;
    public final Registry<PhysicalBody> physics;
    /** Explicit collision participants, independent of physics integration and construction membership. */
    public final Registry<Collidable> collidables;
    /** In-memory construction metadata; persistence and network replication remain outside this stage. */
    public final ConstructionRegistry construction;
    private final SimulationEnvironment environment;
    private double simulationSeconds;

    public GameState(SimulationEnvironment environment) {
        this.environment = Objects.requireNonNull(environment, "environment");
        identification = new IDGenerator();
        identification.claim();
        id = new ID(identification.nextID());
        identities = new IdentityRegistry();
        physics = new Registry<>(PhysicalBody.class);
        collidables = new Registry<>(Collidable.class);
        Registry<CelestialBody> celestialBodies = new Registry<>(CelestialBody.class);
        universe = new Universe(identification, identities, celestialBodies, physics, collidables);
        construction = new ConstructionRegistry(identification, identities, universe, physics, collidables);
        identities.register(this);
        simulationSeconds = 0;
    }

    private GameState(IDGenerator identification, IdentityRegistry identities, Universe universe, SimulationEnvironment environment, double simulationSeconds, long restoredID) {
        this.identification = Objects.requireNonNull(identification, "identification");
        this.identities = Objects.requireNonNull(identities, "identities");
        this.universe = Objects.requireNonNull(universe, "universe");
        this.environment = Objects.requireNonNull(environment, "environment");
        physics = universe.getPhysicalBodyRegistry();
        collidables = universe.getCollidableRegistry();
        construction = new ConstructionRegistry(identification, identities, universe, physics, collidables);
        if (!Double.isFinite(simulationSeconds) || simulationSeconds < 0) {
            throw new IllegalArgumentException("Simulation time must be finite and nonnegative");
        }
        if (universe.getIdentification() != identification || universe.getIdentityRegistry() != identities) {
            throw new IllegalArgumentException("Universe must use this state's allocator and identity registry");
        }
        identification.claim();
        id = new ID(identification.requireIssued(restoredID));
        this.simulationSeconds = simulationSeconds;
        identities.register(this);
    }

    public double getSimulationSeconds() {
        return simulationSeconds;
    }

    public SimulationEnvironment getEnvironment() {
        return environment;
    }

    @Override
    public ID getID() {
        return id;
    }

    void completePhysicsStep(double simulationSeconds) {
        this.simulationSeconds = simulationSeconds;
    }

    @Override
    public SerializationCodec<GameState> getCodec() {
        return CODEC;
    }

    public static final class Codec implements SerializationCodec<GameState> {
        @Override
        public SerializationBuffer serialize(GameState state) {
            if (state.construction.componentCount() != 0 || state.construction.connectionCount() != 0) {
                throw new IllegalStateException("Saving worlds containing constructions is not supported");
            }
            for (var body : state.universe.bodies) {
                for (ID child : body.getChildIDs()) {
                    if (state.identities.get(child) instanceof com.angellight.spacegame.physics.TranslatingReferenceFrame) {
                        throw new IllegalStateException("Saving worlds containing construction reference frames is not supported");
                    }
                }
            }
            SerializationBuffer data = new SerializationBuffer();
            data.put("ID", state.id.getValue());
            data.put("Identification", state.identification);
            data.put("Universe", state.universe);
            data.put("Environment", state.environment);
            data.put("SimulationSeconds", state.simulationSeconds);
            return data;
        }

        @Override
        public GameState deserialize(DataNode data) {
            IDGenerator identification = data.get("Identification").asObject(IDGenerator.class);
            data.context().setService(IDGenerator.class, identification);
            IdentityRegistry identities = new IdentityRegistry();
            data.context().setService(IdentityRegistry.class, identities);
            Universe universe = data.get("Universe").asObject(Universe.class);
            SimulationEnvironment environment = data.get("Environment").asEnum(SimulationEnvironment.class);
            GameState state = new GameState(identification, identities, universe, environment, data.get("SimulationSeconds").asDouble(), data.get("ID").asLong());
            data.context().define(state.getID().getValue(), state);
            return state;
        }
    }
}
