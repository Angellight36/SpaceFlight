package com.angellight.spacegame.client;

import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;

import com.angellight.engine.Engine;
import com.angellight.engine.input.KeyboardKey;
import com.angellight.engine.input.KeyboardState;
import com.angellight.engine.input.MouseButton;
import com.angellight.engine.input.MouseInput;
import com.angellight.engine.render.transform.WorldScale;
import com.angellight.engine.window.backend.swing.WorldView;
import com.angellight.spacegame.server.ServerLoop;
import com.angellight.spacegame.GameInitializer;
import com.angellight.spacegame.client.camera.Camera;
import com.angellight.spacegame.network.transport.InProcessTransport;
import com.angellight.spacegame.network.transport.TcpTransport;
import com.angellight.spacegame.network.transport.Transport;
import com.angellight.spacegame.network.transport.TransportOptions;
import com.angellight.spacegame.client.render.Frame;
import com.angellight.spacegame.client.render.RenderableRegistry;
import com.angellight.spacegame.client.ui.UIRegistry;
import com.angellight.spacegame.world.SimulationEnvironment;

/** Runs repeatable mouse gestures through the production client with a paced off-screen desktop view. */
public final class NetworkLatencyProbe {
    private static final int UPDATES = 240;
    private static final int SUBSTEPS = ServerLoop.configuredPhysicsSubsteps();
    private static final int INPUT_HZ = Integer.getInteger("spaceflight.probeInputHz", 10);
    private static final long TICK = TimeUnit.SECONDS.toNanos(1) / UPDATES;
    private static final long PAINT = TimeUnit.SECONDS.toNanos(1) / 60;
    private static final MouseInput IDLE = new MouseInput(false, 0, 0, Set.of());

    private NetworkLatencyProbe() { }

    public static void main(String[] args) throws Exception {
        if (args.length < 1 || args.length > 3) {
            throw new IllegalArgumentException("Use in-process [SECONDS], local-tcp [SECONDS], or HOST PORT [SECONDS]");
        }
        String target = args[0];
        boolean local = target.equals("in-process") || target.equals("local-tcp");
        int timeArg = local ? 1 : 2;
        int seconds = args.length > timeArg ? Integer.parseInt(args[timeArg]) : 8;
        if (seconds < 3 || seconds > 120) {
            throw new IllegalArgumentException("Use 3 to 120 measurement seconds");
        }
        if (INPUT_HZ < 1 || INPUT_HZ > UPDATES) {
            throw new IllegalArgumentException("Input frequency must be between 1 and 240 Hz");
        }
        var options = TransportOptions.tcpDefaults();
        if (target.equals("in-process")) {
            try (InProcessTransport listener = InProcessTransport.listen(options); Transport client = listener.connect()) {
                local(listener, client, seconds);
            }
        } else if (target.equals("local-tcp")) {
            try (TcpTransport listener = TcpTransport.listen(new InetSocketAddress("127.0.0.1", 0), options);
                    Transport client = TcpTransport.connect(listener.localAddress(), options)) {
                local(listener, client, seconds);
            }
        } else {
            if (args.length < 2) {
                throw new IllegalArgumentException("Remote probe needs HOST PORT");
            }
            try (Transport client = TcpTransport.connect(new InetSocketAddress(target, Integer.parseInt(args[1])), options)) {
                measure(client, seconds);
            }
        }
    }

