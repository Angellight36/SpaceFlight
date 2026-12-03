package com.angellight.spacegame;

import java.util.Objects;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import com.angellight.engine.Registry;
import com.angellight.spacegame.physics.PhysicsRegistry;
import com.angellight.spacegame.serialization.SerializationBuffer;
import com.angellight.spacegame.serialization.Storable;
import com.angellight.spacegame.serialization.DataNode;
import com.angellight.spacegame.serialization.SerializationCodec;
import com.angellight.spacegame.physics.PhysicalBody;
import com.angellight.spacegame.world.CelestialBody;
import com.angellight.spacegame.ship.SpaceShip;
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
    public final Universe universe;
    public final PhysicsRegistry physics;
    private final Registry<SpaceShip> registeredSpacecraft = new Registry<>();
    private final Registry<Player> registeredPlayers = new Registry<>();
    /** Read-only live membership; use registerSpacecraft/addPlayer to preserve physical registration. */
    public final Iterable<SpaceShip> spacecraft = registeredSpacecraft;
    public final Iterable<Player> players = registeredPlayers;
    private final SimulationEnvironment environment;
    private double simulationSeconds;

    /** Creates empty state, not the selected environment's startup contents. */
    public GameState(SimulationEnvironment environment) {
        identification = new IDGenerator();
        identification.claim();
        id = identification.nextID();
        universe = new Universe(identification);
        physics = new PhysicsRegistry(identification);
        this.environment = Objects.requireNonNull(environment, "environment");
        simulationSeconds = 0;
    }

    /** Adopts existing hierarchy, registry and clock; future loading can rebuild these same references without generation. */
    public GameState(IDGenerator identification, Universe universe, PhysicsRegistry physics, SimulationEnvironment environment, double simulationSeconds) {
        this(identification, universe, physics, environment, simulationSeconds, null);
    }

    private GameState(IDGenerator identification, Universe universe, PhysicsRegistry physics, SimulationEnvironment environment, double simulationSeconds, Long restoredID) {
        this.identification = Objects.requireNonNull(identification, "identification");
        this.universe = Objects.requireNonNull(universe, "universe");
        this.physics = Objects.requireNonNull(physics, "physics");
        this.environment = Objects.requireNonNull(environment, "environment");
        if (universe.getIdentification() != identification || physics.getIdentification() != identification) throw new IllegalArgumentException("State, universe and physics registry must share an IDGenerator");
        if (!Double.isFinite(simulationSeconds) || simulationSeconds < 0)
            throw new IllegalArgumentException("Simulation time must be finite and nonnegative");
        for (PhysicalBody body : physics.bodies) {
            if (body.getIdentification() != identification)
                throw new IllegalArgumentException("Physical bodies must use the state's IDGenerator");
        }
        for (StarSystem system : universe.starSystems) {
            if (system.getPhysicsRegistry() != physics || system.getIdentification() != identification)
                throw new IllegalArgumentException("Star systems must use the state's physical registry");
        }
        if (restoredID != null) identification.requireIssued(restoredID);
        identification.claim();
        if (restoredID == null) this.id = identification.nextID();
        else this.id = restoredID;
        this.simulationSeconds = simulationSeconds;
    }

    /** Registers the existing ship and its owned physical component, without copying either. */
    public SpaceShip registerSpacecraft(SpaceShip ship) {
        Objects.requireNonNull(ship, "ship");
        if (ship.getPhysicsRegistry() != physics || ship.getIdentification() != identification)
            throw new IllegalArgumentException("Spacecraft must use the state's physical registry");
        ship.spawn();
        registeredSpacecraft.add(ship);
        return ship;
    }

    /** Associates a positive state-local player identity with one registered craft; neither player IDs nor controlled craft may conflict. */
    public Player addPlayer(long id, SpaceShip ship) {
        if (id <= 0)
            throw new IllegalArgumentException("Player identity must be positive");
        Objects.requireNonNull(ship, "ship");
        for (Player existing : players) {
            if (existing.id() == id) {
                if (existing.spacecraft() == ship)
                    return existing;
                throw new IllegalArgumentException("Player identity is already assigned");
            }
            if (existing.spacecraft() == ship)
                throw new IllegalArgumentException("Spacecraft already has a controlling player");
        }
        registerSpacecraft(ship);
        Player player = new Player(identification, id, ship);
        registeredPlayers.add(player);
        return player;
    }

    public Player getPlayer(long id) {
        for (Player player : players)
            if (player.id() == id)
                return player;
        throw new IllegalArgumentException("Player does not belong to this state: " + id);
    }

    /** Convenience selection for the existing one-local-player client, not a simulation-wide primary-player rule. */
    public Player getFirstPlayer() {
        if (registeredPlayers.size() == 0)
            throw new IllegalStateException("State has no player for this client to control");
        return registeredPlayers.get(0);
    }

    public double getSimulationSeconds() {
        return simulationSeconds;
    }

    public SimulationEnvironment getEnvironment() {
        return environment;
    }

    @Override
    public long getID() {
        return id;
    }

    // Only simulation completion advances the clock; restoring time belongs to construction.
    void completePhysicsStep(double simulationSeconds) {
        this.simulationSeconds = simulationSeconds;
    }

    /** Persistent player/spacecraft association; id() remains the existing state-local control key, distinct from getID(). */
    public static final class Player implements Identification, Storable<Player> {
        private static final Codec CODEC = new Codec();
        private final long persistentID;
        private final long id;
        private final SpaceShip spacecraft;

        private Player(IDGenerator identification, long id, SpaceShip spacecraft) {
            this(id, spacecraft, identification.nextID());
        }

        private Player(long id, SpaceShip spacecraft, long persistentID) {
            this.id = id;
            this.spacecraft = Objects.requireNonNull(spacecraft, "spacecraft");
            this.persistentID = persistentID;
        }

        public long id() {
            return id;
        }

        public SpaceShip spacecraft() {
            return spacecraft;
        }

        @Override
        public long getID() {
            return persistentID;
        }

        @Override
        public SerializationCodec<Player> getCodec() { return CODEC; }

        /** Stores the player object ID, state-local control key and spacecraft reference. */
        public static final class Codec implements SerializationCodec<Player> {
            @Override
            public SerializationBuffer serialize(Player player) {
                SerializationBuffer data = new SerializationBuffer();
                data.put("ID", player.persistentID);
                data.put("ControlKey", player.id);
                data.put("SpaceCraftID", player.spacecraft.getID());
                return data;
            }

            @Override
            public Player deserialize(DataNode data) {
                long id = data.get("ID").asLong();
                long key = data.get("ControlKey").asLong();
                if (key <= 0) throw new IllegalArgumentException("Player control key must be positive");
                SpaceShip craft = data.context().require(data.get("SpaceCraftID").asLong(), SpaceShip.class);
                IDGenerator identification = data.context().requireService(IDGenerator.class);
                Player player = new Player(key, craft, identification.requireIssued(id));
                return data.context().define(id, player);
            }
        }
    }

    @Override
    public SerializationCodec<GameState> getCodec() { return CODEC; }

    /** Reconstructs one state from typed definitions and references in its per-load identity table. */
    public static final class Codec implements SerializationCodec<GameState> {
        @Override
        public SerializationBuffer serialize(GameState state) {
            if (state.universe.getClass() != Universe.class) throw new IllegalArgumentException("Unsupported Universe subtype in a GameState: " + state.universe.getClass().getName());
            List<PhysicalBody> bodies = new ArrayList<>();
            IdentityHashMap<PhysicalBody, Boolean> seen = new IdentityHashMap<>();
            for (PhysicalBody body : state.physics.bodies) addBody(body, bodies, seen);
            IdentityHashMap<PhysicalBody, Boolean> owners = new IdentityHashMap<>();
            for (StarSystem system : state.universe.starSystems) {
                if (system.getClass() != StarSystem.class) throw new IllegalArgumentException("Unsupported StarSystem subtype in a GameState: " + system.getClass().getName());
                if (system.getPhysicsRegistry() != state.physics) throw new IllegalStateException("Star system references a different physical registry");
                for (CelestialBody body : system.bodies) {
                    if (body.getClass() != CelestialBody.class) throw new IllegalArgumentException("Unsupported CelestialBody subtype in a GameState: " + body.getClass().getName());
                    if (owners.put(body.physicalBody, Boolean.TRUE) != null) throw new IllegalStateException("Physical body has multiple entity owners");
                    addBody(body.physicalBody, bodies, seen);
                }
            }
            for (SpaceShip ship : state.spacecraft) {
                if (ship.getClass() != SpaceShip.class) throw new IllegalArgumentException("Unsupported SpaceShip subtype in a GameState: " + ship.getClass().getName());
                if (ship.getPhysicsRegistry() != state.physics) throw new IllegalStateException("Spacecraft references a different physical registry");
                if (owners.put(ship.physicalBody, Boolean.TRUE) != null) throw new IllegalStateException("Physical body has multiple entity owners");
                addBody(ship.physicalBody, bodies, seen);
            }
            SerializationBuffer data = new SerializationBuffer();
            data.put("ID", state.id);
            data.put("Identification", state.identification);
            data.put("PhysicsRegistry", state.physics.getCodec().serialize(state.physics, bodies));
            data.put("Universe", state.universe);
            data.put("SpaceCraft", state.registeredSpacecraft);
            data.put("Players", state.registeredPlayers);
            data.put("Environment", state.environment);
            data.put("SimulationSeconds", state.simulationSeconds);
            return data;
        }

        private static void addBody(PhysicalBody body, List<PhysicalBody> bodies, IdentityHashMap<PhysicalBody, Boolean> seen) {
            if (seen.put(body, Boolean.TRUE) == null) bodies.add(body);
        }

        @Override
        public GameState deserialize(DataNode data) {
            long id = data.get("ID").asLong();
            IDGenerator identification = data.get("Identification").asObject(IDGenerator.class);
            data.context().setService(IDGenerator.class, identification);
            PhysicsRegistry physics = data.get("PhysicsRegistry").asObject(PhysicsRegistry.class);
            Universe universe = data.get("Universe").asObject(Universe.class);
            SimulationEnvironment environment = data.get("Environment").asEnum(SimulationEnvironment.class);
            GameState state = new GameState(identification, universe, physics, environment, data.get("SimulationSeconds").asDouble(), identification.requireIssued(id));
            data.context().define(id, state);
            for (DataNode entry : data.get("SpaceCraft").entries()) {
                SpaceShip ship = entry.asObject(SpaceShip.class);
                if (ship.getPhysicsRegistry() != physics) throw new IllegalArgumentException("Spacecraft references a different physical registry");
                if (!state.registeredSpacecraft.add(ship)) throw new IllegalArgumentException("Duplicate spacecraft");
            }
            for (DataNode entry : data.get("Players").entries()) {
                Player player = entry.asObject(Player.class);
                boolean registered = false;
                for (SpaceShip ship : state.spacecraft) if (ship == player.spacecraft) registered = true;
                if (!registered) throw new IllegalArgumentException("Player spacecraft is not registered in the state");
                for (Player existing : state.players) {
                    if (existing.id == player.id || existing.spacecraft == player.spacecraft) throw new IllegalArgumentException("Duplicate player control key or spacecraft");
                }
                state.registeredPlayers.add(player);
            }
            return state;
        }
    }
}
