package com.angellight.spacegame.physics;

import java.lang.management.ManagementFactory;
import java.util.Arrays;
import java.util.Locale;

import com.angellight.spacegame.GameState;
import com.angellight.spacegame.math.Quaternion;
import com.angellight.spacegame.math.Vec3;
import com.angellight.spacegame.world.BodyFactory;
import com.angellight.spacegame.world.CelestialBody;
import com.angellight.spacegame.world.SimulationEnvironment;

/** Measures live point transforms through identified reference-frame hierarchies. */
public final class ReferenceFrameBenchmark {
    private static volatile double checksum;

    private ReferenceFrameBenchmark() { }

    public static void main(String[] args) {
        int iterations = args.length == 0 ? 200_000 : Integer.parseInt(args[0]);
        System.out.println("hierarchy workload mode iterations median_wall_ns_per_query median_cpu_ns_per_query median_bytes_per_query checksum");
        measure("same-parent", new Fixture(1, 1), iterations);
        measure("cross-hierarchy", new Fixture(5, 3), iterations);
    }

    private static void measure(String hierarchy, Fixture fixture, int iterations) {
        for (Workload workload : Workload.values()) {
            measure(hierarchy, workload, fixture, iterations, false);
            measure(hierarchy, workload, fixture, iterations, true);
        }
    }

    private static void measure(String hierarchy, Workload workload, Fixture fixture, int iterations, boolean reuse) {
        run(fixture, workload, Math.max(80_000, iterations), reuse);
        double[] wallSamples = new double[5];
        double[] cpuSamples = new double[5];
        double[] allocationSamples = new double[5];
        for (int trial = 0; trial < wallSamples.length; trial++) {
            long allocationStart = allocatedBytes();
            long cpuStart = cpuNanos();
            long wallStart = System.nanoTime();
            run(fixture, workload, iterations, reuse);
            wallSamples[trial] = (System.nanoTime() - wallStart) / (double) iterations;
            cpuSamples[trial] = (cpuNanos() - cpuStart) / (double) iterations;
            long allocationEnd = allocatedBytes();
            allocationSamples[trial] = allocationStart < 0 || allocationEnd < 0 ? -1 : (allocationEnd - allocationStart) / (double) iterations;
        }
        Arrays.sort(wallSamples);
        Arrays.sort(cpuSamples);
        Arrays.sort(allocationSamples);
        int median = wallSamples.length / 2;
        String mode = reuse ? "reused" : "direct";
        System.out.printf(Locale.ROOT, "%s %s %s %d %.2f %.2f %.2f %.9g%n", hierarchy, workload, mode, iterations, wallSamples[median], cpuSamples[median], allocationSamples[median], checksum);
    }

    private static void run(Fixture fixture, Workload workload, int iterations, boolean reuse) {
        if (reuse) {
            runReused(fixture, workload, iterations);
        } else {
            runDirect(fixture, workload, iterations);
        }
    }

    private static void runDirect(Fixture fixture, Workload workload, int iterations) {
        double total = 0;
        for (int index = 0; index < iterations; index++) {
            fixture.point.x = 3 + (index & 127) * 0.01;
            Vec3 position = ReferenceFrameTransform.transformPosition(fixture.source, fixture.target, fixture.point, fixture.state.identities);
            if (workload == Workload.SPATIAL) {
                Quaternion orientation = ReferenceFrameTransform.transformOrientation(fixture.source, fixture.target, fixture.orientation, fixture.state.identities);
                total += position.x + position.y + orientation.w();
            } else {
                Vec3 velocity = ReferenceFrameTransform.transformVelocity(fixture.source, fixture.target, fixture.point, fixture.velocity, fixture.state.identities);
                Vec3 acceleration = ReferenceFrameTransform.transformAcceleration(fixture.source, fixture.target, fixture.point, fixture.velocity, fixture.acceleration, fixture.state.identities);
                total += position.x + velocity.y + acceleration.x;
            }
        }
        checksum = total;
    }

    private static void runReused(Fixture fixture, Workload workload, int iterations) {
        double total = 0;
        for (int index = 0; index < iterations; index++) {
            fixture.point.x = 3 + (index & 127) * 0.01;
            if (workload == Workload.SPATIAL) {
                ReferenceFrameTransform.resolveSpatial(fixture.source, fixture.target, fixture.state.identities, fixture.spatial);
                fixture.spatial.transformPosition(fixture.point, fixture.positionOutput);
                fixture.spatial.transformOrientation(fixture.orientation, fixture.orientationOutput);
                total += fixture.positionOutput.x + fixture.positionOutput.y + fixture.orientationOutput.w();
            } else {
                ReferenceFrameTransform.resolveKinematic(fixture.source, fixture.target, fixture.state.identities, fixture.kinematic);
                fixture.kinematic.transformPosition(fixture.point, fixture.positionOutput);
                fixture.kinematic.transformVelocity(fixture.point, fixture.velocity, fixture.velocityOutput);
                fixture.kinematic.transformAcceleration(fixture.point, fixture.velocity, fixture.acceleration, fixture.accelerationOutput);
                total += fixture.positionOutput.x + fixture.velocityOutput.y + fixture.accelerationOutput.x;
            }
        }
        checksum = total;
    }

    private enum Workload {
        SPATIAL,
        KINEMATIC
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
        private final ImmutableReferenceFrame source;
        private final ImmutableReferenceFrame target;
        private final Vec3 point = new Vec3(3, 4, 2);
        private final Vec3 velocity = new Vec3(5, 6, -1);
        private final Vec3 acceleration = new Vec3(0.7, 0.8, 0.4);
        private final Quaternion orientation = rotation(0.1, 0.2, 0.3);
        private final SpatialTransform spatial = new SpatialTransform();
        private final KinematicTransform kinematic = new KinematicTransform();
        private final Vec3 positionOutput = new Vec3(0, 0, 0);
        private final Vec3 velocityOutput = new Vec3(0, 0, 0);
        private final Vec3 accelerationOutput = new Vec3(0, 0, 0);
        private final Quaternion orientationOutput = new Quaternion();

        private static Quaternion rotation(double x, double y, double z) {
            Quaternion result = new Quaternion();
            Quaternion.fromRotationVector(new Vec3(x, y, z), result);
            return result;
        }

        private Fixture(int sourceDepth, int targetDepth) {
            CelestialBody root = BodyFactory.star(state.identification).spawn(state.universe);
            root.setPosition(new Vec3(1e12, -1e12, 0));
            root.setVelocity(new Vec3(10, -20, 0));
            root.setAcceleration(new Vec3(0.1, -0.2, 0));
            root.setAngularVelocity(new Vec3(0.002, 0.003, 0.01));
            source = branch(root, sourceDepth, -1);
            target = branch(root, targetDepth, 1);
        }

        private ImmutableReferenceFrame branch(ImmutableReferenceFrame parent, int depth, double sign) {
            for (int index = 0; index < depth; index++) {
                CelestialBody level = BodyFactory.planet(state.identification).spawn(state.universe);
                level.changeParentID(parent.getID(), state.identities);
                level.setPosition(new Vec3(sign * (100 + index), -50 + index, 0));
                level.setVelocity(new Vec3(2, 3, 0));
                level.setAcceleration(new Vec3(0.2, 0.3, 0));
                level.setOrientation(rotation(sign * 0.04, 0.02, sign * 0.1));
                level.setAngularVelocity(new Vec3(0.002, sign * 0.003, sign * 0.005));
                level.setAngularAcceleration(new Vec3(0.001, 0, sign * 0.003));
                parent = level;
            }
            return parent;
        }
    }
}
