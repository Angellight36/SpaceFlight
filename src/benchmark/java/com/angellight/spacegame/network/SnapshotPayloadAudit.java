package com.angellight.spacegame.network;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

import com.angellight.engine.input.KeyboardState;
import com.angellight.engine.input.MouseButton;
import com.angellight.engine.input.MouseInput;
import com.angellight.engine.render.transform.WorldScale;
import com.angellight.spacegame.client.ClientLoop;
import com.angellight.spacegame.server.ServerLoop;
import com.angellight.spacegame.GameInitializer;
import com.angellight.spacegame.client.camera.Camera;
import com.angellight.spacegame.math.Vec2;
import com.angellight.spacegame.network.transport.InProcessTransport;
import com.angellight.spacegame.network.transport.Transport;
import com.angellight.spacegame.network.transport.TransportEvent;
import com.angellight.spacegame.network.transport.TransportOptions;
import com.angellight.spacegame.client.render.RenderableRegistry;
import com.angellight.spacegame.ship.SpaceShipIntent;
import com.angellight.spacegame.client.ui.UIRegistry;
import com.angellight.spacegame.world.SimulationEnvironment;

/** Counts existing UTF-8 snapshot fields and benchmarks compression without changing protocol behavior. */
public final class SnapshotPayloadAudit {
    private static final int SAMPLES = 24;
    private static final int BATCH = 96;
    private static final int BATCHES = 12;
    private static final ThreadMXBean CPU = ManagementFactory.getThreadMXBean();

    private SnapshotPayloadAudit() { }

    public static void main(String[] args) throws IOException {
        System.out.println("Independent gzip frames, batched elapsed timings and aggregate thread CPU");
        audit(SimulationEnvironment.SOLAR_SYSTEM, 1);
        audit(SimulationEnvironment.SOLAR_SYSTEM, 2);
        audit(SimulationEnvironment.SINGLE_PLANET, 1);
        audit(SimulationEnvironment.EMPTY_SPACE, 1);
        auditInput();
    }

    private static void auditInput() {
        try (var listener = InProcessTransport.listen(TransportOptions.DEFAULT); Transport link = listener.connect()) {
            var loop = new ServerLoop(GameInitializer.createWorld(SimulationEnvironment.EMPTY_SPACE), listener, 1);
            var renderables = new RenderableRegistry();
            var client = new ClientLoop(link, renderables, new Camera(renderables, new WorldScale(1)), new UIRegistry());
            KeyboardState keys = new KeyboardState();
            double tick = 1.0 / 240;
            loop.update(tick);
            client.step(tick, keys, new MouseInput(false, 0, 0, Set.of()));
            loop.update(tick);
            client.step(tick, keys, new MouseInput(false, 0, 0, Set.of()));
            client.step(tick, keys, mouse(400));
            for (int i = 0; i < 240; i++) client.step(tick, keys, mouse(401 + i % 90));
            printIntents(listener, "240 varying drag samples");
            for (int i = 0; i < 240; i++) client.step(tick, keys, mouse(460));
            printIntents(listener, "240 stationary drag samples");
            client.step(tick, keys, new MouseInput(false, 0, 0, Set.of()));
            printIntents(listener, "release");
        }
    }

    private static MouseInput mouse(int x) {
        return new MouseInput(true, 0, 0, x, 300, Set.of(MouseButton.PRIMARY));
    }

    private static void printIntents(Transport listener, String label) {
        TransportEvent event;
        int count = 0;
        long bytes = 0;
        while ((event = listener.pollEvent()) != null) {
            if (event instanceof TransportEvent.Message message && PacketSerializer.deserialize(message.payload()) instanceof SpaceShipIntentPacket) {
                count++;
                bytes += message.payloadBytes();
            }
        }
        System.out.printf(Locale.ROOT, "input %s packets=%d payloadBytes=%d%n", label, count, bytes);
    }

    private static void audit(SimulationEnvironment environment, int players) throws IOException {
        var samples = samples(environment, players);
        long total = 0;
        Map<String, Long> entityBytes = new TreeMap<>();
        Map<String, Long> componentBytes = new TreeMap<>();
        Map<String, Long> details = new TreeMap<>();
        Map<Category, Long> categories = new EnumMap<>(Category.class);
        List<byte[]> payloads = new ArrayList<>();
        for (String text : samples) {
            WorldSnapshotPacket packet = (WorldSnapshotPacket) PacketSerializer.deserialize(text);
            List<String> names = new ArrayList<>();
            for (var entity : packet.entities()) names.add(entity.identity().name());
            byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
            payloads.add(bytes);
            total += bytes.length;
            analyze(text, names, entityBytes, componentBytes, details, categories);
        }

        long splitTotal = 0;
        for (long bytes : categories.values()) splitTotal += bytes;
        if (total != splitTotal) {
            throw new IllegalStateException("Category totals do not match the serialized payload");
        }
        System.out.printf(Locale.ROOT, "%n%s players=%d snapshots=%d averageBytes=%.1f%n", environment.getArgument(), players, samples.size(), (double) total / SAMPLES);
        print("entity", entityBytes);
        print("component", componentBytes);
        print("field", details);
        for (var entry : categories.entrySet()) System.out.printf(Locale.ROOT, "category %s %.1f B/frame (%.1f%%)%n", entry.getKey(), (double) entry.getValue() / SAMPLES, 100.0 * entry.getValue() / total);
        compression(payloads, 1);
        compression(payloads, 6);
    }

