package com.angellight.spacegame;

// TODO [DAMAGE-REWORK] Review this code when reworking damage and collision results.

import java.util.Objects;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import com.angellight.spacegame.physics.PhysicsRegistry;
import com.angellight.spacegame.serialization.SerializationBuffer;
import com.angellight.spacegame.serialization.Storable;
import com.angellight.spacegame.serialization.DataNode;
import com.angellight.spacegame.serialization.SerializationCodec;
import com.angellight.spacegame.physics.PhysicalBody;
import com.angellight.spacegame.world.CelestialBody;
import com.angellight.spacegame.world.SimulationEnvironment;
import com.angellight.spacegame.world.StarSystem;
import com.angellight.spacegame.world.Universe;

/**
 * Owns one simulation's world, entity registrations, player associations and SI
 * clock. Like SurviveOneNight, shared registries hold the actual entity objects;
 * unlike its static state, instances permit independent or resumed worlds.
 * Construction adopts state only: it never generates contents or resets bodies.
 */
public final class GameState implements Identification, Storable<GameState> {
    private static final Codec CODEC = new Codec();
    /** Owns the persistent ID sequence for this state and its objects. */
    public final IDGenerator identification;
    private final long id;
    /** Authoritative celestial and orbital hierarchy owned by this state. */
    public final Universe universe;
    /** Registry of bodies that currently participate in authoritative physics. */
    public final PhysicsRegistry physics;
    private final SimulationEnvironment environment;
    private double simulationSeconds;

    /**
     * Creates empty state, not the selected environment's startup contents.
     *
     * @param environment scenario preset used to populate and identify the simulation world
     */
    public GameState(SimulationEnvironment environment) {
        identification = new IDGenerator();
        identification.claim();
        id = identification.nextID();
        universe = new Universe(identification);
        physics = new PhysicsRegistry(identification);
        this.environment = Objects.requireNonNull(environment, "environment");
        simulationSeconds = 0;
    }

    /**
     * Adopts existing hierarchy, registry and clock; future loading can rebuild these same references without generation.
     *
     * @param identification state-owned allocator for persistent IDs
     * @param universe existing celestial hierarchy with the same state allocator
     * @param physics shared body registry owned by the same ID allocator as the universe
     * @param environment scenario preset used to populate and identify the simulation world
     * @param simulationSeconds elapsed authoritative simulation time in seconds at adoption
     */
    public GameState(IDGenerator identification, Universe universe, PhysicsRegistry physics, SimulationEnvironment environment, double simulationSeconds) {
        this(identification, universe, physics, environment, simulationSeconds, null);
    }

    /** Builds state around the supplied shared objects and optionally preserves its serialized ID. */
    private GameState(IDGenerator identification, Universe universe, PhysicsRegistry physics, SimulationEnvironment environment, double simulationSeconds, Long restoredID) {
        this.identification = Objects.requireNonNull(identification, "identification");
        this.universe = Objects.requireNonNull(universe, "universe");
        this.physics = Objects.requireNonNull(physics, "physics");
        this.environment = Objects.requireNonNull(environment, "environment");
        if (universe.getIdentification() != identification || physics.getIdentification() != identification) {
            throw new IllegalArgumentException("State, universe and physics registry must share an IDGenerator");
        }
        if (!Double.isFinite(simulationSeconds) || simulationSeconds < 0) {
            throw new IllegalArgumentException("Simulation time must be finite and nonnegative");
        }
        for (PhysicalBody body : physics.bodies) {
            if (body.getIdentification() != identification) {
                throw new IllegalArgumentException("Physical bodies must use the state's IDGenerator");
            }
        }
        for (StarSystem system : universe.starSystems) {
            if (system.getPhysicsRegistry() != physics || system.getIdentification() != identification) {
                throw new IllegalArgumentException("Star systems must use the state's physical registry");
            }
        }
        if (restoredID != null) {
            identification.requireIssued(restoredID);
        }
        identification.claim();
        if (restoredID == null) {
            this.id = identification.nextID();
        }
        else {
            this.id = restoredID;
        }
        this.simulationSeconds = simulationSeconds;
    }

