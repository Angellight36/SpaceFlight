package com.angellight.spacegame;

import java.awt.EventQueue;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.DoubleConsumer;
import com.angellight.engine.SimulationLoop;
import com.angellight.engine.input.KeyboardState;
import com.angellight.engine.input.MouseInput;
import com.angellight.engine.render.transform.WorldScale;
import com.angellight.spacegame.client.camera.Camera;
import com.angellight.spacegame.client.camera.CameraControls;
import com.angellight.spacegame.client.inspection.EntityInspection;
import com.angellight.spacegame.client.inspection.InspectionObservation;
import com.angellight.spacegame.math.Vec2;
import com.angellight.spacegame.physics.PhysicalBody;
import com.angellight.spacegame.client.render.GridControls;
import com.angellight.spacegame.client.render.OrbitControls;
import com.angellight.spacegame.client.render.OrbitOverlay;
import com.angellight.spacegame.client.render.PhysicsHud;
import com.angellight.spacegame.client.render.RenderableRegistry;
import com.angellight.spacegame.client.render.WorldGrid;
import com.angellight.spacegame.client.render.WorldPresentation;
import com.angellight.spacegame.ship.SpaceShip;
import com.angellight.spacegame.client.input.SpaceShipControls;
import com.angellight.spacegame.ship.SpaceShipIntent;
import com.angellight.spacegame.snapshot.EntitySnapshot;
import com.angellight.spacegame.snapshot.SnapshotContext;
import com.angellight.spacegame.snapshot.SnapshotGenerator;
import com.angellight.spacegame.client.ui.InteractiveUIComponent;
import com.angellight.spacegame.client.ui.UIRegistry;
import com.angellight.spacegame.world.CelestialBody;
import com.angellight.spacegame.world.SimulationEnvironment;
import com.angellight.spacegame.server.ServerLoop;

/**
 * Engine/client adapter that coordinates desktop input,
 * simulation advancement and presentation.
 */
public final class GameLoop implements SimulationLoop {

    /** Default physics subdivision for the desktop simulation. */
    public static final int PHYSICS_SUBSTEPS = ServerLoop.DEFAULT_PHYSICS_SUBSTEPS;

    private final GameStateProvider stateProvider;
    private final long localPlayerKey;
    private final AtomicReference<Replacement> pendingReplacement = new AtomicReference<>();
    private GameSimulation simulation;
    private GameState.Player localPlayer;
    private final SpaceShipControls controls;
    private final int physicsSubsteps;

    private final WorldPresentation presentation;
    private final Camera camera;
    private final EntityInspection inspection;
    private final WorldGrid grid;
    private final OrbitOverlay orbit;

    private final CameraControls cameraControls;
    private final GridControls gridControls;
    private final OrbitControls orbitControls;

    private final Vec2 playerForce = new Vec2(0, 0);
    private final Vec2 playerThrust = new Vec2(0, 0);

    private float timeAcceleration = 1;

    private final SnapshotGenerator snapshots = new SnapshotGenerator();
    private final DoubleConsumer preparedForces = new PreparedForces();

    private Map<Long, SpaceShipIntent> playerIntents = Map.of();
    private long snapshotUpdate;
    private boolean pointerRoutingSuspended;

    private final UIRegistry uiElements;