    private static List<String> samples(SimulationEnvironment environment, int players) {
        try (var listener = InProcessTransport.listen(TransportOptions.DEFAULT); Transport first = listener.connect();
                Transport second = players > 1 ? listener.connect() : null) {
            long clientID = connectionID(first);
            long secondID = second == null ? -1 : connectionID(second);
            ServerLoop loop = new ServerLoop(GameInitializer.createWorld(environment), listener, ServerLoop.DEFAULT_PHYSICS_SUBSTEPS, 240);
            loop.update(1.0 / 240);
            answerChallenge(first, clientID);
            if (second != null) {
                answerChallenge(second, secondID);
            }
            loop.update(1.0 / 240);
            discardEvents(first);
            if (second != null) {
                discardEvents(second);
            }
            List<String> frames = new ArrayList<>();
            for (int i = 0; i < SAMPLES + 24; i++) {
                var thrust = new SpaceShipIntent((0.02 + (i % 5) * 0.005) / 5, 0);
                first.send(clientID, PacketSerializer.serialize(new SpaceShipIntentPacket(thrust, i + 1)));
                loop.update(1.0 / 240);
                String snapshot = receiveSnapshot(first);
                if (i >= 24) {
                    frames.add(snapshot);
                }
            }
            return frames;
        }
    }

    private static long connectionID(Transport client) {
        TransportEvent event = client.pollEvent();
        if (!(event instanceof TransportEvent.Connected connected)) {
            throw new IllegalStateException("In-process client did not receive its connection event");
        }
        return connected.connectionId();
    }

    private static void answerChallenge(Transport client, long connectionID) {
        TransportEvent event = client.pollEvent();
        while (event != null) {
            if (event instanceof TransportEvent.Message message) {
                Packet<?> packet = PacketSerializer.deserialize(message.payload());
                if (packet instanceof HandshakeChallengePacket challenge) {
                    HandshakeResponsePacket response = new HandshakeResponsePacket(challenge.challenge(), HandshakeChallengePacket.PROTOCOL_VERSION);
                    if (!client.send(connectionID, PacketSerializer.serialize(response))) {
                        throw new IllegalStateException("Could not answer in-process server handshake");
                    }
                    return;
                }
            }
            event = client.pollEvent();
        }
        throw new IllegalStateException("In-process client did not receive a handshake challenge");
    }

    private static void discardEvents(Transport client) {
        while (client.pollEvent() != null) { }
    }

    private static String receiveSnapshot(Transport client) {
        TransportEvent event = client.pollEvent();
        while (event != null) {
            if (event instanceof TransportEvent.Message message && PacketSerializer.deserialize(message.payload()) instanceof WorldSnapshotPacket) {
                return message.payload();
            }
            event = client.pollEvent();
        }
        throw new IllegalStateException("Authenticated in-process client did not receive a world snapshot");
    }

    private static void analyze(String text, List<String> names, Map<String, Long> entities, Map<String, Long> components, Map<String, Long> details, Map<Category, Long> categories) {
        List<String> path = new ArrayList<>();
        for (String line : text.split("\n")) {
            String token = line.strip();
            boolean opens = token.endsWith("{");
            if (opens) {
                path.add(token.substring(0, token.length() - 1));
            }
            int colon = token.indexOf(':');
            String key = colon < 0 ? "" : token.substring(0, colon);
            int bytes = line.getBytes(StandardCharsets.UTF_8).length + 1;

            String entity = "Envelope";
            String component = "Envelope and collection structure";
            String field = component;
            Category category = Category.SHARED;
            if (path.size() >= 3 && path.get(1).equals("Entities") && path.get(2).startsWith("Entry")) {
                entity = names.get(Integer.parseInt(path.get(2).substring(5)));
                component = entityComponent(path);
                field = component;
                switch (component) {
                    case "Identity", "Celestial" -> category = Category.STATIC_OR_ON_CHANGE;
                    case "ForceSample", "Collision", "Inspection" -> category = Category.DIAGNOSTICS;
                    case "Orbits" -> {
                        category = Category.INSPECTION;
                        field = path.size() >= 6 && path.get(5).equals("Reference") ? "Orbit reference copy" : "Orbit prediction and structure";
                    }
                    case "Physics" -> {
                        String value = path.size() > 5 ? path.get(5) : key;
                        switch (value) {
                            case "Mass", "GravitationalMass", "MomentOfInertia", "CollisionRadius" -> {
                                category = Category.STATIC_OR_ON_CHANGE;
                                field = "Physics " + value;
                            }
                            case "Momentum", "AngularMomentum" -> {
                                category = Category.DERIVED;
                                field = "Physics " + value;
                            }
                            case "Acceleration", "AppliedForce", "AngularAcceleration", "Torque" -> {
                                category = Category.DIAGNOSTICS;
                                field = "Physics " + value;
                            }
                            case "Position", "Velocity", "Heading", "AngularVelocity" -> {
                                category = Category.DYNAMIC;
                                field = "Physics " + value;
                            }
                        }
                    }
                    case "Ship" -> category = Category.DYNAMIC;
                }
            }
            entities.merge(entity, (long) bytes, Long::sum);
            components.merge(component, (long) bytes, Long::sum);
            details.merge(field, (long) bytes, Long::sum);
            categories.merge(category, (long) bytes, Long::sum);
            if (token.equals("}")) {
                path.remove(path.size() - 1);
            }
        }
    }

