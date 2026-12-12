package com.angellight.spacegame.server;

import com.angellight.spacegame.network.ServerTelemetry;

/** Accumulates actual executed work, including catch-up, and rotates once per wall-clock second. */
final class ServerTelemetryMeter {
    private long start = System.nanoTime();
    private long ticks;
    private long steps;
    private long snapshots;
    private long physics;
    private long generation;
    private long serialization;
    private ServerTelemetry latest = new ServerTelemetry(0, 0, 0, 0, 0, 0, 0);
    private int configuredSubsteps;

    void configure(int substeps) {
        configuredSubsteps = substeps;
        latest = new ServerTelemetry(0, 0, 0, 0, 0, 0, substeps);
    }

    void finishTick(long now, int substeps, long physicsNanos, long snapshotNanos, long serializationNanos, boolean published) {
        ticks++;
        steps += substeps;
        physics += physicsNanos;
        if (published) {
            snapshots++;
            generation += snapshotNanos;
            serialization += serializationNanos;
        }
        long elapsed = now - start;
        if (elapsed < 1_000_000_000L) {
            return;
        }
        double seconds = elapsed / 1e9;
        latest = new ServerTelemetry(ticks / seconds, steps / seconds, snapshots / seconds, average(physics, ticks), average(generation, snapshots), average(serialization, snapshots), configuredSubsteps);
        start = now;
        ticks = steps = snapshots = physics = generation = serialization = 0;
    }

    ServerTelemetry latest() { return latest; }

    private static long average(long sum, long count) { return count == 0 ? 0 : sum / count; }
}