    /** {@return the authoritative elapsed simulation time in seconds} */
    public double getSimulationSeconds() {
        return simulationSeconds;
    }

    /** {@return the environment used to initialize this state} */
    public SimulationEnvironment getEnvironment() {
        return environment;
    }

    @Override
    public long getID() {
        return id;
    }

    /** Records the time of a completed physics step; restoration sets the clock during construction. */
    void completePhysicsStep(double simulationSeconds) {
        this.simulationSeconds = simulationSeconds;
    }

    @Override
    public SerializationCodec<GameState> getCodec() { return CODEC; }

    /** Reconstructs one state from typed definitions and references in its per-load identity table. */
    public static final class Codec implements SerializationCodec<GameState> {
        @Override
        public SerializationBuffer serialize(GameState state) {
            if (state.universe.getClass() != Universe.class) {
                throw new IllegalArgumentException("Unsupported Universe subtype in a GameState: " + state.universe.getClass().getName());
            }
            List<PhysicalBody> bodies = new ArrayList<>();
            IdentityHashMap<PhysicalBody, Boolean> seen = new IdentityHashMap<>();
            for (PhysicalBody body : state.physics.bodies) addBody(body, bodies, seen);
            IdentityHashMap<PhysicalBody, Boolean> owners = new IdentityHashMap<>();
            for (StarSystem system : state.universe.starSystems) {
                if (system.getClass() != StarSystem.class) {
                    throw new IllegalArgumentException("Unsupported StarSystem subtype in a GameState: " + system.getClass().getName());
                }
                if (system.getPhysicsRegistry() != state.physics) {
                    throw new IllegalStateException("Star system references a different physical registry");
                }
                for (CelestialBody body : system.bodies) {
                    if (body.getClass() != CelestialBody.class) {
                        throw new IllegalArgumentException("Unsupported CelestialBody subtype in a GameState: " + body.getClass().getName());
                    }
                    if (owners.put(body.physicalBody, Boolean.TRUE) != null) {
                        throw new IllegalStateException("Physical body has multiple entity owners");
                    }
                    addBody(body.physicalBody, bodies, seen);
                }
            }
            SerializationBuffer data = new SerializationBuffer();
            data.put("ID", state.id);
            data.put("Identification", state.identification);
            data.put("PhysicsRegistry", state.physics.getCodec().serialize(state.physics, bodies));
            data.put("Universe", state.universe);
            data.put("Environment", state.environment);
            data.put("SimulationSeconds", state.simulationSeconds);
            return data;
        }

        /** Includes each serialized body and its frame ancestors once by object identity. */
        private static void addBody(PhysicalBody body, List<PhysicalBody> bodies, IdentityHashMap<PhysicalBody, Boolean> seen) {
            PhysicalBody current = body;
            while (current != null && seen.put(current, Boolean.TRUE) == null) {
                bodies.add(current);
                current = current.getReferenceFrame().getOwner();
            }
        }

        @Override
        public GameState deserialize(DataNode data) {
            long id = data.get("ID").asLong();
            IDGenerator identification = data.get("Identification").asObject(IDGenerator.class);
            data.context().setService(IDGenerator.class, identification);
            PhysicsRegistry physics = data.get("PhysicsRegistry").asObject(PhysicsRegistry.class);
            List<PhysicalBody> definitions = new ArrayList<>();
            for (DataNode entry : data.get("PhysicsRegistry").get("Bodies").entries()) {
                definitions.add(data.context().require(entry.get("ID").asLong(), PhysicalBody.class));
            }
            PhysicalBody.resolveReferenceFrames(definitions);
            Universe universe = data.get("Universe").asObject(Universe.class);
            SimulationEnvironment environment = data.get("Environment").asEnum(SimulationEnvironment.class);
            GameState state = new GameState(identification, universe, physics, environment, data.get("SimulationSeconds").asDouble(), identification.requireIssued(id));
            data.context().define(id, state);
            return state;
        }

    }
}
