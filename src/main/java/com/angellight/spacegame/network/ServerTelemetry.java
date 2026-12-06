package com.angellight.spacegame.network;

/** Server-thread wall-clock rates and average stage costs for the latest sampling window. */
record ServerTelemetry(double ticksPerSecond, double substepsPerSecond, double snapshotsPerSecond, long physicsNanos, long snapshotNanos, long serializationNanos, int configuredSubsteps) {
    static final ServerTelemetry EMPTY = new ServerTelemetry(0, 0, 0, 0, 0, 0, 0);

    /** Accumulates actual executed work, including catch-up, and rotates once per wall-clock second. */
    static final class Meter {
        private long start = System.nanoTime();
        private long ticks;
        private long steps;
        private long snapshots;
        private long physics;
        private long generation;
        private long serialization;
        private ServerTelemetry latest = EMPTY;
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
}
