package com.angellight.spacegame.combat;

import java.lang.management.ManagementFactory;
import java.util.Arrays;
import java.util.Map;

import com.angellight.spacegame.GameSimulation;
import com.angellight.spacegame.GameState;
import com.angellight.spacegame.world.SimulationEnvironment;

/** Measures authoritative physics cost for sparse worlds with increasing projectile counts. */
public final class ProjectileLoadBenchmark {
    private static final double UPDATE_SECONDS = 1.0 / 240;
    private static final int PHYSICS_SUBSTEPS = 10;

    private ProjectileLoadBenchmark() { }

    public static void main(String[] args) {
        String[] counts = args.length > 0 ? args[0].split(",") : new String[] {"16", "64", "128"};
        int updates = args.length > 1 ? Integer.parseInt(args[1]) : 240;
        int repeats = args.length > 2 ? Integer.parseInt(args[2]) : 5;
        if (updates < 1 || repeats < 1) {
            throw new IllegalArgumentException("update and repeat counts must be positive");
        }
        System.out.println("projectiles repeats updates subdivisions median_wall_ns_per_update median_cpu_ns_per_update cpu_ms_per_simulated_second");
        for (String text : counts) {
            int count = Integer.parseInt(text);
            if (count < 1 || count > 256) {
                throw new IllegalArgumentException("benchmark count must be between 1 and 256");
            }
            long[] wall = new long[repeats];
            long[] cpu = new long[repeats];
            for (int repeat = 0; repeat < repeats; repeat++) {
                Sample sample = measure(count, updates);
                wall[repeat] = sample.wallNanos() / updates;
                cpu[repeat] = sample.cpuNanos() / updates;
            }
            Arrays.sort(wall);
            Arrays.sort(cpu);
            long medianWall = wall[repeats / 2];
            long medianCpu = cpu[repeats / 2];
            double cpuPerSecond = medianCpu / UPDATE_SECONDS;
            System.out.printf(java.util.Locale.ROOT, "%d %d %d %d %d %d %.3f%n", count, repeats, updates, PHYSICS_SUBSTEPS, medianWall, medianCpu, cpuPerSecond / 1_000_000);
        }
    }

    private static Sample measure(int count, int updates) {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        for (int index = 0; index < count; index++) {
            Projectile projectile = new Projectile(state.identification, state.physics, StarterProjectileLauncher.PROJECTILE_MASS_KILOGRAMS, StarterProjectileLauncher.PROJECTILE_RADIUS_METERS);
            projectile.getPhysicalBody().setPosition((index % 16) * 5.0, (index / 16) * 5.0);
            projectile.getPhysicalBody().setVelocity((index % 3) * 0.1, (index % 5) * -0.1);
            state.registerProjectile(projectile);
        }
        GameSimulation simulation = new GameSimulation(state);
        for (int index = 0; index < 60; index++) simulation.advance(UPDATE_SECONDS, PHYSICS_SUBSTEPS, Map.of());
        long cpuStart = cpuNanos();
        long wallStart = System.nanoTime();
        for (int index = 0; index < updates; index++) simulation.advance(UPDATE_SECONDS, PHYSICS_SUBSTEPS, Map.of());
        return new Sample(System.nanoTime() - wallStart, cpuNanos() - cpuStart);
    }

    private static long cpuNanos() {
        var bean = ManagementFactory.getThreadMXBean();
        return bean.isCurrentThreadCpuTimeSupported() && bean.isThreadCpuTimeEnabled() ? bean.getCurrentThreadCpuTime() : 0;
    }

    private record Sample(long wallNanos, long cpuNanos) { }
}