    private static void local(Transport listener, Transport client, int seconds) throws InterruptedException {
        Engine engine = new Engine();
        var loop = new ServerLoop(GameInitializer.createWorld(SimulationEnvironment.SOLAR_SYSTEM), listener, SUBSTEPS, ServerLoop.configuredSnapshotHz());
        loop.configure(engine, UPDATES);
        CountDownLatch stopped = new CountDownLatch(1);
        engine.setOnStopped(stopped::countDown);
        engine.start();
        try {
            measure(client, seconds);
        } finally {
            engine.stop();
            if (!stopped.await(5, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Probe server did not shut down");
            }
        }
    }

    private static void measure(Transport transport, int seconds) {
        RenderableRegistry visuals = new RenderableRegistry();
        UIRegistry ui = new UIRegistry();
        Camera camera = new Camera(visuals, new WorldScale(1));
        ClientLoop client = new ClientLoop(transport, visuals, camera, ui);
        WorldView view = new WorldView(new Frame(visuals, ui, camera));
        view.setSize(960, 680);
        Graphics2D graphics = new BufferedImage(960, 680, BufferedImage.TYPE_INT_RGB).createGraphics();
        KeyboardState keyboard = new KeyboardState();
        keyboard.setDown(KeyboardKey.F3, true);
        long start = System.nanoTime();
        long nextTick = start;
        long nextPaint = start;
        long stop = start + TimeUnit.SECONDS.toNanos(seconds + 2L);
        long warmup = start + TimeUnit.SECONDS.toNanos(2);
        long lastAck = 0;
        long lastPainted = 0;
        long lastPong = 0;
        long nextReport = warmup;
        List<Long> authoritative = new ArrayList<>();
        List<Long> painted = new ArrayList<>();
        List<Long> rtt = new ArrayList<>();
        try {
            while (System.nanoTime() < stop) {
                long now = System.nanoTime();
                if (now >= nextTick) {
                    client.step(1.0 / UPDATES, keyboard, mouse(start, now, client, camera));
                    keyboard.setDown(KeyboardKey.F3, false);
                    nextTick = Math.max(nextTick + TICK, now + TICK / 2);
                }
                if (now >= nextPaint) {
                    view.refresh();
                    view.paint(graphics);
                    nextPaint = Math.max(nextPaint + PAINT, now + PAINT / 2);
                }
                var reading = client.diagnostics().reading();
                if (now >= warmup) {
                    if (reading.acknowledgedSequence() != lastAck && reading.authoritativeNanos() >= 0) {
                        authoritative.add(reading.authoritativeNanos());
                    }
                    if (reading.paintedSequence() != lastPainted && reading.presentationNanos() >= 0) {
                        painted.add(reading.presentationNanos());
                    }
                    if (reading.pong() != null && reading.pong().sequence() != lastPong) {
                        rtt.add(reading.rttNanos());
                    }
                    if (now >= nextReport) {
                        printSample(reading, transport.statistics(), client.getEntitySnapshots().size());
                        nextReport += TimeUnit.SECONDS.toNanos(1);
                    }
                }
                lastAck = reading.acknowledgedSequence();
                lastPainted = reading.paintedSequence();
                if (reading.pong() != null) {
                    lastPong = reading.pong().sequence();
                }
                long untilNext = Math.min(nextTick, nextPaint) - System.nanoTime();
                if (untilNext > 0) {
                    LockSupport.parkNanos(untilNext);
                }
            }
        } finally {
            graphics.dispose();
        }
        report("Application RTT", rtt);
        report("Input -> authoritative snapshot received", authoritative);
        report("Input -> presentation paint", painted);
        if (rtt.isEmpty() || authoritative.isEmpty() || painted.isEmpty()) {
            throw new IllegalStateException("Incomplete sample: check server version, connection, and assigned ship");
        }
    }

    private static MouseInput mouse(long start, long now, ClientLoop client, Camera camera) {
        long elapsedMillis = TimeUnit.NANOSECONDS.toMillis(now - start);
        if (elapsedMillis < 1000) {
            return IDLE;
        }
        if (elapsedMillis < 1100) {
            return new MouseInput(true, 0, 0, 480, 350, Set.of(MouseButton.PRIMARY));
        }
        double heading = camera.getOrientationRadians();
        var assignment = client.getAssignment().orElse(null);
        if (assignment != null) {
            for (var entity : client.getEntitySnapshots()) {
                if (entity.identity().id() == assignment.spacecraftId()) {
                    heading = entity.physics().heading();
                    break;
                }
            }
        }
        double screenAngle = heading - camera.getOrientationRadians();
        double distance = 20 + (elapsedMillis * INPUT_HZ / 1000) % 70;
        int x = 480 + (int) Math.round(distance * Math.cos(screenAngle));
        int y = 350 - (int) Math.round(distance * Math.sin(screenAngle));
        return new MouseInput(true, 0, 0, x, y, Set.of(MouseButton.PRIMARY));
    }

    private static void printSample(NetworkDiagnostics.Reading reading, Transport.Statistics local, int entities) {
        var client = reading.rates();
        System.out.printf(Locale.ROOT, "client fps=%.1f receive=%.1f/s decoded=%.1f/s apply=%.1f/s coalesced=%.1f/s entities=%d payload=%.1f KiB age=%.2fms decode=%.3fms appWait=%.3fms applyCost=%.3fms queues=%d/%d peak=%d/%d rxTxKiBps=%.2f/%.2f intents=%.1f/s intentKiBps=%.2f%n", client.fps(), client.received(), client.decoded(), client.applied(), client.coalesced(), entities, client.payloadBytes() / 1024.0, ms(reading.snapshotAgeNanos()), ms(client.decodeNanos()), ms(client.queuedNanos()), ms(client.applyNanos()), local.incoming(), local.outgoing(), local.peakIncoming(), local.peakPeerOutgoing(), reading.receivedPerSecond() / 1024, reading.sentPerSecond() / 1024, client.intents(), client.intentBytesPerSecond() / 1024);
        if (reading.pong() == null) {
            return;
        }
        var server = reading.pong().telemetry();
        var network = reading.pong().transport();
        System.out.printf(Locale.ROOT, "server tps=%.1f substeps=%.0f/s publish=%.1f/s physics=%.3fms generate=%.3fms serialize=%.3fms pingWait=%.3fms queues=%d/%d peak=%d/%d writer=%.3f+%.3fms snapshotWait=%.3fms superseded=%d rejected=%d noDelay=%s socket=%d/%d%n", server.ticksPerSecond(), server.substepsPerSecond(), server.snapshotsPerSecond(), ms(server.physicsNanos()), ms(server.snapshotNanos()), ms(server.serializationNanos()), ms(reading.pong().serverQueueNanos()), network.incoming(), network.outgoing(), network.peakIncoming(), network.peakPeerOutgoing(), ms(network.writerQueueNanos()), ms(network.writerFlushNanos()), ms(network.snapshotQueueNanos()), network.snapshotsSuperseded(), network.rejectedSends(), network.tcpNoDelay(), network.sendBufferBytes(), network.receiveBufferBytes());
    }

    private static void report(String name, List<Long> samples) {
        samples.sort(Long::compare);
        if (samples.isEmpty()) {
            return;
        }
        int p95 = (int) Math.ceil(0.95 * samples.size()) - 1;
        double median = ms(samples.get(samples.size() / 2));
        if (samples.size() % 2 == 0) {
            median = (median + ms(samples.get(samples.size() / 2 - 1))) / 2;
        }
        System.out.printf(Locale.ROOT, "%s n=%d min=%.2f ms median=%.2f ms p95=%.2f ms max=%.2f ms%n", name, samples.size(), ms(samples.get(0)), median, ms(samples.get(p95)), ms(samples.get(samples.size() - 1)));
    }

    private static double ms(long nanos) { return nanos / 1e6; }
}
