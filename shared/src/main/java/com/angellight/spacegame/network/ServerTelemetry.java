package com.angellight.spacegame.network;

/** Server-thread wall-clock rates and average stage costs for the latest sampling window. */
public record ServerTelemetry(double ticksPerSecond, double substepsPerSecond, double snapshotsPerSecond, long physicsNanos, long snapshotNanos, long serializationNanos, int configuredSubsteps) {
    public static final ServerTelemetry EMPTY = new ServerTelemetry(0, 0, 0, 0, 0, 0, 0);
}
