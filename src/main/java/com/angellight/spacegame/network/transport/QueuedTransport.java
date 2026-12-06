package com.angellight.spacegame.network.transport;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/** Serializes endpoint lifecycle transitions and queues events for its consumer. */
abstract class QueuedTransport implements Transport {
    private static final System.Logger LOGGER = System.getLogger(Transport.class.getName());
    final Object lock;
    final TransportOptions options;
    final BlockingQueue<TransportEvent> events = new LinkedBlockingQueue<>();
    private final Map<Long, Link> peers = new LinkedHashMap<>();
    private long nextId = 1;
    private long receivedBytes;
    private final AtomicLong sentBytes = new AtomicLong();
    private final AtomicLong snapshotsSuperseded = new AtomicLong();
    private long rejectedSends;
    private int peakIncoming;
    boolean closed;

    QueuedTransport(TransportOptions options, Object lock) {
        this.options = Objects.requireNonNull(options, "options");
        this.lock = lock;
    }

    // Connection creation holds the endpoint lock until the link is ready.
    final long nextConnectionId() { return nextId++; }

    final void attach(long id, Link link) {
        peers.put(id, link);
        addEvent(new TransportEvent.Connected(id));
    }

    @Override
    public final boolean send(long connectionId, String payload) {
        byte[] encoded = PacketFraming.encode(payload, options.maxPayloadBytes());
        synchronized (lock) {
            return enqueue(connectionId, payload, encoded);
        }
    }

    // The caller holds the endpoint lock and has validated the payload.
    final boolean enqueue(long connectionId, String payload, byte[] encoded) {
        Link link = peers.get(connectionId);
        if (link == null) {
            return false;
        }
        if (!link.enqueue(payload, encoded)) {
            rejectedSends++;
            return false;
        }
        log("Queued outgoing", connectionId, payload);
        return true;
    }

    @Override
    public final int broadcast(String payload) {
        byte[] encoded = PacketFraming.encode(payload, options.maxPayloadBytes());
        synchronized (lock) {
            int accepted = 0;
            for (var entry : peers.entrySet()) {
                if (entry.getValue().enqueue(payload, encoded)) {
                    log("Queued outgoing", entry.getKey(), payload);
                    accepted++;
                } else {
                    rejectedSends++;
                }
            }
            return accepted;
        }
    }

    @Override
    public final void publishLatest(Iterable<Long> connectionIds, String payload) {
        byte[] encoded = PacketFraming.encode(payload, options.maxPayloadBytes());
        synchronized (lock) {
            for (long id : connectionIds) {
                Link link = peers.get(id);
                if (link == null) {
                    continue;
                }
                if (link.replaceLatest(payload, encoded)) {
                    snapshotsSuperseded.incrementAndGet();
                }
                log("Offered latest snapshot", id, payload);
            }
        }
    }

    final void receive(long id, String payload, int length) {
        long receivedNanos = System.nanoTime();
        synchronized (lock) {
            if (!peers.containsKey(id)) {
                return;
            }
            recordMessage(new TransportEvent.Message(id, payload, length, receivedNanos));
        }
    }

    /** Records a live peer's message while holding the endpoint lock. */
    final void recordMessage(TransportEvent.Message message) {
        log("Received", message.connectionId(), message.payload());
        receivedBytes += PacketFraming.framedBytes(message.payloadBytes());
        addEvent(message);
    }

    final void addEvent(TransportEvent event) {
        events.add(event);
        peakIncoming = Math.max(peakIncoming, events.size());
    }

    final void countSent(int length) { sentBytes.addAndGet(PacketFraming.framedBytes(length)); }

    @Override
    public final Statistics statistics() {
        synchronized (lock) {
            int outgoing = 0;
            int peak = 0;
            int sendBuffer = 0;
            int receiveBuffer = 0;
            long queueNanos = 0;
            long flushNanos = 0;
            long snapshotNanos = 0;
            for (Link link : peers.values()) {
                LinkStatistics stats = link.statistics();
                outgoing += stats.outgoing();
                peak = Math.max(peak, stats.peak());
                sendBuffer = Math.max(sendBuffer, stats.sendBuffer());
                receiveBuffer = Math.max(receiveBuffer, stats.receiveBuffer());
                queueNanos = Math.max(queueNanos, stats.queueNanos());
                flushNanos = Math.max(flushNanos, stats.flushNanos());
                snapshotNanos = Math.max(snapshotNanos, stats.snapshotNanos());
            }
            return new Statistics(receivedBytes, sentBytes.get(), rejectedSends, events.size(), outgoing, peakIncoming, peak, sendBuffer, receiveBuffer, options.tcpNoDelay() && sendBuffer > 0, queueNanos, flushNanos, snapshotsSuperseded.get(), snapshotNanos);
        }
    }

    @Override
    public final TransportEvent pollEvent() { return events.poll(); }

    @Override
    public final TransportEvent pollEvent(long timeout, TimeUnit unit) throws InterruptedException { return events.poll(timeout, unit); }

    @Override
    public final boolean disconnect(long connectionId) { return disconnect(connectionId, "Disconnected locally"); }

    final boolean disconnect(long id, String reason) {
        synchronized (lock) {
            Link link = peers.remove(id);
            if (link == null) {
                return false;
            }
            link.close();
            addEvent(new TransportEvent.Disconnected(id, reason));
            return true;
        }
    }

    @Override
    public final void close() {
        synchronized (lock) {
            if (closed) {
                return;
            }
            closed = true;
            closeListener();
            for (long id : new ArrayList<>(peers.keySet())) disconnect(id, "Transport closed");
        }
    }

    void closeListener() { }

    private void log(String direction, long id, String payload) {
        if (options.logPackets()) {
            LOGGER.log(System.Logger.Level.INFO, direction + " connection " + id + ": " + payload);
        }
    }

    interface Link {
        boolean enqueue(String text, byte[] encoded);
        boolean replaceLatest(String text, byte[] encoded);
        void close();

        /** In-process links have no separate writer queue or socket. */
        default LinkStatistics statistics() { return LinkStatistics.NONE; }
    }

    record LinkStatistics(int outgoing, int peak, int sendBuffer, int receiveBuffer, long queueNanos, long flushNanos, long snapshotNanos) {
        static final LinkStatistics NONE = new LinkStatistics(0, 0, 0, 0, 0, 0, 0);
    }
}
