package com.angellight.spacegame;

import java.util.Objects;
import java.util.function.DoubleConsumer;

import com.angellight.spacegame.physics.ConnectionSolver;
import com.angellight.spacegame.physics.GravitySolver;
import com.angellight.spacegame.physics.PhysicsSolver;

/** Advances authoritative forces, connection constraints and parent-relative motion. */
public final class GameSimulation {
    private final GameState state;
    private final GravitySolver gravity;
    private final ConnectionSolver connections;
    private final PhysicsSolver physics;

    public GameSimulation(GameState state) {
        this.state = Objects.requireNonNull(state, "state");
        gravity = new GravitySolver(state.physics, state.identities);
        connections = new ConnectionSolver(state.construction, state.physics, state.identities);
        physics = new PhysicsSolver(state.physics);
    }

    public GameState getState() { return state; }

    public void step(double seconds) {
        advance(seconds, 1, null);
    }

    public void advance(double seconds, int physicsSteps) {
        advance(seconds, physicsSteps, null);
    }

    public void advance(double seconds, int physicsSteps, DoubleConsumer finalPreparedObserver) {
        if (!Double.isFinite(seconds) || seconds <= 0 || physicsSteps < 1) {
            throw new IllegalArgumentException("Duration and subdivisions must be positive");
        }
        double dt = seconds / physicsSteps;
        double start = state.getSimulationSeconds();
        double end = start + seconds;
        if (dt <= 0 || !Double.isFinite(end) || end <= start) {
            throw new IllegalArgumentException("Physics interval or resulting clock is not representable");
        }
        for (int step = 0; step < physicsSteps; step++) {
            connections.correctConstraints();
            state.universe.updateForces();
            gravity.updateForces();
            connections.updateForces();
            if (step == physicsSteps - 1 && finalPreparedObserver != null) {
                finalPreparedObserver.accept(start + step * dt);
            }
            physics.update(dt);
            connections.correctConstraints();
            state.completePhysicsStep(step == physicsSteps - 1 ? end : start + (step + 1) * dt);
        }
    }
}
