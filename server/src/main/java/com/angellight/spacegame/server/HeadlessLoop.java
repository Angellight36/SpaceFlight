package com.angellight.spacegame.server;

import com.angellight.spacegame.GameSimulation;
import com.angellight.spacegame.GameStateProvider;

import java.util.Map;
import java.util.Objects;
import java.util.OptionalDouble;
import com.angellight.engine.RunCondition;
import com.angellight.engine.Engine.SimulationUpdate;
import com.angellight.engine.SimulationLoop;
import com.angellight.engine.input.KeyboardState;
import com.angellight.engine.input.MouseInput;

/** Advances one fixed headless state using the intervals supplied by Engine. */
public final class HeadlessLoop implements SimulationLoop, SimulationUpdate, AutoCloseable {
    private final GameSimulation simulation;
    private final int substeps;
    private final double endTime;
    private final Runnable onComplete;
    private long updates;

    /**
     * Measures the optional duration from the supplied state's current simulation clock.
     *
     * @param states provider of the active authoritative game state
     * @param substeps positive number of physics subdivisions in each update
     * @param duration optional maximum simulated seconds to advance from the loaded state's current time
     * @param onComplete callback invoked when the simulation reaches its configured end time
     * @throws IllegalArgumentException if substeps are nonpositive or the duration is negative, nonfinite or
     *     unrepresentable
     */
    public HeadlessLoop(GameStateProvider states, int substeps, OptionalDouble duration, Runnable onComplete) {
        if (substeps < 1) {
            throw new IllegalArgumentException("Physics substeps must be positive");
        }
        simulation = new GameSimulation(states.getCurrentGameState());
        this.substeps = substeps;
        this.onComplete = Objects.requireNonNull(onComplete, "onComplete");
        double start = simulation.getState().getSimulationSeconds();
        endTime = endTime(start, duration);
    }

    @Override
    public void step(double secondsPerStep, KeyboardState keyboard, MouseInput mouse) {
        update(secondsPerStep);
    }

    @Override
    public void update(double secondsPerUpdate) {
        // Engine can still deliver the remaining callbacks in a catch-up batch after stop.
        if (isComplete()) {
            return;
        }
        double remaining = endTime - simulation.getState().getSimulationSeconds();
        simulation.advance(Math.min(secondsPerUpdate, remaining), substeps);
        updates++;
        if (isComplete()) {
            onComplete.run();
        }
    }

    /** Stops desktop playback at the same boundary if this loop is used as a SimulationLoop. */
    @Override
    public RunCondition getRunCondition() {
        return this::shouldRun;
    }

    /**
     * Returns true once the optional simulation-time limit has been reached.
     *
     * @return {@code true} once the configured simulation end time is reached
     */
    public boolean isComplete() {
        return simulation.getState().getSimulationSeconds() >= endTime;
    }

    /**
     * Counts completed scheduler updates, including a shortened final update.
     *
     * @return number of simulation updates completed since construction
     */
    public long getUpdates() {
        return updates;
    }

    @Override
    public void close() {
        simulation.close();
    }

    private boolean shouldRun() {
        return !isComplete();
    }

    private static double endTime(double start, OptionalDouble duration) {
        if (duration.isEmpty()) {
            return Double.POSITIVE_INFINITY;
        }
        double seconds = duration.getAsDouble();
        double end = start + seconds;
        if (!Double.isFinite(seconds) || seconds < 0 || !Double.isFinite(end) || (seconds > 0 && end == start)) {
            throw new IllegalArgumentException("Duration must be nonnegative, finite and representable from simulation time " + start);
        }
        return end;
    }
}
