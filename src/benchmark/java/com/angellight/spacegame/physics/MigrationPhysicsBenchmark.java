package com.angellight.spacegame.physics;

import java.lang.management.ManagementFactory;
import java.util.Arrays;
import java.util.Locale;

import com.angellight.spacegame.construction.ForceComponent;
import com.angellight.spacegame.GameSimulation;
import com.angellight.spacegame.physics.JoltPhysicsBenchmark.Fixture;
import com.angellight.spacegame.physics.JoltPhysicsBenchmark.Workload;

/** Shared benchmark harness for the 2D baseline and 3D migration. Enable Jolt profiling at JVM startup. */
public final class MigrationPhysicsBenchmark {
    private MigrationPhysicsBenchmark() { }

    public static void main(String[] arguments) {
        int repeats = arguments.length > 0 ? Integer.parseInt(arguments[0]) : 3;
        int maximumCount = arguments.length > 1 ? Integer.parseInt(arguments[1]) : 100;
        if (repeats < 3 || maximumCount < 10 || !Boolean.getBoolean("spaceflight.jolt.profile")) {
            throw new IllegalArgumentException("Use at least three repeats, ten components and enable Jolt profiling");
        }
        boolean full = arguments.length > 2 && arguments[2].equals("full");
        System.out.println("mode " + (full ? "full simulation" : "native construction only"));
        System.out.println("workload bodies hz repeats warmup measured median_ms bytes_per_step sync_us native_us export_us frame_us max_connection_m max_penetration_m steps_per_second");
        for (Workload workload : new Workload[] {Workload.SPARSE, Workload.CHAIN, Workload.TOUCHING, Workload.CONNECTED_THRUST_TOUCHING}) {
            for (int count : new int[] {10, 100, 500}) {
                if (count > maximumCount || count > workload.maximumCount) continue;
                for (int hz : new int[] {120, 240, 600, 2400}) {
                    int warmup = hz / 4;
                    int measured = hz / 2;
                    measure(workload, count, hz, repeats, warmup, measured, full);
                }
            }
        }
    }

    private static void measure(Workload workload, int count, int hz, int repeats, int warmup, int measured, boolean full) {
        double[][] samples = new double[6][repeats];
        double maxError = 0;
        double maxPenetration = 0;
        for (int repeat = 0; repeat < repeats; repeat++) {
            Fixture fixture = JoltPhysicsBenchmark.createFixture(workload, count);
            try (GameSimulation simulation = full ? new GameSimulation(fixture.state(), 1) : null;
                    JoltPhysicsSpace isolated = full ? null : new JoltPhysicsSpace(fixture.state(), 1)) {
                JoltPhysicsSpace physics = full ? simulation.getPhysicsSpace() : isolated;
                advance(fixture, physics, simulation, hz, warmup);
                long allocationStart = allocatedBytes();
                long start = System.nanoTime();
                long sync = 0, nativeTime = 0, export = 0, frame = 0;
                for (int step = 0; step < measured; step++) {
                    advance(fixture, physics, simulation, hz, 1);
                    JoltPhysicsSpace.StepProfile profile = physics.stepProfile();
                    sync += profile.synchronizationNanos();
                    nativeTime += profile.nativeNanos();
                    export += profile.exportNanos();
                    frame += profile.frameNanos();
                    maxPenetration = Math.max(maxPenetration, physics.lastStepMaximumPenetration());
                }
                long elapsed = System.nanoTime() - start;
                long allocationEnd = allocatedBytes();
                samples[0][repeat] = elapsed / (double) measured / 1e6;
                samples[1][repeat] = allocationStart < 0 || allocationEnd < 0 ? -1 : (allocationEnd - allocationStart) / (double) measured;
                samples[2][repeat] = sync / (double) measured / 1000;
                samples[3][repeat] = nativeTime / (double) measured / 1000;
                samples[4][repeat] = export / (double) measured / 1000;
                samples[5][repeat] = frame / (double) measured / 1000;
                maxError = Math.max(maxError, JoltPhysicsBenchmark.maximumConnectionError(fixture.state()));
            }
        }
        for (double[] sample : samples) Arrays.sort(sample);
        int middle = repeats / 2;
        System.out.printf(Locale.ROOT, "%s %d %d %d %d %d %.6f %.1f %.3f %.3f %.3f %.3f %.9g %.9g %.2f%n",
                workload.label, count, hz, repeats, warmup, measured, samples[0][middle], samples[1][middle],
                samples[2][middle], samples[3][middle], samples[4][middle], samples[5][middle],
                maxError, maxPenetration, 1000 / samples[0][middle]);
    }

    private static void advance(Fixture fixture, JoltPhysicsSpace physics, GameSimulation simulation, int hz, int steps) {
        for (int step = 0; step < steps; step++) {
            for (ForceComponent force : fixture.forces()) force.generateForce();
            if (simulation == null) physics.step(1d / hz);
            else simulation.advance(1d / hz, 1);
        }
    }

    private static long allocatedBytes() {
        var bean = ManagementFactory.getThreadMXBean();
        if (!(bean instanceof com.sun.management.ThreadMXBean allocation) || !allocation.isThreadAllocatedMemorySupported()
                || !allocation.isThreadAllocatedMemoryEnabled()) return -1;
        return allocation.getThreadAllocatedBytes(Thread.currentThread().getId());
    }
}
