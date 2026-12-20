package com.angellight.spacegame.physics;

import java.lang.management.ManagementFactory;
import java.util.Arrays;
import java.util.Locale;

import com.angellight.spacegame.GameInitializer;
import com.angellight.spacegame.GameSimulation;
import com.angellight.spacegame.GameState;
import com.angellight.spacegame.world.SimulationEnvironment;

/** Measures complete solar-system integration at fixed simulated durations. */
public final class CelestialSimulationBenchmark {
    private CelestialSimulationBenchmark() { }

    public static void main(String[] arguments) {
        System.out.println("hz bodies median_ms_per_step bytes_per_step steps_per_second");
        for (int hz : new int[] {120, 240, 600, 2400}) measure(hz);
    }

    private static void measure(int hz) {
        double[] times = new double[3];
        double[] allocations = new double[3];
        int count = 0;
        for (int trial = 0; trial < 3; trial++) {
            GameState state = GameInitializer.createWorld(SimulationEnvironment.SOLAR_SYSTEM);
            count = 0;
            for (var body : state.universe.bodies) count++;
            try (GameSimulation simulation = new GameSimulation(state, 1)) {
                for (int step = 0; step < hz / 4; step++) simulation.advance(1d / hz, 1);
                long before = allocatedBytes();
                long start = System.nanoTime();
                for (int step = 0; step < hz / 2; step++) simulation.advance(1d / hz, 1);
                long elapsed = System.nanoTime() - start;
                long after = allocatedBytes();
                times[trial] = elapsed / (double) (hz / 2) / 1e6;
                allocations[trial] = before < 0 || after < 0 ? -1 : (after - before) / (double) (hz / 2);
            }
        }
        Arrays.sort(times);
        Arrays.sort(allocations);
        System.out.printf(Locale.ROOT, "%d %d %.6f %.1f %.2f%n", hz, count, times[1], allocations[1], 1000 / times[1]);
    }

    private static long allocatedBytes() {
        var bean = ManagementFactory.getThreadMXBean();
        if (!(bean instanceof com.sun.management.ThreadMXBean allocation) || !allocation.isThreadAllocatedMemorySupported()
                || !allocation.isThreadAllocatedMemoryEnabled()) return -1;
        return allocation.getThreadAllocatedBytes(Thread.currentThread().getId());
    }
}