    /**
     * Attaches an existing state, selected local player,
     * controls and visuals to the desktop game loop.
     */
    public GameLoop(GameStateProvider stateProvider, long localPlayer, RenderableRegistry renderables, UIRegistry uiElements, SpaceShipControls controls, int physicsSubsteps) {
        this.stateProvider = Objects.requireNonNull(stateProvider, "stateProvider");
        localPlayerKey = localPlayer;
        this.controls = Objects.requireNonNull(controls, "controls");

        if (physicsSubsteps < 1) {
            throw new IllegalArgumentException("Desktop physics subdivision must be positive");
        }

        this.physicsSubsteps = physicsSubsteps;
        GameState state = stateProvider.getCurrentGameState();
        this.localPlayer = resolveLocalPlayer(state);

        simulation = new GameSimulation(state);
        presentation = new WorldPresentation(renderables);

        // Register visuals before the camera selects its initial target.
        presentation.refresh(state, getPlayer());
        publishSnapshots(state);

        camera = new Camera(renderables, new WorldScale(state.getEnvironment().getInitialPixelsPerWorldUnit()));
        inspection = new EntityInspection(this::getEntitySnapshots, getPlayerSnapshot().identity());
        InspectionObservation observation = new InspectionObservation(inspection);
        grid = new WorldGrid();
        orbit = new OrbitOverlay(observation);

        this.uiElements = Objects.requireNonNull(uiElements, "uiElements");
        uiElements.register(observation);
        uiElements.register(grid);
        uiElements.register(orbit);
        uiElements.register(new PhysicsHud(observation));

        if (controls instanceof InteractiveUIComponent interactive) {
            uiElements.register(interactive);
        }

        cameraControls = new CameraControls(camera);
        gridControls = new GridControls(grid);
        orbitControls = new OrbitControls(orbit);
    }

    @Override
    public void step(double secondsPerStep, KeyboardState keyboard, MouseInput mouse) {
        Replacement replacement = pendingReplacement.getAndSet(null);
        GameState state = stateProvider.getCurrentGameState();
        if (replacement != null) {
            if (replacement.state() != state) {
                replaceState(replacement, mouse);
                replacement.completion().complete(true);
                return;
            }
            replacement.completion().complete(false);
        }

        // Presentation controls.
        orbitControls.update(keyboard);
        gridControls.update(keyboard);
        uiElements.beginInputTick();
        double cameraWheelRotation = pointerRoutingSuspended ? 0 : uiElements.routeMouse(mouse);
        uiElements.update();
        cameraControls.update(secondsPerStep, keyboard, cameraWheelRotation);

        // Simulation controls.
        SpaceShipIntent intent = controls.collectIntent(keyboard, getPlayer());
        updateTimeAcceleration(keyboard);
        updatePlayerIntent(intent);

        // Advance the simulation.
        advanceSimulation(secondsPerStep);

        // Refresh presentation.
        snapshotUpdate++;
        presentation.refresh(state, getPlayer());
        publishSnapshots(state);
    }

    /**
     * Queues a validated candidate for the start of an engine tick. The caller
     * hands over the candidate and must stop mutating it. The latest accepted
     * request wins if several arrive before the next tick.
     *
     * @return a receipt that completes with true after installation, or false if superseded or already active
     * @throws IllegalArgumentException if the local player or its physical registration is missing
     */
    public CompletableFuture<Boolean> requestStateReplacement(GameState candidate) {
        Objects.requireNonNull(candidate, "candidate");
        CompletableFuture<Boolean> completion = new CompletableFuture<>();
        Replacement previous = pendingReplacement.getAndSet(new Replacement(candidate, resolveLocalPlayer(candidate), completion));
        if (previous != null) {
            previous.completion().complete(false);
        }
        return completion.copy();
    }

    private GameState.Player resolveLocalPlayer(GameState state) {
        GameState.Player player = state.getPlayer(localPlayerKey);
        for (PhysicalBody body : state.physics.bodies) {
            if (body == player.spacecraft().physicalBody) {
                return player;
            }
        }
        throw new IllegalArgumentException("Local player's physical body is not registered: " + localPlayerKey);
    }

    private void replaceState(Replacement replacement, MouseInput mouse) {
        GameState state = replacement.state();
        uiElements.cancelPointerInteractions(mouse);
        // The host may run more steps before refreshing its mouse-to-world viewport.
        if (EventQueue.isDispatchThread()) {
            pointerRoutingSuspended = true;
            EventQueue.invokeLater(this::resumePointerRouting);
        }

        simulation = new GameSimulation(state);
        localPlayer = replacement.player();
        playerIntents = Map.of();
        playerForce.x = 0;
        playerForce.y = 0;
        playerThrust.x = 0;
        playerThrust.y = 0;

        presentation.detach();
        presentation.refresh(state, getPlayer());
        camera.setWorldScale(new WorldScale(state.getEnvironment().getInitialPixelsPerWorldUnit()));
        camera.follow(getPlayer().renderable);

        snapshotUpdate++;
        publishSnapshots(state);
        inspection.resetSelection(getPlayerSnapshot().identity());
        stateProvider.setCurrentGameState(state);
    }

