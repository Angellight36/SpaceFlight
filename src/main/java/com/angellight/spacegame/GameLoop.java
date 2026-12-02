package com.angellight.spacegame;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.DoubleConsumer;
import com.angellight.engine.SimulationLoop;
import com.angellight.engine.input.KeyboardState;
import com.angellight.engine.input.MouseInput;
import com.angellight.spacegame.math.Vec2;
import com.angellight.spacegame.physics.PhysicalBody;
import com.angellight.spacegame.physics.PhysicsRegistry;
import com.angellight.spacegame.render.RenderableRegistry;
import com.angellight.spacegame.render.WorldPresentation;
import com.angellight.spacegame.ship.SpaceShip;
import com.angellight.spacegame.ship.SpaceShipControls;
import com.angellight.spacegame.ship.SpaceShipIntent;
import com.angellight.spacegame.snapshot.EntitySnapshot;
import com.angellight.spacegame.snapshot.SnapshotContext;
import com.angellight.spacegame.snapshot.SnapshotGenerator;
import com.angellight.spacegame.world.CelestialBody;
import com.angellight.spacegame.world.SimulationEnvironment;

/** Engine/client adapter: samples local controls, chooses physics subdivision and publishes presentation without owning authoritative world state. */
public final class GameLoop implements SimulationLoop {
    /** Existing desktop default, not a requirement of GameSimulation or a headless scheduler. */
    public static final int PHYSICS_SUBSTEPS = 1000;
    private final GameState state;
    private final GameSimulation simulation;
    private final GameState.Player localPlayer;
    private final SpaceShipControls controls;
    private final int physicsSubsteps;
    private final WorldPresentation presentation;
    private final Vec2 playerForce = new Vec2(0, 0);
    private final Vec2 playerThrust = new Vec2(0, 0);
    private float timeAcceleration = 1;
    private final SnapshotGenerator snapshots = new SnapshotGenerator();
    private final DoubleConsumer preparedForces = new PreparedForces();
    private Map<Long, SpaceShipIntent> playerIntents = Map.of();
    private long snapshotUpdate;

    /** Compatibility new-game entry; existing callers keep the same startup environment and registries. */
    public GameLoop(PhysicsRegistry physicsRegistry, RenderableRegistry renderables, SpaceShipControls controls) {
        this(physicsRegistry, renderables, controls, SimulationEnvironment.SOLAR_SYSTEM);
    }

    public GameLoop(PhysicsRegistry physicsRegistry, RenderableRegistry renderables, SpaceShipControls controls, SimulationEnvironment environment) {
        this(GameInitializer.create(physicsRegistry, environment), 1, renderables, controls);
    }

    /** Attaches the existing state and its first player to this client; no generation or player placement occurs. */
    public GameLoop(GameState state, RenderableRegistry renderables, SpaceShipControls controls) {
        this(state, state.getFirstPlayer().id(), renderables, controls);
    }

    public GameLoop(GameState state, long localPlayer, RenderableRegistry renderables, SpaceShipControls controls) {
        this(state, localPlayer, renderables, controls, PHYSICS_SUBSTEPS);
    }

    /** Explicit local association and desktop subdivision allow other clients/schedulers to choose independently. */
    public GameLoop(GameState state, long localPlayer, RenderableRegistry renderables, SpaceShipControls controls, int physicsSubsteps) {
        this.state = Objects.requireNonNull(state, "state");
        this.controls = Objects.requireNonNull(controls, "controls");
        if (physicsSubsteps < 1) throw new IllegalArgumentException("Desktop physics subdivision must be positive");
        this.physicsSubsteps = physicsSubsteps;
        this.localPlayer = state.getPlayer(localPlayer);
        simulation = new GameSimulation(state);
        presentation = new WorldPresentation(state, renderables, localPlayer);
        publishSnapshots();
    }

    public GameState getState() { return state; }
    public SpaceShip getPlayer() { return localPlayer.spacecraft(); }
    public SimulationEnvironment getEnvironment() { return state.getEnvironment(); }

    /** Last client-selected multiplier; state clock contains elapsed simulated seconds, not this input preference. */
    public float getTimeAcceleration() { return timeAcceleration; }

    public EntitySnapshot getPlayerSnapshot() {
        return snapshots.snapshotOf(getPlayer().physicalBody).orElseThrow();
    }

    public Optional<EntitySnapshot> getEntitySnapshot(PhysicalBody body) {
        return snapshots.snapshotOf(body);
    }

    public List<EntitySnapshot> getEntitySnapshots() { return snapshots.snapshots(); }

    private void publishSnapshots() {
        presentation.refresh();
        snapshots.publish(state, playerIntents, new SnapshotContext(snapshotUpdate, state.getSimulationSeconds(), timeAcceleration, state.getEnvironment().getArgument()));
    }

    public CelestialBody getNearestCelestialBody() {
        return state.universe.findNearestBody(getPlayer().physicalBody.getPositionRef());
    }

    /** Presentation-only last prepared force; not needed to resume authoritative physics. */
    public Vec2 getPlayerForce() { return new Vec2(playerForce); }
    public Vec2 getPlayerThrust() { return new Vec2(playerThrust); }

    @Override
    public void step(double secondsPerStep, KeyboardState keyboard, MouseInput mouse) {
        // Collect intent once, in the existing control/time-acceleration order.
        SpaceShipIntent intent = controls.collectIntent(keyboard, mouse, getPlayer());
        float requestedTimeAcceleration = controls.collectTimeAcceleration(keyboard);
        if (!Float.isFinite(requestedTimeAcceleration) || requestedTimeAcceleration < 0) throw new IllegalArgumentException("Time acceleration must be finite and nonnegative");
        timeAcceleration = requestedTimeAcceleration;
        Vec2 thrust = intent.getForce();
        playerThrust.x = thrust.x;
        playerThrust.y = thrust.y;
        playerIntents = Map.of(localPlayer.id(), intent);

        // Pause skips simulation, retaining momentum and the previously applied force sample.
        if (timeAcceleration != 0) simulation.advance(secondsPerStep * timeAcceleration, physicsSubsteps, playerIntents, preparedForces);
        snapshotUpdate++;
        publishSnapshots();
    }

    private final class PreparedForces implements DoubleConsumer {
        @Override public void accept(double simulationSeconds) {
            Vec2 force = getPlayer().physicalBody.getAccumulatedForceRef();
            playerForce.x = force.x;
            playerForce.y = force.y;
            snapshots.capturePreparedForces(state, playerIntents, simulationSeconds);
        }
    }
}
