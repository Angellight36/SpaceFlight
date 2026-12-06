package com.angellight.spacegame.network.transport;

import java.util.concurrent.TimeUnit;

/** A connected endpoint or listening endpoint exchanging UTF-8 text messages. */
public interface Transport extends AutoCloseable {
    /** Enqueues a valid payload for one peer. Returns false if absent or unable to queue. */
    boolean send(long connectionId, String payload);

    /** Enqueues a valid payload for every connected peer and returns the number accepted. */
    int broadcast(String payload);

    /**
     * Offers a replaceable publication to the specified connected peers, encoding it once.
     * A newer publication can displace one still waiting at the same peer.
     */
    void publishLatest(Iterable<Long> connectionIds, String payload);

    /** Returns the next event, or null when the event queue is empty. */
    TransportEvent pollEvent();

    /** Waits up to the specified timeout for an event, or returns null. */
    TransportEvent pollEvent(long timeout, TimeUnit unit) throws InterruptedException;

    /** Disconnects the specified peer, returning whether it was connected. */
    boolean disconnect(long connectionId);

    /** Returns current queue depths, lifetime byte counters and observed TCP configuration. */
    Statistics statistics();

    /** Stops new traffic, disconnects all peers, and leaves queued events available for draining. */
    @Override
    void close();

    /** Byte counters include framing. In-process byte counts are equivalent logical traffic. */
    record Statistics(long receivedBytes, long sentBytes, long rejectedSends, int incoming, int outgoing, int peakIncoming, int peakPeerOutgoing, int sendBufferBytes, int receiveBufferBytes, boolean tcpNoDelay, long writerQueueNanos, long writerFlushNanos, long snapshotsSuperseded, long snapshotQueueNanos) { }
}
