package com.angellight.spacegame.network.transport;

/** Ordered notification from a transport endpoint. Connection IDs are local to that endpoint. */
public sealed interface TransportEvent permits TransportEvent.Connected, TransportEvent.Message, TransportEvent.Disconnected, TransportEvent.ListenerFailure {
    /**
     * A new peer whose connection ID can be used when sending.
     *
     * @param connectionId identifier local to this transport endpoint
     */
    record Connected(long connectionId) implements TransportEvent { }

    /**
     * A complete UTF-8 payload stamped by the receiving endpoint's monotonic clock.
     *
     * @param connectionId identifier local to this transport endpoint
     * @param payload UTF-8 application message suitable for the configured framing limit
     * @param payloadBytes number of encoded payload bytes before framing
     * @param receivedNanos local monotonic receive timestamp in nanoseconds
     */
    record Message(long connectionId, String payload, int payloadBytes, long receivedNanos) implements TransportEvent { }

    /**
     * The final event for this peer, with the reason observed at this endpoint.
     *
     * @param connectionId identifier local to this transport endpoint
     * @param reason diagnostic description of why the peer disconnected
     */
    record Disconnected(long connectionId, String reason) implements TransportEvent { }

    /**
     * The listener stopped because accepting a connection failed.
     *
     * @param reason diagnostic description of the listener failure
     */
    record ListenerFailure(String reason) implements TransportEvent { }
}
