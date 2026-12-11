package com.angellight.spacegame.client.inspection;

import com.angellight.spacegame.GameSimulation;
import com.angellight.spacegame.GameState;
import com.angellight.spacegame.server.ServerLoop;
import com.angellight.spacegame.IDGenerator;
import com.angellight.spacegame.world.SimulationEnvironment;

import com.angellight.spacegame.GameInitializer;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.DoubleConsumer;
import java.util.function.LongSupplier;
import com.angellight.spacegame.physics.GravitySolver;
import com.angellight.spacegame.physics.PhysicalBody;
import com.angellight.spacegame.physics.PhysicsRegistry;
import com.angellight.spacegame.ship.SpaceShipIntent;
import com.angellight.spacegame.snapshot.BodyReference;
import com.angellight.spacegame.snapshot.EntitySnapshot;
import com.angellight.spacegame.snapshot.ForceBreakdownSnapshot;
import com.angellight.spacegame.snapshot.SnapshotContext;
import com.angellight.spacegame.snapshot.SnapshotGenerator;
import com.angellight.spacegame.snapshot.SnapshotVector;
import com.angellight.spacegame.world.Universe;

/** Rendering-free paired pipeline timings plus isolated diagnostic/formatting costs; reports noise rather than asserting speed. */
public final class ForceDiagnosticsBenchmark {
    private static final int SUBSTEPS = ServerLoop.DEFAULT_PHYSICS_SUBSTEPS;
    private static final ThreadMXBean CPU = ManagementFactory.getThreadMXBean();
    @SuppressWarnings("unused")
    private static volatile Object sink;

    private ForceDiagnosticsBenchmark() {
    }

    public static void main(String[] arguments) {
        int frames = arguments.length > 0 ? Integer.parseInt(arguments[0]) : 2400;
        int repeats = arguments.length > 1 ? Integer.parseInt(arguments[1]) : 5;
        if (frames < 1 || repeats < 1) {
            throw new IllegalArgumentException("Frame and repeat counts must be positive");
        }
        if (!CPU.isCurrentThreadCpuTimeSupported()) {
            throw new IllegalStateException("Current-thread CPU timing unavailable on this JVM");
        }
        if (!CPU.isThreadCpuTimeEnabled()) {
            CPU.setThreadCpuTimeEnabled(true);
        }
        System.out.printf(Locale.ROOT, "JVM %s; %s; %d substeps; %d updates/trial at nominal 240 Hz; diagnostics 10 Hz%n", System.getProperty("java.version"), System.getProperty("os.arch"), SUBSTEPS, frames);
        for (int mode = 0; mode < 3; mode++) pipeline(mode, 480);
        double[][] cpu = new double[3][repeats];
        double[][] wall = new double[3][repeats];
        for (int trial = 0; trial < repeats; trial++) {
            for (int offset = 0; offset < 3; offset++) {
                int mode = (trial + offset) % 3;
                Measurement result = pipeline(mode, frames);
                cpu[mode][trial] = result.cpuNanos() / frames;
                wall[mode][trial] = result.wallNanos() / frames;
                System.out.printf(Locale.ROOT, "trial=%d mode=%d CPU=%.3f us/update wall=%.3f us/update calculations=%d%n", trial + 1, mode, cpu[mode][trial] / 1e3, wall[mode][trial] / 1e3, result.calculations());
            }
        }
        String[] names = {"disabled", "enabled: numerical diagnostics", "enabled: diagnostics + text formatting"};
        double baseline = median(cpu[0]);
        for (int mode = 0; mode < 3; mode++) {
            double value = median(cpu[mode]);
            System.out.printf(Locale.ROOT, "%s: median CPU %.3f us/update, wall %.3f us/update; delta from disabled %+.2f%%%n", names[mode], value / 1e3, median(wall[mode]) / 1e3, 100 * (value - baseline) / baseline);
        }
        System.out.println("Small pipeline differences are scheduler/JIT/GC noise; isolated costs below estimate the direct incremental work. No rasterization/layout is timed.");
        for (int count : new int[] {4, 64, 256}) isolated(count);
    }

