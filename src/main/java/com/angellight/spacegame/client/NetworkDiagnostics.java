package com.angellight.spacegame.client;

import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

import com.angellight.spacegame.network.PacketSerializer;
import com.angellight.spacegame.network.PingPacket;
import com.angellight.spacegame.network.PongPacket;
import com.angellight.spacegame.network.ServerTelemetry;
import com.angellight.spacegame.network.transport.Transport;
import com.angellight.spacegame.network.transport.TransportEvent;
import com.angellight.spacegame.client.ui.UIComponent;

/** Measures desktop receipt, application and paint on one clock and displays sampled server and transport data. */
final class NetworkDiagnostics implements UIComponent {
    private static final long SECOND = 1_000_000_000L;
    private static final int MAX_PENDING_INTENTS = 512;
    private final Transport transport;
    private final Map<Long, Long> pending = new LinkedHashMap<>();
    private final Map<Long, Long> pendingProbes = new LinkedHashMap<>();
    private boolean visible;
    private long intentSequence;
    private long probeSequence;
    private Long lastProbeAttempt;
    private long lastProbeAnswered;
    private long latestAck;
    private Long acknowledgedInput;
    private Long paintInput;
    private long appliedAck;
    private long latestRtt = -1;
    private long latestAuthoritative = -1;
    private long latestPresentation = -1;
    private long latestPaintDelay = -1;
    private long latestAppliedAt;
    private long lastPaintedSequence;
    private long paintedAt;
    private Long producedNanos;
    private Long appliedReceipt;
    private ClockSample clockSample;
    private PongPacket pong;
    private Transport.Statistics local;
    private long window = System.nanoTime();
    private long latestProbeReceived;
    private double sentPerSecond;
    private double receivedPerSecond;
    private double serverSentPerSecond;
    private double serverReceivedPerSecond;
    private int frames;
    private int snapshots;
    private int applications;
    private int coalesced;
    private int decoded;
    private int intentsSent;
    private long intentBytes;
    private Long lastSnapshotReceived;
    private long receiveIntervals;
    private long receiveSpan;
    private long snapshotBytes;
    private long decodeNanos;
    private long queuedNanos;
    private long applyNanos;
    private Rates rates = new Rates(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0);

    /** Creates client diagnostics using the transport's current counters as the initial rate baseline. */
    NetworkDiagnostics(Transport transport) {
        this.transport = transport;
        local = transport.statistics();
    }

    /** Toggles the on-screen diagnostics display. */
    void toggle() { visible = !visible; }

    /** Returns the next sequence to use for an outgoing control intent. */
    long nextIntentSequence() { return intentSequence + 1; }

    /** Tracks a successfully queued intent and its input timestamp for later latency measurement. */
    void sentIntent(long sequence, long inputNanos, int bytes) {
        intentSequence = sequence;
        intentsSent++;
        intentBytes += bytes;
        if (pending.size() == MAX_PENDING_INTENTS) {
            var oldest = pending.keySet().iterator();
            oldest.next();
            oldest.remove();
        }
        pending.put(sequence, inputNanos);
    }

    /** Sends at most one diagnostic ping per second while the HUD is visible. */
    void probe(long connectionId, long now) {
        if (!visible || (lastProbeAttempt != null && now - lastProbeAttempt < SECOND)) {
            return;
        }
        lastProbeAttempt = now;
        PingPacket ping = new PingPacket(probeSequence + 1);
        if (transport.send(connectionId, PacketSerializer.serialize(ping))) {
            probeSequence = ping.sequence();
            if (pendingProbes.size() == 32) {
                var oldest = pendingProbes.keySet().iterator();
                oldest.next();
                oldest.remove();
            }
            pendingProbes.put(ping.sequence(), now);
        }
    }

