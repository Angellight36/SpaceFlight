package com.angellight.spacegame;

// TODO [DAMAGE-REWORK] Review this code when reworking damage and collision results.

import com.angellight.spacegame.math.Vec2;
import com.angellight.spacegame.physics.PhysicalBody;
import com.angellight.spacegame.physics.PhysicsRegistry;
import com.angellight.spacegame.ship.SpaceShip;
import com.angellight.spacegame.world.CelestialBody;
import com.angellight.spacegame.world.SimulationEnvironment;
import com.angellight.spacegame.world.StarSystem;
import com.angellight.spacegame.world.Universe;
import com.angellight.spacegame.world.UniverseGenerator;
import java.util.Objects;
import java.util.concurrent.ThreadLocalRandom;
import java.util.random.RandomGenerator;

/** Creates new-game contents and surface spawn once; simulation/resume never invokes this generator. */
public final class GameInitializer {
    private static final double SPAWN_GAP_METERS = 1;

    private GameInitializer() { }

    /**
     * Creates the selected environment and its initial player and spacecraft.
     *
     * @param environment scenario preset used to populate and identify the simulation world
     * @return populated state containing one player and one registered spacecraft
     */
    public static GameState create(SimulationEnvironment environment) {
        return create(environment, ThreadLocalRandom.current());
    }

    /**
     * Creates the selected environment using a caller-owned random source for repeatable spawn selection.
     *
     * @param environment scenario preset used to populate and identify the simulation world
     * @param random caller-owned random generator used to choose the initial spacecraft placement
     * @return populated state containing one player and one registered spacecraft
     */
    public static GameState create(SimulationEnvironment environment, RandomGenerator random) {
        Objects.requireNonNull(random, "random");
        GameState state = createWorld(environment);
        SpaceShip ship = new SpaceShip(state.identification, state.physics);
        placePlayer(state, ship, random);
        state.addPlayer(1, ship);
        return state;
    }

    /**
     * Compatibility entry for callers supplying the shared physical registry; no render registry or desktop input is required.
     *
     * @param identification state-owned allocator for persistent IDs
     * @param physics shared body registry owned by the same ID allocator as the universe
     * @param environment scenario preset used to populate and identify the simulation world
     * @return populated state containing one player and one registered spacecraft
     */
    public static GameState create(IDGenerator identification, PhysicsRegistry physics, SimulationEnvironment environment) {
        GameState state = populateWorld(new GameState(identification, new Universe(identification), physics, environment, 0));
        spawnPlayer(state, 1);
        return state;
    }

    /**
     * Generates the selected universe and leaves player and spacecraft registries empty.
     *
     * @param environment scenario preset used to populate and identify the simulation world
     * @return populated celestial world with no registered players or spacecraft
     */
    public static GameState createWorld(SimulationEnvironment environment) {
        return populateWorld(new GameState(environment));
    }

    /** Generates environment entities and optional test targets inside the supplied state. */
    private static GameState populateWorld(GameState state) {
        UniverseGenerator.generate(state.identification, state.universe, state.physics, state.getEnvironment());
        if (state.getEnvironment() == SimulationEnvironment.COMBAT_TEST) {
            registerTestTarget(state, -20, 0);
            registerTestTarget(state, 20, 0);
            registerTestTarget(state, 0, 20);
        }
        return state;
    }

    /** Registers one stationary combat-test target in both spacecraft and physics ownership. */
    private static void registerTestTarget(GameState state, double x, double y) {
        SpaceShip target = new SpaceShip(state.identification, state.physics);
        target.physicalBody.setPosition(x, y);
        state.registerSpacecraft(target);
    }

    /**
     * Adds a new player and spacecraft to an existing world without regenerating it.
     *
     * @param state authoritative game state used by the simulation
     * @param controlKey positive, unused state-local control key for the new player
     * @return player controlling the newly registered spacecraft
     * @throws IllegalArgumentException if the control key is nonpositive or already assigned
     */
    public static GameState.Player spawnPlayer(GameState state, long controlKey) {
        if (controlKey <= 0) {
            throw new IllegalArgumentException("Player identity must be positive");
        }
        for (GameState.Player player : state.players) {
            if (player.id() == controlKey) {
                throw new IllegalArgumentException("Player identity is already assigned");
            }
        }
        SpaceShip ship = new SpaceShip(state.identification, state.physics);
        placePlayer(state, ship, ThreadLocalRandom.current());
        return state.addPlayer(controlKey, ship);
    }

    /**
     * Creates a replacement for an existing player's wreck without removing it.
     *
     * @param state authoritative game state used by the simulation
     * @param player existing player whose spacecraft assignment is changing
     * @return new operational spacecraft assigned to this player
     * @throws IllegalStateException if the registered player does not control a wreck or the supplied player does
     *     not match
     * @see GameState#replacePlayerSpacecraft(GameState.Player, com.angellight.spacegame.ship.SpaceShip)
     */
    public static SpaceShip respawnPlayer(GameState state, GameState.Player player) {
        if (state.getPlayer(player.id()) != player || !player.spacecraft().isWreck()) {
            throw new IllegalStateException("Player is not awaiting respawn");
        }
        SpaceShip ship = new SpaceShip(state.identification, state.physics);
        placePlayer(state, ship, ThreadLocalRandom.current());
        state.replacePlayerSpacecraft(player, ship);
        return ship;
    }

    /** Finds the first planet in hierarchy order for the shared starter spawn policy. */
    private static CelestialBody starterPlanet(GameState state) {
        for (StarSystem system : state.universe.starSystems) {
            for (CelestialBody body : system.bodies) {
                if (body.getKind() == CelestialBody.Kind.PLANET) {
                    return body;
                }
            }
        }
        return null;
    }