    private static String entityComponent(List<String> path) {
        if (path.size() == 3) {
            return "Entity wrapper";
        }
        if (!path.get(3).equals("Components") || path.size() == 4) {
            return path.get(3);
        }
        return path.get(4);
    }

    private static void print(String label, Map<String, Long> values) {
        for (var entry : values.entrySet()) System.out.printf(Locale.ROOT, "%s %s %.1f B/frame%n", label, entry.getKey(), (double) entry.getValue() / SAMPLES);
    }

    private static void compression(List<byte[]> payloads, int level) throws IOException {
        for (byte[] payload : payloads) decompress(compress(payload, level));
        long[] zipped = new long[BATCHES];
        long[] unzipped = new long[BATCHES];
        long total = 0;
        long packedBytes = 0;
        long compressionCpu = 0;
        long expansionCpu = 0;
        for (int batch = 0; batch < BATCHES; batch++) {
            byte[][] packed = new byte[BATCH][];
            byte[][] restored = new byte[BATCH][];
            long cpuStart = cpuTime();
            long start = System.nanoTime();
            for (int i = 0; i < BATCH; i++) packed[i] = compress(payloads.get(i % SAMPLES), level);
            zipped[batch] = (System.nanoTime() - start) / BATCH;
            compressionCpu += cpuTime() - cpuStart;

            cpuStart = cpuTime();
            start = System.nanoTime();
            for (int i = 0; i < BATCH; i++) restored[i] = decompress(packed[i]);
            unzipped[batch] = (System.nanoTime() - start) / BATCH;
            expansionCpu += cpuTime() - cpuStart;
            for (int i = 0; i < BATCH; i++) {
                byte[] original = payloads.get(i % SAMPLES);
                if (!Arrays.equals(original, restored[i])) {
                    throw new IllegalStateException("Failed compression round trip");
                }
                total += original.length;
                packedBytes += packed[i].length;
            }
        }
        Arrays.sort(zipped);
        Arrays.sort(unzipped);
        int measured = BATCH * BATCHES;
        System.out.printf(Locale.ROOT, "gzip-%d %.1f B/frame (%.1f%% of input) compress median/p95 %.3f/%.3f ms decompress %.3f/%.3f ms thread CPU %.3f/%.3f ms%n", level, (double) packedBytes / measured, 100.0 * packedBytes / total, percentile(zipped, 0.5), percentile(zipped, 0.95), percentile(unzipped, 0.5), percentile(unzipped, 0.95), compressionCpu / 1e6 / measured, expansionCpu / 1e6 / measured);
    }

    private static double percentile(long[] values, double fraction) {
        return values[(int) Math.ceil(values.length * fraction) - 1] / 1e6;
    }

    private static long cpuTime() {
        if (CPU.isThreadCpuTimeSupported() && CPU.isThreadCpuTimeEnabled()) {
            return CPU.getCurrentThreadCpuTime();
        }
        return 0;
    }

    private static byte[] compress(byte[] raw, int level) throws IOException {
        ByteArrayOutputStream destination = new ByteArrayOutputStream();
        try (var gzip = new Gzip(destination, level)) {
            gzip.write(raw);
        }
        return destination.toByteArray();
    }

    private static byte[] decompress(byte[] packed) throws IOException {
        try (var stream = new GZIPInputStream(new ByteArrayInputStream(packed))) {
            return stream.readAllBytes();
        }
    }

    private enum Category { SHARED, STATIC_OR_ON_CHANGE, DYNAMIC, DERIVED, INSPECTION, DIAGNOSTICS }

    private static final class Gzip extends GZIPOutputStream {
        private Gzip(ByteArrayOutputStream destination, int level) throws IOException {
            super(destination);
            def.setLevel(level);
        }
    }
}