    /** Matches a pong to its ping, updates RTT and estimates server clock offset from the midpoint. */
    void receivedPong(PongPacket response, long receivedNanos) {
        Long sent = pendingProbes.remove(response.sequence());
        if (sent == null || response.sequence() <= lastProbeAnswered) {
            return;
        }
        latestRtt = Math.max(0, receivedNanos - sent);
        lastProbeAnswered = response.sequence();
        if (response.serverNanos() != null && (clockSample == null || latestRtt <= clockSample.roundTrip() || receivedNanos - clockSample.received() > 60 * SECOND)) {
            clockSample = new ClockSample(response.serverNanos(), sent + latestRtt / 2, latestRtt, receivedNanos);
        }
        if (pong != null && receivedNanos > latestProbeReceived) {
            double elapsed = (receivedNanos - latestProbeReceived) / 1e9;
            serverSentPerSecond = (response.transport().sentBytes() - pong.transport().sentBytes()) / elapsed;
            serverReceivedPerSecond = (response.transport().receivedBytes() - pong.transport().receivedBytes()) / elapsed;
        }
        latestProbeReceived = receivedNanos;
        pong = response;
    }

    /** Records snapshot receipt time and payload size before any decoding or coalescing. */
    void snapshotArrived(TransportEvent.Message message) {
        snapshots++;
        if (lastSnapshotReceived != null && message.receivedNanos() > lastSnapshotReceived) {
            receiveIntervals++;
            receiveSpan += message.receivedNanos() - lastSnapshotReceived;
        }
        lastSnapshotReceived = message.receivedNanos();
        snapshotBytes += message.payloadBytes();
    }

    /** Records decoding duration and the time a received snapshot waited for dispatch. */
    void snapshotDecoded(TransportEvent.Message message, long decodeStart, long decodeFinish) {
        decoded++;
        decodeNanos += decodeFinish - decodeStart;
        queuedNanos += Math.max(0, decodeStart - message.receivedNanos());
    }

    /** Matches an authoritative acknowledgement to the original input timestamp and drops older intents. */
    void acknowledge(long sequence, long receivedNanos) {
        if (sequence <= latestAck) {
            return;
        }
        latestAck = sequence;
        acknowledgedInput = pending.get(sequence);
        pending.keySet().removeIf(new OlderIntent(sequence));
        if (acknowledgedInput != null) {
            latestAuthoritative = Math.max(0, receivedNanos - acknowledgedInput);
        }
    }

    /** Counts snapshots skipped while the client selects a newer publication. */
    void skippedSnapshots(int count) { coalesced += count; }

    /** Records application timing and associates an acknowledged intent with the next paint. */
    void appliedSnapshot(long sequence, Long produced, long received, long start, long completed) {
        applications++;
        producedNanos = produced;
        appliedReceipt = received;
        applyNanos += completed - start;
        if (sequence <= appliedAck) {
            return;
        }
        appliedAck = sequence;
        paintInput = sequence == latestAck ? acknowledgedInput : null;
        latestAppliedAt = completed;
    }

    /** Rolls accumulated counters into per-second rates once at least one wall-clock second has elapsed. */
    void updateRates(long now) {
        long nanos = now - window;
        if (nanos < SECOND) {
            return;
        }
        double seconds = nanos / 1e9;
        Transport.Statistics current = transport.statistics();
        sentPerSecond = (current.sentBytes() - local.sentBytes()) / seconds;
        receivedPerSecond = (current.receivedBytes() - local.receivedBytes()) / seconds;
        local = current;
        double arrivalRate = receiveSpan == 0 ? 0 : receiveIntervals * 1e9 / receiveSpan;
        rates = new Rates(frames / seconds, arrivalRate, applications / seconds, coalesced / seconds, average(snapshotBytes, snapshots), average(decodeNanos, decoded), average(queuedNanos, decoded), average(applyNanos, applications), decoded / seconds, intentsSent / seconds, intentBytes / seconds);
        window = now;
        frames = snapshots = applications = coalesced = decoded = intentsSent = 0;
        receiveIntervals = receiveSpan = 0;
        snapshotBytes = decodeNanos = queuedNanos = applyNanos = intentBytes = 0;
    }