    private static Measurement pipeline(int mode, int frames) {
        GameState state = GameInitializer.create(SimulationEnvironment.SOLAR_SYSTEM);
        GameSimulation simulation = new GameSimulation(state);
        SnapshotGenerator snapshots = new SnapshotGenerator();
        Map<Long, SpaceShipIntent> intents = Map.of();
        DoubleConsumer samples = new ForceSample(state, snapshots, intents);
        snapshots.publish(state, intents, new SnapshotContext(0, 0, 1, state.getEnvironment().getArgument()));
        Clock clock = new Clock();
        EntityInspection inspection = new EntityInspection(snapshots::snapshots, snapshots.snapshotOf(state.getFirstPlayer().spacecraft().physicalBody).orElseThrow().identity(), clock);
        inspection.setDetailedForcesEnabled(mode != 0);
        ForceBreakdownSnapshot previous = null;
        long cpu = CPU.getCurrentThreadCpuTime();
        long wall = System.nanoTime();
        for (int frame = 0; frame < frames; frame++) {
            simulation.advance(1d / 240, SUBSTEPS, intents, samples);
            snapshots.publish(state, intents, new SnapshotContext(frame + 1, state.getSimulationSeconds(), 1, state.getEnvironment().getArgument()));
            clock.nanos = Math.round((frame + 1) * 1e9 / 240);
            sink = inspection.get();
            ForceBreakdownSnapshot result = inspection.getForceBreakdown().orElse(null);
            if (mode == 2 && result != previous) {
                sink = ForceBreakdownText.format(result);
            }
            else {
                sink = result;
            }
            previous = result;
        }
        return new Measurement(CPU.getCurrentThreadCpuTime() - cpu, System.nanoTime() - wall, inspection.getDiagnosticCalculationCount());
    }

    private static void isolated(int count) {
        IDGenerator identification = new IDGenerator();
        PhysicsRegistry registry = new PhysicsRegistry(identification);
        for (int index = 0; index < count; index++) {
            PhysicalBody body = new PhysicalBody(identification, 1e12 + index * 1e10);
            body.setPosition(index * 1e5, (index % 7) * 1e5);
            body.setVelocity(0, index + 1);
            registry.bodies.add(body);
        }
        new GravitySolver(registry).updateForces(); // untimed setup, not a diagnostic system-wide solve
        SnapshotGenerator snapshots = new SnapshotGenerator();
        snapshots.capturePreparedForces(registry);
        snapshots.publish(registry, new Universe(identification), null, SnapshotVector.ZERO, new SnapshotContext(1, 1, 1, "benchmark"));
        List<EntitySnapshot> entities = snapshots.snapshots();
        EntitySnapshot selected = SnapshotGenerator.inspect(entities.get(0), BodyReference.from(entities.get(1)));
        ForceBreakdownSnapshot example = ForceDiagnostics.calculate(entities, selected);
        for (int warm = 0; warm < 1000; warm++) sink = ForceDiagnostics.calculate(entities, selected);
        for (int mode = 0; mode < 2; mode++) {
            long startWall = System.nanoTime();
            long startCpu = CPU.getCurrentThreadCpuTime();
            int iterations = 0;
            do {
                for (int batch = 0; batch < 25; batch++) {
                    sink = mode == 0 ? ForceDiagnostics.calculate(entities, selected) : ForceBreakdownText.format(example);
                    iterations++;
                }
            } while (System.nanoTime() - startWall < 300_000_000L);
            double perCall = (double) (CPU.getCurrentThreadCpuTime() - startCpu) / iterations;
            System.out.printf(Locale.ROOT, "%d bodies; %d pair checks/refresh; %s CPU %.3f us/refresh; %.4f ms/outer-update amortized at 10/240 Hz%n", count, example.gravityEvaluations(), mode == 0 ? "reconstruction" : "text formatting", perCall / 1e3, perCall / 1e6 * 10 / 240);
        }
    }

    private static double median(double[] values) {
        double[] sorted = values.clone();
        Arrays.sort(sorted);
        return sorted[sorted.length / 2];
    }

    private record Measurement(long cpuNanos, long wallNanos, long calculations) { }
    private static final class Clock implements LongSupplier {
        private long nanos;
        @Override public long getAsLong() { return nanos; }
    }
    private record ForceSample(GameState state, SnapshotGenerator snapshots, Map<Long, SpaceShipIntent> intents) implements DoubleConsumer {
        @Override public void accept(double seconds) { snapshots.capturePreparedForces(state, intents, seconds); }
    }
}
