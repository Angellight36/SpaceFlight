package com.angellight.spacegame.physics;

import java.lang.management.ManagementFactory;
import java.util.Arrays;
import java.util.Locale;

import com.angellight.spacegame.IDGenerator;
import com.angellight.spacegame.math.Vec2;

/** Measures live position, velocity and acceleration transforms through cached frame paths. */
public final class ReferenceFrameBenchmark {
    private static volatile double checksum;

    private ReferenceFrameBenchmark() { }

    public static void main(String[] args) {
        int iterations = args.length == 0 ? 250_000 : Integer.parseInt(args[0]);
        System.out.println("depth iterations median_ns_per_position_velocity_acceleration median_cpu_ns_per_set median_allocated_bytes_per_set checksum");
        for (int depth = 0; depth <= 8; depth = depth == 0 ? 1 : depth + 1) {
            Fixture fixture = new Fixture(depth);
            run(fixture, Math.max(10_000, iterations / 10));
            double[] wallSamples = new double[3];
            double[] cpuSamples = new double[3];
            double[] allocationSamples = new double[3];
            for (int trial = 0; trial < wallSamples.length; trial++) {
                long allocationStart = allocatedBytes();
                long cpuStart = cpuNanos();
                long wallStart = System.nanoTime();
                run(fixture, iterations);
                wallSamples[trial] = (System.nanoTime() - wallStart) / (double) iterations;
                cpuSamples[trial] = (cpuNanos() - cpuStart) / (double) iterations;
                long allocationEnd = allocatedBytes();
                allocationSamples[trial] = allocationStart < 0 || allocationEnd < 0 ? -1 : (allocationEnd - allocationStart) / (double) iterations;
            }
            Arrays.sort(wallSamples);
            Arrays.sort(cpuSamples);
            Arrays.sort(allocationSamples);
            System.out.printf(Locale.ROOT, "%d %d %.2f %.2f %.2f %.9g%n", depth, iterations, wallSamples[1], cpuSamples[1], allocationSamples[1], checksum);
        }
    }

    private static void run(Fixture fixture, int iterations) {
        double total = checksum;
        for (int i = 0; i < iterations; i++) {
            Vec2 position = fixture.reference.getPos(fixture.observed);
            Vec2 velocity = fixture.reference.getVel(fixture.observed);
            Vec2 acceleration = fixture.reference.getAccel(fixture.observed);
            total += position.x + velocity.y + acceleration.x;
        }
        checksum = total;
    }

    private static long cpuNanos() {
        var bean = ManagementFactory.getThreadMXBean();
        return bean.isCurrentThreadCpuTimeSupported() && bean.isThreadCpuTimeEnabled() ? bean.getCurrentThreadCpuTime() : 0;
    }

    private static long allocatedBytes() {
        var bean = ManagementFactory.getThreadMXBean();
        if (!(bean instanceof com.sun.management.ThreadMXBean allocationBean)) {
            return -1;
        }
        if (!allocationBean.isThreadAllocatedMemorySupported() || !allocationBean.isThreadAllocatedMemoryEnabled()) {
            return -1;
        }
        return allocationBean.getThreadAllocatedBytes(Thread.currentThread().getId());
    }

    private static final class Fixture {
        private final ReferenceFrame reference;
        private final PhysicalBody observed;

        private Fixture(int depth) {
            IDGenerator ids = new IDGenerator();
            PhysicalBody root = new PhysicalBody(ids, 1);
            root.setPosition(1e12, -1e12);
            root.setVelocity(10, -20);
            root.setAcceleration(0.1, -0.2);
            root.setAngularVelocity(0.01);
            ReferenceFrame parent = root.getCoordinateFrame();
            for (int i = 0; i < depth; i++) {
                PhysicalBody level = new PhysicalBody(ids, 1);
                level.setReferenceFrame(parent);
                level.setLocalPosition(100 + i, -50 - i);
                level.setLocalVelocity(2, 3);
                level.setLocalAcceleration(0.2, 0.3);
                level.setLocalHeading(0.1);
                level.setLocalAngularVelocity(0.005);
                parent = level.getCoordinateFrame();
            }
            reference = root.getCoordinateFrame();
            observed = new PhysicalBody(ids, 1);
            observed.setReferenceFrame(parent);
            observed.setLocalPosition(3, 4);
            observed.setLocalVelocity(5, 6);
            observed.setLocalAcceleration(0.7, 0.8);
        }
    }
}