    /** Clears latency associations after a state replacement while keeping outgoing sequence numbers monotonic. */
    void clearIntents() {
        pending.clear();
        latestAck = appliedAck = lastPaintedSequence = 0;
        acknowledgedInput = paintInput = null;
        producedNanos = appliedReceipt = null;
        latestAuthoritative = latestPresentation = latestPaintDelay = -1;
        // Keep the outgoing sequence monotonic across a local save replacement.
    }

    /** Clears connection-specific latency and clock data after the peer disconnects. */
    void disconnected() {
        clearIntents();
        pong = null;
        pendingProbes.clear();
        clockSample = null;
        lastSnapshotReceived = null;
        latestRtt = -1;
        serverSentPerSecond = serverReceivedPerSecond = 0;
    }

    /** Marks the first completed world paint for an applied command, irrespective of HUD visibility. */
    @Override
    public void drawScreen(Graphics2D graphics, int width, int height) {
        recordPaint(System.nanoTime());
        if (!visible) {
            return;
        }
        Graphics2D drawing = (Graphics2D) graphics.create();
        try {
            drawing.translate(Math.max(0, (width - 500) / 2), 10);
            drawing.setColor(new Color(12, 17, 27, 238));
            drawing.fillRoundRect(0, 0, 500, pong == null ? 176 : 290, 10, 10);
            drawing.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
            drawing.setColor(Color.WHITE);
            line(drawing, 20, "NETWORK  [F3]");
            line(drawing, 38, "RTT %s | Input to snapshot %s | Paint %s", ms(latestRtt), ms(latestAuthoritative), ms(latestPresentation));
            line(drawing, 54, "Client %.1f FPS | rx %.1f/s | decoded %.1f/s | skip %.1f/s", rates.fps(), rates.received(), rates.decoded(), rates.coalesced());
            line(drawing, 70, "Snapshot %.1f KiB | decode %s | apply %s", rates.payloadBytes() / 1024.0, ms(rates.decodeNanos()), ms(rates.applyNanos()));
            line(drawing, 86, "Snapshot dispatch wait %s | apply to paint %s", ms(rates.queuedNanos()), ms(latestPaintDelay));
            line(drawing, 102, "Client RX/TX %.1f/%.1f KiB/s | queues %d/%d | peak %d/%d", receivedPerSecond / 1024, sentPerSecond / 1024, local.incoming(), local.outgoing(), local.peakIncoming(), local.peakPeerOutgoing());
            line(drawing, 118, "Client writer %s + %s | rejected %d", ms(local.writerQueueNanos()), ms(local.writerFlushNanos()), local.rejectedSends());
            line(drawing, 134, "Client %s", socket(local));
            line(drawing, 150, "Snapshot age ~%s | local since receipt %s", ms(snapshotAge(paintedAt)), ms(receiptAge(paintedAt)));
            line(drawing, 166, "Apply %.1f/s | intents %.1f/s / %.2f KiB/s", rates.applied(), rates.intents(), rates.intentBytesPerSecond() / 1024);
            if (pong != null) {
                drawServer(drawing, System.nanoTime());
            }
        } finally {
            drawing.dispose();
        }
    }

    /** Records a frame and the first paint latency for an applied, acknowledged input. */
    void recordPaint(long now) {
        frames++;
        paintedAt = now;
        if (paintInput == null) {
            return;
        }
        latestPresentation = Math.max(0, now - paintInput);
        latestPaintDelay = Math.max(0, now - latestAppliedAt);
        lastPaintedSequence = appliedAck;
        paintInput = null;
    }

