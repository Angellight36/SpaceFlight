package com.angellight.spacegame.physics;

import java.io.IOException;
import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.util.Arrays;
import java.util.Locale;

import com.angellight.spacegame.construction.ForceComponent;
import com.angellight.spacegame.physics.JoltPhysicsBenchmark.Fixture;
import com.angellight.spacegame.physics.JoltPhysicsBenchmark.Workload;
import com.sun.management.ThreadMXBean;

/** Measures the same construction fixtures with allocation, phase and frequency diagnostics. */
public final class JoltRefinementBenchmark {
    private static final ThreadMXBean THREADS = (ThreadMXBean) ManagementFactory.getThreadMXBean();
    private static final long THREAD = Thread.currentThread().getId();
    private static final boolean PROFILE = Boolean.getBoolean("spaceflight.jolt.profile");
    private static final String LABEL = System.getProperty("spaceflight.benchmark.label", "refined");

    private JoltRefinementBenchmark() { }

    public static void main(String[] args) throws Exception {
        if (!THREADS.isThreadAllocatedMemoryEnabled()) THREADS.setThreadAllocatedMemoryEnabled(true);
        String mode = args.length > 0 ? args[0] : "matrix";
        if (mode.equals("memory")) {
            memory(Workload.valueOf(args[1]), Integer.parseInt(args[2]));
            return;
        }
        int repeats = args.length > 1 ? Integer.parseInt(args[1]) : 3;
        int warmup = args.length > 2 ? Integer.parseInt(args[2]) : 10;
        int measured = args.length > 3 ? Integer.parseInt(args[3]) : 30;
        int workers = args.length > 4 ? Integer.parseInt(args[4]) : 1;
        if (repeats < 3 || warmup < 1 || measured < 1 || workers < 1) throw new IllegalArgumentException("Invalid measurement parameters");
        System.out.println("label workload components workers hz repeats warmup steps ms_per_step ms_per_sim_s bytes_per_step bytes_per_component MB_per_s gc_count gc_ms sync_ms native_ms export_ms frame_ms max_gap_m max_penetration_m contacts");
        if (mode.equals("frequency")) {
            for (Workload workload : Workload.values()) {
                for (int hz : new int[] {120, 240, 600, 2400}) {
                    measure(workload, 100, workers, hz, repeats, Math.max(1, hz / 10), hz / 2, true);
                }
            }
        } else if (mode.equals("matrix")) {
            for (Workload workload : Workload.values()) {
                for (int count : new int[] {10, 100, 500, 1000, 5000}) {
                    if (count <= workload.maximumCount) measure(workload, count, workers, 240, repeats, warmup, measured, false);
                }
            }
        } else if (mode.equals("single")) {
            measure(Workload.valueOf(args[5]), Integer.parseInt(args[6]), workers, Integer.parseInt(args[7]), repeats, warmup, measured, false);
        } else {
            throw new IllegalArgumentException("Use matrix, frequency, single or memory");
        }
    }

