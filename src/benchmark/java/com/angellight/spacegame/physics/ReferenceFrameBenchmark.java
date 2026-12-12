package com.angellight.spacegame.physics;

import java.lang.management.ManagementFactory;
import java.util.Arrays;
import java.util.Locale;

import com.angellight.spacegame.GameState;
import com.angellight.spacegame.math.Vec2;
import com.angellight.spacegame.world.BodyFactory;
import com.angellight.spacegame.world.CelestialBody;
import com.angellight.spacegame.world.SimulationEnvironment;

/** Measures live point transforms through identified reference-frame hierarchies. */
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
        for (int index = 0; index < iterations; index++) {
            Vec2 position = ReferenceFrameTransform.transformPosition(fixture.observedParent, fixture.reference, fixture.observed.getPosition(), fixture.state.identities);
            Vec2 velocity = ReferenceFrameTransform.transformVelocity(fixture.observedParent, fixture.reference, fixture.observed.getPosition(), fixture.observed.getVelocity(), fixture.state.identities);
            Vec2 acceleration = ReferenceFrameTransform.transformAcceleration(fixture.observedParent, fixture.reference, fixture.observed.getPosition(), fixture.observed.getVelocity(), fixture.observed.getAcceleration(), fixture.state.identities);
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
        private final GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        private final ImmutableReferenceFrame reference;
        private final ImmutableReferenceFrame observedParent;
        private final PhysicalBody observed;

        private Fixture(int depth) {
            CelestialBody root = BodyFactory.star(state.identification).spawn(state.universe);
            root.setPosition(new Vec2(1e12, -1e12));
            root.setVelocity(new Vec2(10, -20));
            root.setAcceleration(new Vec2(0.1, -0.2));
            root.setAngularVelocity(0.01);
            reference = root;
            ImmutableReferenceFrame parent = root;
            for (int index = 0; index < depth; index++) {
                CelestialBody level = BodyFactory.planet(state.identification).spawn(state.universe);
                level.setParentIDRaw(parent.getID());
                level.setPosition(new Vec2(100 + index, -50 - index));
                level.setVelocity(new Vec2(2, 3));
                level.setAcceleration(new Vec2(0.2, 0.3));
                level.setOrientation(new com.angellight.spacegame.math.Angle2D(0.1));
                level.setAngularVelocity(0.005);
                parent = level;
            }
            observedParent = parent;
            CelestialBody body = BodyFactory.planet(state.identification).spawn(state.universe);
            body.setParentIDRaw(parent.getID());
            body.setPosition(new Vec2(3, 4));
            body.setVelocity(new Vec2(5, 6));
            body.setAcceleration(new Vec2(0.7, 0.8));
            observed = body;
        }
    }
}
