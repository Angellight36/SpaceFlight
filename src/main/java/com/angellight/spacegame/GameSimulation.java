package com.angellight.spacegame;

import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.DoubleConsumer;
import com.angellight.spacegame.physics.CollisionSolver;
import com.angellight.spacegame.physics.GravitySolver;
import com.angellight.spacegame.physics.MaterialFailure;
import com.angellight.spacegame.ship.SpaceShip;
import com.angellight.spacegame.ship.SpaceShipIntent;
import com.angellight.spacegame.snapshot.CollisionSnapshot;

/** Executes ordered physics against existing authoritative state, independently of input devices, snapshots, rendering and engine scheduling. */
public final class GameSimulation {
    private final GameState state;
    private final GravitySolver gravity;
    private final CollisionSolver collisions;
    private boolean observeContacts;

    /** Adopts state without initialization, registration, placement or clock changes. */
    public GameSimulation(GameState state) {
        this.state = Objects.requireNonNull(state, "state");
        gravity = new GravitySolver(state.physics);
        collisions = new CollisionSolver(state.physics);
        collisions.setFailureHandler(this::handleFailure);
    }

    /** Converts a failed assigned spacecraft into an unbreakable physical wreck after its interval commits. */
    private void handleFailure(MaterialFailure failure) {
        for (SpaceShip ship : state.spacecraft) {
            if (ship.physicalBody.getID() == failure.bodyId()) {
                ship.becomeWreck();
                return;
            }
        }
    }

    public GameState getState() { return state; }

    /** Returns any material failures since the last drain. */
    public List<MaterialFailure> drainMaterialFailures() { return collisions.drainFailures(); }

    /** Enables contact observation at publication boundaries on the simulation thread. */
    public void enableCollisionDiagnostics() {
        observeContacts = true;
        collisions.beginUpdate(true);
    }

    /** Reads collision diagnostics for the latest completed update keyed by physical body ID. */
    public Map<Long, CollisionSnapshot> collisionDiagnostics() { return collisions.captureDiagnostics(); }

    /** Returns collision trajectory and integration work for the latest advance. */
    public CollisionSolver.Work collisionWork() { return collisions.work(); }

    /** Advances one caller-sized physics interval; missing player intents mean no thrust. */
    public void step(double seconds, Map<Long, SpaceShipIntent> playerIntents) {
        advance(seconds, 1, playerIntents);
    }

    /** Advances an explicit duration using the caller's subdivision. */
    public void advance(double seconds, int physicsSteps, Map<Long, SpaceShipIntent> playerIntents) {
        advance(seconds, physicsSteps, playerIntents, null);
    }

    /**
     * Optional read-only observer samples prepared forces once, before the final
     * interval integrates velocities. Its argument is that preparation's simulation
     * time. This is an observation boundary, not mandatory snapshot generation.
     */
    public void advance(double seconds, int physicsSteps, Map<Long, SpaceShipIntent> playerIntents, DoubleConsumer finalPreparedObserver) {
        if (!Double.isFinite(seconds) || seconds <= 0 || physicsSteps < 1) {
            throw new IllegalArgumentException("Duration must be positive and finite, with at least one physics step");
        }
        double dt = seconds / physicsSteps;
        double start = state.getSimulationSeconds();
        double end = start + seconds;
        if (dt <= 0 || !Double.isFinite(end) || end <= start) {
            throw new IllegalArgumentException("Physics interval or resulting clock is not representable");
        }
        Map<Long, SpaceShipIntent> commands = Map.copyOf(Objects.requireNonNull(playerIntents, "playerIntents"));
        IdentityHashMap<SpaceShip, SpaceShipIntent> intents = new IdentityHashMap<>();
        for (var command : commands.entrySet()) intents.put(state.getPlayer(command.getKey()).spacecraft(), command.getValue());
        collisions.beginUpdate(observeContacts);

        // Prepare all spacecraft, then the hierarchy and pairwise gravity.
        for (int step = 0; step < physicsSteps; step++) {
            for (SpaceShip ship : state.spacecraft) {
                collisions.preserveSurfaceAfterFailure(ship.physicalBody);
                ship.updateForces(intents.getOrDefault(ship, SpaceShipIntent.NONE));
            }
            state.universe.updateForces();
            gravity.updateForces();
            if (step == physicsSteps - 1 && finalPreparedObserver != null) {
                collisions.observePreparedForces(dt, start + step * dt, finalPreparedObserver);
            }
            collisions.advance(dt);
            state.advanceProjectiles(dt);
            state.completePhysicsStep(step == physicsSteps - 1 ? end : start + (step + 1) * dt);
        }
    }
}