    /**
     * Places a new ship using the current environment: clear test-space coordinates or a randomized
     * planet-relative surface point with inherited translational and rotational surface velocity.
     */
    private static void placePlayer(GameState state, SpaceShip ship, RandomGenerator random) {
        if (state.getEnvironment() == SimulationEnvironment.COMBAT_TEST) {
            for (int attempt = 0; attempt < 1000; attempt++) {
                double angle = random.nextDouble(2 * Math.PI);
                double distance = random.nextDouble(3, 8);
                double x = Math.cos(angle) * distance;
                double y = Math.sin(angle) * distance;
                if (occupied(state, null, x, y, ship.physicalBody.getCollider().getRadius())) {
                    continue;
                }
                ship.physicalBody.setPosition(x, y);
                com.angellight.spacegame.math.Angle2D heading = new com.angellight.spacegame.math.Angle2D();
                heading.setAngle(angle);
                ship.physicalBody.setHeading(heading);
                return;
            }
            throw new IllegalStateException("Could not find an unoccupied combat-test spawn position");
        }
        CelestialBody planet = starterPlanet(state);
        double shipRadius = ship.physicalBody.getCollider().getRadius();
        double x = 0;
        double y = 0;
        if (planet != null) {
            PhysicalBody planetBody = planet.physicalBody;
            ship.physicalBody.setReferenceFrame(planetBody.getCoordinateFrame());
            Vec2 position = planetBody.getPosition();
            double planetRadius = planet.physicalBody.getCollider() == null ? planet.getRadius() : planet.physicalBody.getCollider().getRadius();
            // Place the ship's outward-facing rear support at the collider surface.
            double rearSupport = ship.physicalBody.getCollider().getGeometry().support(-1, 0);
            double distance = planetRadius + rearSupport + 2 * Math.max(Math.ulp(position.x), Math.ulp(position.y));
            for (int attempt = 0; attempt < 10000; attempt++) {
                double angle = random.nextDouble(2 * Math.PI);
                double nx = Math.cos(angle);
                double ny = Math.sin(angle);
                x = position.x + distance * nx;
                y = position.y + distance * ny;
                if (!occupied(state, planet, x, y, shipRadius)) {
                    Vec2 offset = new Vec2(x - position.x, y - position.y);
                    Vec2 surfaceVelocity = new Vec2(-planetBody.getAngularVelocity() * offset.y, planetBody.getAngularVelocity() * offset.x);
                    Vec2 velocity = planetBody.getVelocity();
                    velocity.x += surfaceVelocity.x;
                    velocity.y += surfaceVelocity.y;
                    ship.physicalBody.setPosition(x, y);
                    ship.physicalBody.setVelocity(velocity);
                    com.angellight.spacegame.math.Angle2D heading = new com.angellight.spacegame.math.Angle2D();
                    heading.setAngle(angle);
                    ship.physicalBody.setHeading(heading);
                    ship.physicalBody.setAngularVelocity(planetBody.getAngularVelocity());
                    return;
                }
            }
            throw new IllegalStateException("Could not find an unoccupied position on the starter planet");
        }
        x = findSpawnX(state, planet, x, y, shipRadius);
        ship.physicalBody.setPosition(x, y);
    }

    /** Checks registered physical bodies and spacecraft while optionally excluding the spawn planet. */
    private static boolean occupied(GameState state, CelestialBody planet, double x, double y, double shipRadius) {
        for (PhysicalBody body : state.physics.bodies) {
            if ((planet == null || body != planet.physicalBody) && overlaps(body, x, y, shipRadius)) {
                return true;
            }
        }
        for (SpaceShip ship : state.spacecraft) if (overlaps(ship.physicalBody, x, y, shipRadius)) {
            return true;
        }
        return false;
    }

    /** Tests collider-radius overlap plus the configured spawn gap in world meters. */
    private static boolean overlaps(PhysicalBody body, double x, double y, double shipRadius) {
        if (body.getCollider() == null) {
            return false;
        }
        Vec2 position = body.getPosition();
        return Math.hypot(x - position.x, y - position.y) < shipRadius + body.getCollider().getRadius() + SPAWN_GAP_METERS;
    }

    /** Moves along the fallback spawn ray until the candidate clears all registered colliders. */
    private static double findSpawnX(GameState state, CelestialBody planet, double x, double y, double shipRadius) {
        double previous;
        do {
            previous = x;
            for (PhysicalBody body : state.physics.bodies) {
                if (planet != null && body == planet.physicalBody) {
                    continue;
                }
                x = movePastBody(body, x, y, shipRadius);
            }
            // A loaded craft can exist without being registered for integration.
            for (SpaceShip ship : state.spacecraft) x = movePastBody(ship.physicalBody, x, y, shipRadius);
        } while (x > previous);
        if (!Double.isFinite(x)) {
            throw new IllegalStateException("No finite spawn position on the starting ray");
        }
        return x;
    }

    /** Advances a candidate beyond one body's exclusion radius while preserving its y coordinate. */
    private static double movePastBody(PhysicalBody body, double x, double y, double shipRadius) {
        Vec2 position = body.getPosition();
        double occupiedRadius = body.getCollider() == null ? 0 : body.getCollider().getRadius();
        double separation = shipRadius + occupiedRadius + SPAWN_GAP_METERS;
        if (Math.hypot(x - position.x, y - position.y) < separation) {
            return Math.nextUp(position.x + separation);
        }
        return x;
    }
}
