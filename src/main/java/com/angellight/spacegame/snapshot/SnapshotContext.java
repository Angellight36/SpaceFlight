package com.angellight.spacegame.snapshot;

/**
 * Shared update stamp and presentation status carried consistently by every entity in one publication.
 *
 * @param update publication's monotonic update sequence
 * @param simulationSeconds elapsed simulated seconds at the sampled phase
 * @param timeAcceleration server's effective ratio of simulated time to wall-clock time
 * @param environment identifier of the active simulation environment
 * @param numericalFailurePaused whether a numerical fault has paused authoritative advancement
 */
public record SnapshotContext(long update, double simulationSeconds, float timeAcceleration, String environment, boolean numericalFailurePaused) {
    /**
     * Creates a normal publication context for sources without collision-failure pause state.
     *
     * @param update publication's monotonic update sequence
     * @param simulationSeconds elapsed simulated seconds at the sampled phase
     * @param timeAcceleration server's effective ratio of simulated time to wall-clock time
     * @param environment identifier of the active simulation environment
     */
    public SnapshotContext(long update, double simulationSeconds, float timeAcceleration, String environment) {
        this(update, simulationSeconds, timeAcceleration, environment, false);
    }
}
