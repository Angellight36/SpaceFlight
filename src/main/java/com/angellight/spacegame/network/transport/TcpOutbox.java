package com.angellight.spacegame.network.transport;

import java.util.ArrayDeque;

/** A peer's ordered control messages and one replaceable snapshot waiting for the socket writer. */
final class TcpOutbox {
    private final ArrayDeque<Frame> reliable = new ArrayDeque<>();
    private final int capacity;
    private Frame latest;
    private int peak;
    private boolean closed;

    /** Creates a queue with the given maximum number of reliable frames. */
    TcpOutbox(int capacity) { this.capacity = capacity; }

    /** Offers one reliable frame with its enqueue timestamp, rejecting a full or closed queue. */
    synchronized boolean offer(byte[] encoded, long now) {
        if (closed || reliable.size() >= capacity) {
            return false;
        }
        reliable.addLast(new Frame(encoded, now, false));
        noteOffer();
        return true;
    }

    /** Returns whether the new snapshot displaced one that the writer had not yet claimed. */
    synchronized boolean offerLatest(byte[] encoded, long now) {
        if (closed) {
            return false;
        }
        boolean superseded = latest != null;
        latest = new Frame(encoded, now, true);
        noteOffer();
        return superseded;
    }

    /** Updates peak queue depth and wakes the waiting writer after an accepted offer. */
    private void noteOffer() {
        peak = Math.max(peak, size());
        notify();
    }

    /** Claims a frame for immediate writing. Accepted reliable frames retain FIFO order. */
    synchronized Frame take() throws InterruptedException {
        while (!closed && size() == 0) wait();
        if (closed) {
            return null;
        }
        if (!reliable.isEmpty()) {
            return reliable.removeFirst();
        }
        Frame frame = latest;
        latest = null;
        return frame;
    }

    /** Returns the current number of reliable frames plus any pending snapshot. */
    synchronized int depth() { return size(); }
    /** Returns the highest observed queue depth for this connection. */
    synchronized int peak() { return peak; }

    /** Counts queued reliable frames and the optional replaceable snapshot. Caller holds the lock. */
    private int size() { return reliable.size() + (latest == null ? 0 : 1); }

    /** Discards pending frames, closes the queue, and wakes any waiting writer. */
    synchronized void close() {
        closed = true;
        latest = null;
        reliable.clear();
        notifyAll();
    }

    record Frame(byte[] payload, long enqueuedNanos, boolean snapshot) { }
}
