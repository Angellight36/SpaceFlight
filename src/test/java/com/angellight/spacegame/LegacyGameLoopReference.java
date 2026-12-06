package com.angellight.spacegame;

import java.util.Objects;
import com.angellight.engine.SimulationLoop;
import com.angellight.engine.input.KeyboardState;
import com.angellight.engine.input.MouseInput;
import com.angellight.spacegame.physics.GravitySolver;
import com.angellight.spacegame.physics.CollisionSolver;
import com.angellight.spacegame.physics.PhysicsRegistry;
import com.angellight.spacegame.render.RenderableRegistry;
import com.angellight.spacegame.ship.SpaceShip;
import com.angellight.spacegame.ship.SpaceShipControls;
import com.angellight.spacegame.ship.SpaceShipIntent;
import com.angellight.spacegame.world.Universe;
import com.angellight.spacegame.world.UniverseGenerator;
import com.angellight.spacegame.world.CelestialBody;
import com.angellight.spacegame.world.StarSystem;
import com.angellight.spacegame.world.SimulationEnvironment;
import com.angellight.spacegame.math.Vec2;
import com.angellight.spacegame.snapshot.EntitySnapshot;
import com.angellight.spacegame.snapshot.SnapshotContext;
import com.angellight.spacegame.snapshot.SnapshotGenerator;
import com.angellight.spacegame.snapshot.SnapshotVector;
import java.util.List;
import java.util.Optional;
import com.angellight.spacegame.physics.PhysicalBody;

/** Frozen pre-refactor desktop pipeline for exact state/snapshot regression comparisons. */
final class LegacyGameLoopReference implements SimulationLoop {

    /** Shared integration setting; substeps divide the engine step without changing its total elapsed time. */
    public static final int PHYSICS_SUBSTEPS = GameLoop.PHYSICS_SUBSTEPS;
    private final SpaceShip player;
    private final Universe universe;
    private final SpaceShipControls controls;
    private final PhysicsRegistry physicsRegistry;
    private final GravitySolver gravitySolver;
    private final CollisionSolver collisionSolver;
    private final SimulationEnvironment environment;
    private final Vec2 playerForce = new Vec2(0, 0);
    private final Vec2 playerThrust = new Vec2(0, 0);
    private float timeAcceleration = 1;
    private final SnapshotGenerator snapshots = new SnapshotGenerator();
    private long snapshotUpdate;
    private double simulationSeconds;

    public LegacyGameLoopReference(PhysicsRegistry physicsRegistry, RenderableRegistry renderables, SpaceShipControls controls) {
        this(physicsRegistry, renderables, controls, SimulationEnvironment.SOLAR_SYSTEM);
    }

    /** Selects startup contents without changing force preparation, contact solving or integration. */
    public LegacyGameLoopReference(PhysicsRegistry physicsRegistry, RenderableRegistry renderables, SpaceShipControls controls, SimulationEnvironment environment) {
        this.controls = Objects.requireNonNull(controls, "controls");
        this.physicsRegistry = Objects.requireNonNull(physicsRegistry, "physicsRegistry");
        this.environment = Objects.requireNonNull(environment, "environment");
        gravitySolver = new GravitySolver(physicsRegistry);
        collisionSolver = new CollisionSolver(physicsRegistry);
        universe = new Universe(physicsRegistry.getIdentification());
        // Match the adopted GameState's ID allocation before comparing entity snapshots.
        physicsRegistry.getIdentification().nextID();
        UniverseGenerator.generate(physicsRegistry.getIdentification(), universe, physicsRegistry, renderables, environment);
        player = new SpaceShip(physicsRegistry.getIdentification(), physicsRegistry, renderables).spawn();
        placePlayerOnSurface();
        publishSnapshots();
    }

