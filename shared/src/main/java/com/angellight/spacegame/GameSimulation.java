package com.angellight.spacegame;

import java.util.Objects;
import java.util.function.DoubleConsumer;

import com.angellight.spacegame.construction.Component;
import com.angellight.spacegame.construction.ForceComponent;

import com.angellight.spacegame.physics.GravitySolver;
import com.angellight.spacegame.physics.JoltPhysicsSpace;
import com.angellight.spacegame.physics.PhysicsSolver;

/** Coordinates SpaceFlight's celestial forces and hierarchy with Jolt's construction-body simulation. */
public final class GameSimulation implements AutoCloseable {
    private final GameState state;
    private final GravitySolver gravity;
    private final PhysicsSolver celestialMotion;
    private final JoltPhysicsSpace physics;

    public GameSimulation(GameState state) {
        this(state, Math.max(1, Math.min(4, Runtime.getRuntime().availableProcessors() - 1)));
    }

    /** Creates the simulation with an explicit Jolt worker count for controlled execution and measurement. */
    public GameSimulation(GameState state, int workerCount) {
        this.state = Objects.requireNonNull(state, "state");
        gravity = new GravitySolver(state.physics, state.identities);
        celestialMotion = new PhysicsSolver(state.universe.bodies, state.identities);
        physics = new JoltPhysicsSpace(state, workerCount);
    }

    public GameState getState() { return state; }

    /** {@return the Jolt system used for component motion, constraints and contacts} */
    public JoltPhysicsSpace getPhysicsSpace() { return physics; }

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
            state.universe.updateForces();
            for (Component component : state.construction.getComponents()) {
                if (component instanceof ForceComponent force && state.physics.contains(force)) {
                    force.generateForce();
                }
            }
            gravity.updateForces();
            gravity.captureCelestialAccelerations(state.universe.bodies);
            if (step == physicsSteps - 1 && finalPreparedObserver != null) {
                finalPreparedObserver.accept(start + step * dt);
            }
            celestialMotion.integrateForces(dt);
            physics.prepareStep(dt);
            celestialMotion.integrateMotion(dt);
            physics.step(dt);
            gravity.correctCelestialVelocities(state.universe.bodies, dt);
            state.completePhysicsStep(step == physicsSteps - 1 ? end : start + (step + 1) * dt);
        }
    }

    @Override
    public void close() {
        physics.close();
    }
}
