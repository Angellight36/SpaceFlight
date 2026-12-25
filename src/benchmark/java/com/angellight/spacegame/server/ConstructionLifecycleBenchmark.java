package com.angellight.spacegame.server;

import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Locale;

import com.angellight.spacegame.GameState;
import com.angellight.spacegame.construction.ComponentPreset;
import com.angellight.spacegame.network.ConstructionRequest;
import com.angellight.spacegame.network.PacketSerializer;
import com.angellight.spacegame.network.WorldSnapshotPacket;
import com.angellight.spacegame.physics.JoltPhysicsSpace;
import com.angellight.spacegame.serialization.SaveStorage;
import com.angellight.spacegame.snapshot.SnapshotContext;
import com.angellight.spacegame.snapshot.SnapshotGenerator;
import com.angellight.spacegame.snapshot.SnapshotRotation;
import com.angellight.spacegame.snapshot.SnapshotVector;
import com.angellight.spacegame.world.SimulationEnvironment;

/** Measures the new authoritative edit, topology, snapshot, and file round-trip paths. */
public final class ConstructionLifecycleBenchmark {
    private static final SnapshotRotation IDENTITY = new SnapshotRotation(0, 0, 0, 1);
    private static final String SAVE = "fixture.save";

    private ConstructionLifecycleBenchmark() { }

    public static void main(String[] args) throws Exception {
        Path parent = Path.of("build", "reports", "sprint5");
        Files.createDirectories(parent);
        Path scratch = Files.createTempDirectory(parent, "lifecycle-");
        SaveStorage storage = new SaveStorage(scratch);
        try {
            System.out.println("bodies place_remove_us attach_detach_us topology_step_us snapshot_encode_us snapshot_bytes save_ms load_ms file_bytes edit_bytes_per_pass");
            for (int count : new int[] {10, 100, 500, 1000})
                measure(count, storage);
        } finally {
            Files.deleteIfExists(scratch.resolve(SAVE));
            Files.deleteIfExists(scratch);
        }
    }

    private static void measure(int count, SaveStorage storage) throws Exception {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        var construction = new ConstructionService(state);
        construction.join(1, 1);
        long root = state.universe.getID().getValue();
        for (int i = 0; i < count; i++) {
            var part = ComponentPreset.BLOCK.create(state.construction, state.universe.getID());
            part.setPosition(new com.angellight.spacegame.math.Vec3(i * 5d, 0, 0));
            state.construction.registerForPhysics(part);
            state.construction.registerForCollision(part);
        }
        long sequence = 0;
        long first = apply(construction, ++sequence, new ConstructionRequest.Place(ComponentPreset.BLOCK, root, false, new SnapshotVector(0, 5, 0), IDENTITY));
        long second = apply(construction, ++sequence, new ConstructionRequest.Place(ComponentPreset.BLOCK, first, false, new SnapshotVector(1, 0, 0), IDENTITY));
        var attach = new ConstructionRequest.Attach(first, second, new SnapshotVector(0.5, 0, 0), new SnapshotVector(1, 0, 0), ConstructionRequest.Joint.RIGID);
        var detach = new ConstructionRequest.Detach(first, second, -1);
        var place = new ConstructionRequest.Place(ComponentPreset.PLATE, root, false, new SnapshotVector(0, 0, 5), IDENTITY);
        var snapshots = new SnapshotGenerator();
        var context = new SnapshotContext(1, 0, 1, "empty-space");
        double[][] values = new double[9][9];
        try (JoltPhysicsSpace physics = new JoltPhysicsSpace(state, 1)) {
            for (int trial = -4; trial < 9; trial++) {
                long bytes = allocated();
                long start = System.nanoTime();
                long id = apply(construction, ++sequence, place);
                apply(construction, ++sequence, new ConstructionRequest.Remove(id));
                double edits = micros(start);
                start = System.nanoTime();
                apply(construction, ++sequence, attach);
                apply(construction, ++sequence, detach);
                double connections = micros(start);
                double allocation = allocated() - bytes;
                apply(construction, ++sequence, attach);
                start = System.nanoTime();
                physics.step(1d / 240);
                double topology = micros(start);
                start = System.nanoTime();
                snapshots.publish(state, context, construction::ownerOf);
                String encoded = PacketSerializer.serialize(new WorldSnapshotPacket(context, snapshots.snapshots()));
                double publication = micros(start);
                start = System.nanoTime();
                storage.save(SAVE, state);
                double saved = micros(start) / 1000;
                start = System.nanoTime();
                GameState loaded = storage.load(SAVE);
                double loadedTime = micros(start) / 1000;
                if (loaded.construction.connectionCount() != 3)
                    throw new IllegalStateException("Lost the saved connection");
                apply(construction, ++sequence, detach);
                physics.step(1d / 240);
                if (trial >= 0) {
                    double[] sample = {edits, connections, topology, publication, encoded.getBytes(java.nio.charset.StandardCharsets.UTF_8).length, saved, loadedTime, Files.size(storage.getSaveDirectory().resolve(SAVE)), allocation};
                    for (int metric = 0; metric < values.length; metric++)
                        values[metric][trial] = sample[metric];
                }
            }
        }
        for (double[] metric : values)
            Arrays.sort(metric);
        System.out.printf(Locale.ROOT, "%d %.3f %.3f %.3f %.3f %.0f %.3f %.3f %.0f %.0f%n", count + 2, values[0][4], values[1][4], values[2][4], values[3][4], values[4][4], values[5][4], values[6][4], values[7][4], values[8][4]);
    }

    private static long apply(ConstructionService service, long sequence, ConstructionRequest.Edit edit) {
        var result = service.apply(1, new ConstructionRequest(1, sequence, edit));
        if (!result.accepted())
            throw new IllegalStateException(result.message());
        return result.entity();
    }

    private static double micros(long start) { return (System.nanoTime() - start) / 1000d; }

    private static long allocated() {
        var info = ManagementFactory.getThreadMXBean();
        return info instanceof com.sun.management.ThreadMXBean counter && counter.isThreadAllocatedMemoryEnabled() ? counter.getCurrentThreadAllocatedBytes() : 0;
    }
}