    /** Renders the latest authoritative telemetry and transport measurements in the HUD panel. */
    private void drawServer(Graphics2D drawing, long now) {
        ServerTelemetry t = pong.telemetry();
        Transport.Statistics s = pong.transport();
        line(drawing, 182, "Server %.1f TPS | %d steps/tick (%.0f/s) | publish %.1f/s", t.ticksPerSecond(), t.configuredSubsteps(), t.substepsPerSecond(), t.snapshotsPerSecond());
        line(drawing, 198, "Physics %s | snapshot %s | serialize %s", ms(t.physicsNanos()), ms(t.snapshotNanos()), ms(t.serializationNanos()));
        line(drawing, 214, "Server RX/TX %.1f/%.1f KiB/s | queues %d/%d | peak %d/%d", serverReceivedPerSecond / 1024, serverSentPerSecond / 1024, s.incoming(), s.outgoing(), s.peakIncoming(), s.peakPeerOutgoing());
        line(drawing, 230, "Server writer %s + %s | rejected %d", ms(s.writerQueueNanos()), ms(s.writerFlushNanos()), s.rejectedSends());
        line(drawing, 246, "Snapshot writer wait %s | superseded %d", ms(s.snapshotQueueNanos()), s.snapshotsSuperseded());
        line(drawing, 262, "Server %s", socket(s));
        line(drawing, 278, "Ping dispatch wait %s | last pong %.1f s ago", ms(pong.serverQueueNanos()), (now - latestProbeReceived) / 1e9);
    }

    /** Returns time since the latest snapshot was produced according to the server clock estimate. */
    private long snapshotAge(long now) {
        if (clockSample == null || producedNanos == null) {
            return -1;
        }
        long age = (now - clockSample.localMidpoint()) - (producedNanos - clockSample.server());
        return Math.max(receiptAge(now), age);
    }

    /** Returns time since this client received the newest complete publication. */
    private long receiptAge(long now) {
        return appliedReceipt == null ? -1 : Math.max(0, now - appliedReceipt);
    }

    /** Formats socket buffers and outgoing queue timings for the diagnostics display. */
    private static String socket(Transport.Statistics s) {
        if (s.sendBufferBytes() == 0) {
            return "in-process or disconnected";
        }
        return String.format(Locale.ROOT, "TCP_NODELAY %s | socket send/receive %d/%d KiB", s.tcpNoDelay(), s.sendBufferBytes() / 1024, s.receiveBufferBytes() / 1024);
    }

    /** Formats a nanosecond measurement as milliseconds with fixed display precision. */
    private static String ms(long nanos) {
        return nanos < 0 ? "--" : String.format(Locale.ROOT, "%.2f ms", nanos / 1e6);
    }

    /** Draws one monospaced diagnostics line at the panel's fixed vertical spacing. */
    private static void line(Graphics2D drawing, int y, String format, Object... args) {
        drawing.drawString(String.format(Locale.ROOT, format, args), 9, y);
    }

    private static long average(long total, int count) { return count == 0 ? 0 : total / count; }

    /** Latest readings for launch probes and focused tests. */
    Reading reading() { return new Reading(latestRtt, latestAuthoritative, latestPresentation, latestPaintDelay, latestAck, lastPaintedSequence, rates, pong, snapshotAge(paintedAt), receivedPerSecond, sentPerSecond); }

    record Reading(long rttNanos, long authoritativeNanos, long presentationNanos, long paintDelayNanos, long acknowledgedSequence, long paintedSequence, Rates rates, PongPacket pong, long snapshotAgeNanos, double receivedPerSecond, double sentPerSecond) { }

    record Rates(double fps, double received, double applied, double coalesced, long payloadBytes, long decodeNanos, long queuedNanos, long applyNanos, double decoded, double intents, double intentBytesPerSecond) { }

    private record ClockSample(long server, long localMidpoint, long roundTrip, long received) { }

    private record OlderIntent(long sequence) implements java.util.function.Predicate<Long> {
        @Override public boolean test(Long candidate) { return candidate <= sequence; }
    }
}