    private void resumePointerRouting() {
        pointerRoutingSuspended = false;
    }

    /**
     * Collects and validates the requested simulation time multiplier.
     */
    private void updateTimeAcceleration(KeyboardState keyboard) {
        float requested = controls.collectTimeAcceleration(keyboard);

        if (!Float.isFinite(requested) || requested < 0) {
            throw new IllegalArgumentException("Time acceleration must be finite and nonnegative");
        }

        timeAcceleration = requested;
    }

    /**
     * Records the local player's intent and requested thrust.
     */
    private void updatePlayerIntent(SpaceShipIntent intent) {
        playerIntents = Map.of(localPlayer.id(), intent);
    }

    /**
     * Advances the simulation using the current intents and time multiplier.
     * A paused simulation retains its existing physical state.
     */
    private void advanceSimulation(double secondsPerStep) {
        if (timeAcceleration != 0) {
            simulation.advance(secondsPerStep * timeAcceleration, physicsSubsteps, playerIntents, preparedForces);
        } else {
            getPlayer().clearThrust();
        }
        Vec2 thrust = getPlayer().getThrust();
        playerThrust.x = thrust.x;
        playerThrust.y = thrust.y;
    }

    /**
     * Publishes a shared observation of the current simulation state.
     */
    private void publishSnapshots(GameState state) {
        snapshots.publish(state, playerIntents, new SnapshotContext(snapshotUpdate, state.getSimulationSeconds(), timeAcceleration, state.getEnvironment().getArgument()));
    }

    public GameState getState() {
        return stateProvider.getCurrentGameState();
    }

    public Camera getCamera() {
        return camera;
    }

    /** The inspection selected for this client's HUD and orbit overlay. */
    public EntityInspection getInspection() {
        return inspection;
    }

    public WorldGrid getGrid() {
        return grid;
    }

    public OrbitOverlay getOrbitOverlay() {
        return orbit;
    }

    public SpaceShip getPlayer() {
        return localPlayer.spacecraft();
    }

    public SimulationEnvironment getEnvironment() {
        return getState().getEnvironment();
    }

    /**
     * Returns the client-selected simulation time multiplier.
     */
    public float getTimeAcceleration() {
        return timeAcceleration;
    }

    public EntitySnapshot getPlayerSnapshot() {
        return snapshots.snapshotOf(getPlayer().physicalBody).orElseThrow();
    }

    public Optional<EntitySnapshot> getEntitySnapshot(PhysicalBody body) {
        return snapshots.snapshotOf(body);
    }

    public List<EntitySnapshot> getEntitySnapshots() {
        return snapshots.snapshots();
    }

    public CelestialBody getNearestCelestialBody() {
        return getState().universe.findNearestBody(getPlayer().physicalBody.getPosition());
    }

    /**
     * Returns a copy of the player's last prepared force.
     */
    public Vec2 getPlayerForce() {
        return new Vec2(playerForce);
    }

    /**
     * Returns a copy of the player's requested thrust.
     */
    public Vec2 getPlayerThrust() {
        return new Vec2(playerThrust);
    }

    private final class PreparedForces implements DoubleConsumer {

        @Override
        public void accept(double simulationSeconds) {
            Vec2 force = getPlayer().physicalBody.getAccumulatedForceRef();

            playerForce.x = force.x;
            playerForce.y = force.y;

            snapshots.capturePreparedForces(simulation.getState(), playerIntents, simulationSeconds);
        }
    }

    private record Replacement(GameState state, GameState.Player player, CompletableFuture<Boolean> completion) { }
}
