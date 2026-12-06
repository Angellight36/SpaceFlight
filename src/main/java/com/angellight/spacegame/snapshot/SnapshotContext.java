package com.angellight.spacegame.snapshot;

/** Shared update stamp and presentation status carried consistently by every entity in one publication. */
public record SnapshotContext(long update, double simulationSeconds, float timeAcceleration, String environment, boolean numericalFailurePaused) {
    /** Creates a normal publication context for sources without collision-failure pause state. */
    public SnapshotContext(long update, double simulationSeconds, float timeAcceleration, String environment) {
        this(update, simulationSeconds, timeAcceleration, environment, false);
    }
}
