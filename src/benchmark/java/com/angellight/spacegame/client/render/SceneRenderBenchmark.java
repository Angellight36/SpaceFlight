package com.angellight.spacegame.client.render;

import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.OptionalDouble;

import com.angellight.engine.render.transform.WorldScale;
import com.angellight.spacegame.client.camera.Camera;
import com.angellight.spacegame.geometry.Box;
import com.angellight.spacegame.geometry.Point;
import com.angellight.spacegame.math.InertiaTensor;
import com.angellight.spacegame.math.Vec3;
import com.angellight.spacegame.snapshot.EntityIdentity;
import com.angellight.spacegame.snapshot.EntitySnapshot;
import com.angellight.spacegame.snapshot.PhysicsSnapshot;
import com.angellight.spacegame.snapshot.SnapshotContext;
import com.angellight.spacegame.snapshot.SnapshotRotation;
import com.angellight.spacegame.snapshot.SnapshotVector;
import com.angellight.spacegame.snapshot.VisualSnapshot;

/** Measures CPU rasterization of a retained component scene, including buffer clearing. */
public final class SceneRenderBenchmark {
    private SceneRenderBenchmark() { }

    public static void main(String[] arguments) {
        int frames = arguments.length == 0 ? 60 : Integer.parseInt(arguments[0]);
        boolean preview = arguments.length > 1 && arguments[1].equals("preview");
        int maximum = arguments.length > 2 ? Integer.parseInt(arguments[2]) : 100;
        System.out.println("objects width height median_ms_per_frame bytes_per_frame");
        for (int count : new int[] {10, 100, 500, 1000}) {
            if (count > maximum) continue;
            for (int width : new int[] {800, 1280}) measure(count, width, width * 9 / 16, frames, preview);
        }
    }

    private static void measure(int count, int width, int height, int frames, boolean preview) {
        RenderableRegistry registry = new RenderableRegistry();
        SnapshotPresentation presentation = new SnapshotPresentation(registry);
        List<EntitySnapshot> entities = new ArrayList<>();
        for (int index = 0; index < count; index++) {
            Vec3 point = new Vec3((index % 10 - 5) * 2, (index / 10 - 2) * 2, (index % 3) * 2);
            PhysicsSnapshot physics = new PhysicsSnapshot(1, 1, SnapshotVector.copyOf(point), SnapshotVector.ZERO, SnapshotVector.ZERO, SnapshotVector.ZERO, SnapshotVector.ZERO, new SnapshotRotation(0, 0, 0, 1), SnapshotVector.ZERO, SnapshotVector.ZERO, SnapshotVector.ZERO, SnapshotVector.ZERO, InertiaTensor.diagonal(1, 1, 1), OptionalDouble.empty());
            VisualSnapshot visual = new VisualSnapshot(new Box(0.5, 0.5, 0.5), Point.ORIGIN, 0xffaabbcc, 0, true, List.of(), List.of());
            entities.add(new EntitySnapshot(new EntityIdentity(index + 1, "body"), new SnapshotContext(1, 0, 1, "benchmark"), Map.of(PhysicsSnapshot.class, physics, VisualSnapshot.class, visual), List.of()));
        }
        presentation.apply(entities);
        Camera camera = new Camera(registry, new WorldScale(10));
        SceneRenderer renderer = new SceneRenderer();
        renderer.setDebug(true);
        if (preview) renderer.setPreview(new Box(0.5, 0.5, 0.5), SceneFrames.ROOT, new Vec3(1, 1, -3), new com.angellight.spacegame.math.Quaternion(), false);
        for (int i = 0; i < 20; i++) renderer.render(registry, camera, width, height);
        double[] times = new double[3];
        double[] allocations = new double[3];
        for (int trial = 0; trial < 3; trial++) {
            long before = allocatedBytes();
            long start = System.nanoTime();
            for (int i = 0; i < frames; i++) renderer.render(registry, camera, width, height);
            times[trial] = (System.nanoTime() - start) / (double) frames / 1e6;
            long after = allocatedBytes();
            allocations[trial] = before < 0 || after < 0 ? -1 : (after - before) / (double) frames;
        }
        Arrays.sort(times);
        Arrays.sort(allocations);
        System.out.printf(Locale.ROOT, "%d %d %d %.3f %.1f%n", count, width, height, times[1], allocations[1]);
    }

    private static long allocatedBytes() {
        var bean = ManagementFactory.getThreadMXBean();
        if (!(bean instanceof com.sun.management.ThreadMXBean allocation) || !allocation.isThreadAllocatedMemorySupported()
                || !allocation.isThreadAllocatedMemoryEnabled()) return -1;
        return allocation.getThreadAllocatedBytes(Thread.currentThread().getId());
    }
}
