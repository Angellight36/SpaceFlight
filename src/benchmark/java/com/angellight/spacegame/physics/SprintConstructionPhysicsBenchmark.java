package com.angellight.spacegame.physics;

import java.lang.management.ManagementFactory;
import java.util.Arrays;
import java.util.Locale;

import com.angellight.spacegame.GameSimulation;
import com.angellight.spacegame.construction.PointConnection;
import com.angellight.spacegame.math.Vec3;
import com.angellight.spacegame.physics.JoltPhysicsBenchmark.Fixture;
import com.angellight.spacegame.physics.JoltPhysicsBenchmark.Workload;

/** Common physics fixture driver for Sprint 5 and the pristine 3D baseline. */
public final class SprintConstructionPhysicsBenchmark {
    private static final double DT = 1d / 240;

    private SprintConstructionPhysicsBenchmark() { }

    public static void main(String[] args) {
        int maximum = args.length > 0 ? Integer.parseInt(args[0]) : 1000;
        int samples = args.length > 1 ? Integer.parseInt(args[1]) : 24;
        System.out.println("mode workload bodies ms_step bytes_step sync_us native_us export_us frames_us max_end_error_m");
        for (boolean full : new boolean[] {false, true}) {
            for (Workload workload : new Workload[] {Workload.SPARSE, Workload.CHAIN, Workload.TOUCHING, Workload.CONNECTED_THRUST_TOUCHING}) {
                for (int count : new int[] {10, 100, 500, 1000, 2000}) {
                    if (count <= maximum && (count <= 1000 || workload == Workload.SPARSE))
                        measure(full, workload, count, samples);
                }
            }
        }
    }

    private static void measure(boolean full, Workload workload, int count, int samples) {
        double[][] measures = new double[6][3];
        double error = 0;
        for (int trial = 0; trial < 3; trial++) {
            Fixture fixture = JoltPhysicsBenchmark.createFixture(workload, count);
            if (workload == Workload.CHAIN)
                addHingePoints(fixture);
            try (GameSimulation simulation = full ? new GameSimulation(fixture.state(), 1) : null;
                    JoltPhysicsSpace nativeOnly = full ? null : new JoltPhysicsSpace(fixture.state(), 1)) {
                var physics = full ? simulation.getPhysicsSpace() : nativeOnly;
                for (int step = 0; step < Math.max(12, samples / 2); step++)
                    step(fixture, simulation, physics);
                long sync = 0, execution = 0, export = 0, transform = 0;
                long bytes = allocated();
                long begin = System.nanoTime();
                for (int step = 0; step < samples; step++) {
                    step(fixture, simulation, physics);
                    var profile = physics.stepProfile();
                    sync += profile.synchronizationNanos();
                    execution += profile.nativeNanos();
                    export += profile.exportNanos();
                    transform += profile.frameNanos();
                }
                measures[0][trial] = (System.nanoTime() - begin) / (samples * 1e6);
                measures[1][trial] = (allocated() - bytes) / (double) samples;
                measures[2][trial] = sync / (samples * 1e3);
                measures[3][trial] = execution / (samples * 1e3);
                measures[4][trial] = export / (samples * 1e3);
                measures[5][trial] = transform / (samples * 1e3);
                error = Math.max(error, JoltPhysicsBenchmark.maximumConnectionError(fixture.state()));
            }
        }
        for (double[] metric : measures)
            Arrays.sort(metric);
        System.out.printf(Locale.ROOT, "%s %s %d %.6f %.1f %.3f %.3f %.3f %.3f %.9g%n", full ? "full" : "native", workload == Workload.CHAIN ? "hinged_chain" : workload.label, count, measures[0][1], measures[1][1], measures[2][1], measures[3][1], measures[4][1], measures[5][1], error);
    }

    private static void addHingePoints(Fixture fixture) {
        var registry = fixture.state().construction;
        var points = new java.util.ArrayList<PointConnection>();
        for (var link : registry.getConnections())
            points.add((PointConnection) link);
        for (var link : points) {
            Vec3 a = link.getFirstAttachmentPoint(), b = link.getSecondAttachmentPoint();
            a.z += 0.1;
            b.z += 0.1;
            registry.createConnection(link.getFirstComponentID(), link.getSecondComponentID(), a, b, link.getMaximumForce());
        }
    }

    private static void step(Fixture fixture, GameSimulation simulation, JoltPhysicsSpace physics) {
        if (simulation != null)
            simulation.step(DT);
        else {
            for (var force : fixture.forces())
                force.generateForce();
            physics.step(DT);
        }
    }

    private static long allocated() {
        var bean = ManagementFactory.getThreadMXBean();
        if (bean instanceof com.sun.management.ThreadMXBean counter && counter.isThreadAllocatedMemoryEnabled())
            return counter.getCurrentThreadAllocatedBytes();
        return 0;
    }
}
