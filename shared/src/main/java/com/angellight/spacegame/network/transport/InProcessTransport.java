package com.angellight.spacegame.network.transport;

import java.util.ArrayList;
import java.util.List;
import java.util.HashMap;
import java.util.Map;

/** Local endpoint with the same event and payload contract as TCP, using no sockets. */
public final class InProcessTransport extends QueuedTransport {
    private final boolean listening;
    private final Map<Long, TransportEvent.Message> pendingLatest = new HashMap<>();

    private InProcessTransport(TransportOptions options, Object lock, boolean listening) {
        super(options, lock);
        this.listening = listening;
    }

    /**
     * Creates a local listener to which several in-process clients can attach.
     *
     * @param options payload limit and diagnostic or socket settings for the endpoint
     * @return listening endpoint that can create connected in-process clients
     */
    public static InProcessTransport listen(TransportOptions options) {
        return new InProcessTransport(options, new Object(), true);
    }

    /**
     * Attaches a new local client and queues a connected event on both endpoints.
     *
     * @return client endpoint attached to this in-process listener
     * @throws IllegalStateException if this endpoint is closed or is not a listener
     */
    public Transport connect() {
        synchronized (lock) {
            if (!listening || closed) {
                throw new IllegalStateException("In-process listener is unavailable");
            }
            InProcessTransport client = new InProcessTransport(options, lock, false);
            long serverId = nextConnectionId();
            long clientId = client.nextConnectionId();
            attach(serverId, new LocalLink(this, client, clientId));
            client.attach(clientId, new LocalLink(client, this, serverId));
            return client;
        }
    }

    /**
     * Validates a batch before queuing any of its payloads in order to a single local peer.
     *
     * @param connectionId identifier local to this transport endpoint
     * @param payloads ordered UTF-8 application messages for the same connection
     * @return {@code true} if the batch was queued for the peer
     */
    public boolean sendBatch(long connectionId, List<String> payloads) {
        List<String> messages = List.copyOf(payloads);
        List<byte[]> encoded = new ArrayList<>(messages.size());
        for (String message : messages) encoded.add(PacketFraming.encode(message, options.maxPayloadBytes()));
        synchronized (lock) {
            for (int index = 0; index < messages.size(); index++) {
                if (!enqueue(connectionId, messages.get(index), encoded.get(index))) {
                    return false;
                }
            }
            return true;
        }
    }

    private record LocalLink(InProcessTransport owner, InProcessTransport peer, long peerId) implements Link {
        @Override
        public boolean enqueue(String text, byte[] encoded) {
            // The peer's input queue is the local link's output destination.
            peer.receive(peerId, text, encoded.length);
            owner.countSent(encoded.length);
            return true;
        }

        @Override
        public boolean replaceLatest(String text, byte[] encoded) {
            // The two endpoint instances share the lock held by publishLatest.
            var message = new TransportEvent.Message(peerId, text, encoded.length, System.nanoTime());
            var previous = peer.pendingLatest.put(peerId, message);
            boolean superseded = previous != null && peer.events.remove(previous);
            peer.recordMessage(message);
            owner.countSent(encoded.length);
            return superseded;
        }

        @Override
        public void close() {
            peer.pendingLatest.remove(peerId);
            peer.disconnect(peerId, "Peer closed the connection");
        }
    }
}
