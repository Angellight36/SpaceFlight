package com.angellight.spacegame.network.transport;

import java.util.concurrent.TimeUnit;

/** A connected endpoint or listening endpoint exchanging UTF-8 text messages. */
public interface Transport extends AutoCloseable {
    /**
     * Enqueues a valid payload for one peer. Returns false if absent or unable to queue.
     *
     * @param connectionId identifier local to this transport endpoint
     * @param payload UTF-8 application message suitable for the configured framing limit
     * @return {@code true} if the message was queued for that peer
     */
    boolean send(long connectionId, String payload);

    /**
     * Enqueues a valid payload for every connected peer and returns the number accepted.
     *
     * @param payload UTF-8 application message suitable for the configured framing limit
     * @return number of peers that accepted the message
     */
    int broadcast(String payload);

    /**
     * Offers a replaceable publication to the specified connected peers, encoding it once.
     * A newer publication can displace one still waiting at the same peer.
     *
     * @param connectionIds peers eligible to receive this replaceable publication
     * @param payload UTF-8 application message suitable for the configured framing limit
     */
    void publishLatest(Iterable<Long> connectionIds, String payload);

    /**
     * Returns the next event, or null when the event queue is empty.
     *
     * @return next queued event, or {@code null} if none is available
     */
    TransportEvent pollEvent();

    /**
     * Waits up to the specified timeout for an event, or returns null.
     *
     * @param timeout maximum interval to wait for an event
     * @param unit time unit of the timeout
     * @return next event, or {@code null} if the wait expires
     * @throws InterruptedException if the waiting thread is interrupted
     */
    TransportEvent pollEvent(long timeout, TimeUnit unit) throws InterruptedException;

    /**
     * Disconnects the specified peer, returning whether it was connected.
     *
     * @param connectionId identifier local to this transport endpoint
     * @return {@code true} if the peer was connected and was disconnected
     */
    boolean disconnect(long connectionId);

    /** {@return current queue depths, lifetime byte counters and observed TCP configuration} */
    Statistics statistics();

    /** Stops new traffic, disconnects all peers, and leaves queued events available for draining. */
    @Override
    void close();

    /**
     * Byte counters include framing. In-process byte counts are equivalent logical traffic.
     *
     * @param receivedBytes cumulative inbound bytes including framing
     * @param sentBytes cumulative outbound bytes including framing
     * @param rejectedSends cumulative sends rejected by the endpoint
     * @param incoming current depth of the incoming event queue
     * @param outgoing current queued outgoing messages
     * @param peakIncoming greatest observed incoming event queue depth
     * @param peakPeerOutgoing greatest observed outgoing depth for one peer
     * @param sendBufferBytes reported TCP send buffer size in bytes, when applicable
     * @param receiveBufferBytes reported TCP receive buffer size in bytes, when applicable
     * @param tcpNoDelay whether TCP's no-delay option is active
     * @param writerQueueNanos recorded time spent waiting for the writer, in nanoseconds
     * @param writerFlushNanos recorded time spent writing and flushing, in nanoseconds
     * @param snapshotsSuperseded number of pending replaceable publications displaced by newer ones
     * @param snapshotQueueNanos recorded time spent waiting to send replaceable publications, in nanoseconds
     */
    record Statistics(long receivedBytes, long sentBytes, long rejectedSends, int incoming, int outgoing, int peakIncoming, int peakPeerOutgoing, int sendBufferBytes, int receiveBufferBytes, boolean tcpNoDelay, long writerQueueNanos, long writerFlushNanos, long snapshotsSuperseded, long snapshotQueueNanos) { }
}