    private static void measure(Workload workload, int count, int workers, int hz, int repeats, int warmup, int measured, boolean stability) {
        double[] times = new double[repeats];
        double[] bytes = new double[repeats];
        double[] sync = new double[repeats];
        double[] nativeTime = new double[repeats];
        double[] export = new double[repeats];
        double[] frame = new double[repeats];
        long gcCount = 0;
        long gcTime = 0;
        double gap = 0;
        double penetration = 0;
        int contacts = 0;
        double rate = 0;
        for (int repeat = 0; repeat < repeats; repeat++) {
            Fixture fixture = JoltPhysicsBenchmark.createFixture(workload, count);
            if (stability && workload == Workload.CONNECTED_THRUST_TOUCHING) {
                for (int index = 0; index < fixture.forces().size(); index += 2) fixture.forces().get(index).setThrottle(0);
            }
            try (JoltPhysicsSpace physics = new JoltPhysicsSpace(fixture.state(), workers)) {
                advance(fixture, physics, warmup, hz, null);
                long gcBefore = gc(false);
                long timeBefore = gc(true);
                long allocated = THREADS.getThreadAllocatedBytes(THREAD);
                long start = System.nanoTime();
                long[] phases = new long[4];
                advance(fixture, physics, measured, hz, PROFILE ? phases : null);
                long elapsed = System.nanoTime() - start;
                long used = THREADS.getThreadAllocatedBytes(THREAD) - allocated;
                times[repeat] = elapsed / (measured * 1e6);
                bytes[repeat] = used / (double) measured;
                rate += used / (double) elapsed * 1000 / repeats;
                gcCount += gc(false) - gcBefore;
                gcTime += gc(true) - timeBefore;
                sync[repeat] = phases[0] / (measured * 1e6);
                nativeTime[repeat] = phases[1] / (measured * 1e6);
                export[repeat] = phases[2] / (measured * 1e6);
                frame[repeat] = phases[3] / (measured * 1e6);
                gap = Math.max(gap, physics.maximumConnectionError());
                penetration = Math.max(penetration, physics.lastStepMaximumPenetration());
                contacts = Math.max(contacts, physics.lastStepContactCount());
            }
        }
        if (stability) {
            Fixture fixture = JoltPhysicsBenchmark.createFixture(workload, count);
            if (workload == Workload.CONNECTED_THRUST_TOUCHING) {
                for (int index = 0; index < fixture.forces().size(); index += 2) fixture.forces().get(index).setThrottle(0);
            }
            try (JoltPhysicsSpace physics = new JoltPhysicsSpace(fixture.state(), workers)) {
                for (int step = 0; step < warmup + measured; step++) {
                    advance(fixture, physics, 1, hz, null);
                    if (step % Math.max(1, hz / 20) == 0 || step == warmup + measured - 1) {
                        gap = Math.max(gap, physics.maximumConnectionError());
                        penetration = Math.max(penetration, physics.lastStepMaximumPenetration());
                    }
                }
            }
        }
        double ms = median(times);
        double allocation = median(bytes);
        System.out.printf(Locale.ROOT, "%s %s %d %d %d %d %d %d %.6f %.3f %.0f %.1f %.2f %d %d %.6f %.6f %.6f %.6f %.9g %.9g %d%n", LABEL, workload.label, count, workers, hz, repeats, warmup, measured, ms, ms * hz, allocation, allocation / count, rate, gcCount, gcTime, median(sync), median(nativeTime), median(export), median(frame), gap, penetration, contacts);
    }

    private static void advance(Fixture fixture, JoltPhysicsSpace physics, int steps, int hz, long[] phases) {
        for (int step = 0; step < steps; step++) {
            for (ForceComponent force : fixture.forces()) force.generateForce();
            physics.step(1d / hz);
            if (phases != null) {
                JoltPhysicsSpace.StepProfile profile = physics.stepProfile();
                phases[0] += profile.synchronizationNanos();
                phases[1] += profile.nativeNanos();
                phases[2] += profile.exportNanos();
                phases[3] += profile.frameNanos();
            }
        }
    }

    private static double median(double[] values) {
        Arrays.sort(values);
        return values[values.length / 2];
    }

    private static long gc(boolean time) {
        long result = 0;
        for (GarbageCollectorMXBean collector : ManagementFactory.getGarbageCollectorMXBeans()) {
            result += Math.max(0, time ? collector.getCollectionTime() : collector.getCollectionCount());
        }
        return result;
    }

    private static void memory(Workload workload, int count) throws Exception {
        Fixture warmup = JoltPhysicsBenchmark.createFixture(Workload.SPARSE, 1);
        try (JoltPhysicsSpace physics = new JoltPhysicsSpace(warmup.state(), 1)) {
            advance(warmup, physics, 2, 240, null);
        }
        System.gc();
        long before = privateBytes();
        Fixture fixture = JoltPhysicsBenchmark.createFixture(workload, count);
        long javaOnly = privateBytes();
        try (JoltPhysicsSpace physics = new JoltPhysicsSpace(fixture.state(), 1)) {
            advance(fixture, physics, 10, 240, null);
            long loaded = privateBytes();
            System.out.printf(Locale.ROOT, "%s %s %d private_before=%d java_fixture_delta=%d native_and_jvm_delta=%d%n", LABEL, workload.label, count, before, javaOnly - before, loaded - javaOnly);
        }
        System.gc();
        System.out.println("private_after_close=" + privateBytes());
    }

    private static long privateBytes() throws IOException, InterruptedException {
        Process process = new ProcessBuilder("powershell.exe", "-NoProfile", "-Command", "(Get-Process -Id " + ProcessHandle.current().pid() + ").PrivateMemorySize64").start();
        String value = new String(process.getInputStream().readAllBytes()).trim();
        if (process.waitFor() != 0) throw new IOException("Unable to read process private bytes");
        return Long.parseLong(value);
    }
}
