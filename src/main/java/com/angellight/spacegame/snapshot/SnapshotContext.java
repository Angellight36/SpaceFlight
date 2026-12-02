package com.angellight.spacegame.snapshot;

/** Shared outer-update stamp, simulated seconds and presentation context; paused publications keep simulation time unchanged. */
public record SnapshotContext(long update, double simulationSeconds, float timeAcceleration, String environment) {
}