    private void placePlayerOnSurface() {
        for (StarSystem system : universe.starSystems) {
            for (CelestialBody body : system.bodies) {
                if (body.getKind() == CelestialBody.Kind.PLANET) {
                    Vec2 position = body.physicalBody.getPosition();
                    double separation = body.physicalBody.getCollider().getRadius() + player.physicalBody.getCollider().getGeometry().support(-1, 0);
                    player.physicalBody.setReferenceFrame(body.physicalBody.getCoordinateFrame());
                    player.physicalBody.setPosition(position.x + separation, position.y);
                    player.physicalBody.setHeading(new com.angellight.spacegame.math.Angle2D(0));
                    player.physicalBody.setAngularVelocity(body.physicalBody.getAngularVelocity());
                    Vec2 velocity = body.physicalBody.getVelocity();
                    velocity.y += body.physicalBody.getAngularVelocity() * separation;
                    player.physicalBody.setVelocity(velocity);
                    return;
                }
            }
        }
        // With no celestial surface, the new player's default state is rest at the origin.
    }

    public SpaceShip getPlayer() {
        return player;
    }

    public SimulationEnvironment getEnvironment() {
        return environment;
    }

    /** Last selected simulation-time multiplier; camera and input still use the original engine duration. */
    public float getTimeAcceleration() {
        return timeAcceleration;
    }

    public EntitySnapshot getPlayerSnapshot() {
        return snapshots.snapshotOf(player.physicalBody).orElseThrow();
    }

    /** Allows later inspection of any registered entity without putting observation logic on that entity. */
    public Optional<EntitySnapshot> getEntitySnapshot(PhysicalBody body) {
        return snapshots.snapshotOf(body);
    }

    public List<EntitySnapshot> getEntitySnapshots() {
        return snapshots.snapshots();
    }

    private void publishSnapshots() {
        snapshots.publish(physicsRegistry, universe, player, SnapshotVector.copyOf(playerThrust), new SnapshotContext(snapshotUpdate, simulationSeconds, timeAcceleration, environment.getArgument()));
    }

    /** Returns the celestial body with the nearest surface to the player, or null in empty space. */
    public CelestialBody getNearestCelestialBody() {
        return universe.findNearestBody(player.physicalBody.getPositionRef());
    }

    /** Last prepared total force, before contact impulses, retained for presentation after integration clears forces. */
    public Vec2 getPlayerForce() {
        return new Vec2(playerForce);
    }

    /** Last sampled control force in world axes, independently of gravity and contact impulses. */
    public Vec2 getPlayerThrust() {
        return new Vec2(playerThrust);
    }

    @Override
    public void step(double secondsPerStep, KeyboardState keyboard, MouseInput mouse) {
        // Collect intent once.
        SpaceShipIntent intent = controls.collectIntent(keyboard, player);
        float requestedTimeAcceleration = controls.collectTimeAcceleration(keyboard);
        if (!Float.isFinite(requestedTimeAcceleration) || requestedTimeAcceleration < 0) {
            throw new IllegalArgumentException("Time acceleration must be finite and nonnegative");
        }
        timeAcceleration = requestedTimeAcceleration;
        if (timeAcceleration == 0) {
            player.clearThrust();
            playerThrust.x = playerThrust.y = 0;
            snapshotUpdate++;
            publishSnapshots();
            return;
        }
        double dt = secondsPerStep * timeAcceleration / PHYSICS_SUBSTEPS;

        // Prepare forces, constrain contact, and integrate each substep.
        for (int i = 0; i < PHYSICS_SUBSTEPS; i++) {
            player.updateForces(intent);
            Vec2 thrust = player.getThrust();
            playerThrust.x = thrust.x;
            playerThrust.y = thrust.y;
            universe.updateForces();
            gravitySolver.updateForces();
            Vec2 force = player.physicalBody.getAccumulatedForceRef();
            playerForce.x = force.x;
            playerForce.y = force.y;
            if (i == PHYSICS_SUBSTEPS - 1) {
                snapshots.capturePreparedForces(physicsRegistry, player, SnapshotVector.copyOf(playerThrust), simulationSeconds + i * dt);
            }
            physicsRegistry.updateVelocities(dt);
            collisionSolver.resolve();
            physicsRegistry.updatePositions(dt);
            collisionSolver.resolve();
        }
        simulationSeconds += secondsPerStep * timeAcceleration;
        snapshotUpdate++;
        publishSnapshots();
    }
}
