package com.angellight.spacegame.network.transport;

/** Ordered notification from a transport endpoint. Connection IDs are local to that endpoint. */
public sealed interface TransportEvent permits TransportEvent.Connected, TransportEvent.Message, TransportEvent.Disconnected, TransportEvent.ListenerFailure {
    /** A new peer whose connection ID can be used when sending. */
    record Connected(long connectionId) implements TransportEvent { }

    /** A complete UTF-8 payload stamped by the receiving endpoint's monotonic clock. */
    record Message(long connectionId, String payload, int payloadBytes, long receivedNanos) implements TransportEvent { }

    /** The final event for this peer, with the reason observed at this endpoint. */
    record Disconnected(long connectionId, String reason) implements TransportEvent { }

    /** The listener stopped because accepting a connection failed. */
    record ListenerFailure(String reason) implements TransportEvent { }
}
