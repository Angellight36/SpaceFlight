package com.angellight.spacegame.network.transport;

/** UTF-8 payload limit, full-payload logging and optional TCP_NODELAY for controlled comparisons. */
public record TransportOptions(int maxPayloadBytes, boolean logPackets, boolean tcpNoDelay) {
    public static final TransportOptions DEFAULT = new TransportOptions(1024 * 1024, false);

    public TransportOptions {
        if (maxPayloadBytes < 1) {
            throw new IllegalArgumentException("Maximum payload bytes must be positive");
        }
    }

    public TransportOptions(int maxPayloadBytes, boolean logPackets) {
        this(maxPayloadBytes, logPackets, false);
    }

    /** Preserves default socket behavior unless the explicit diagnostic override is supplied. */
    public static TransportOptions tcpDefaults() {
        return new TransportOptions(DEFAULT.maxPayloadBytes(), DEFAULT.logPackets(), Boolean.getBoolean("spaceflight.tcpNoDelay"));
    }
}
