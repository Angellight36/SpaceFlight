package com.angellight.spacegame.network.transport;

/**
 * UTF-8 payload limit, full-payload logging and optional TCP_NODELAY for controlled comparisons.
 *
 * @param maxPayloadBytes maximum encoded UTF-8 application payload size in bytes
 * @param logPackets whether to emit diagnostic packet logging
 * @param tcpNoDelay whether TCP endpoints should disable Nagle buffering
 */
public record TransportOptions(int maxPayloadBytes, boolean logPackets, boolean tcpNoDelay) {
    public static final TransportOptions DEFAULT = new TransportOptions(1024 * 1024, false);

    /**
     * Validates endpoint options before allocating a transport.
     *
     * @param maxPayloadBytes maximum encoded UTF-8 application payload size in bytes
     * @param logPackets whether to emit diagnostic packet logging
     * @param tcpNoDelay whether TCP endpoints should disable Nagle buffering
     * @throws IllegalArgumentException if the payload limit is nonpositive
     */
    public TransportOptions {
        if (maxPayloadBytes < 1) {
            throw new IllegalArgumentException("Maximum payload bytes must be positive");
        }
    }

    /**
     * Creates endpoint options with default TCP coalescing.
     *
     * @param maxPayloadBytes maximum encoded UTF-8 application payload size in bytes
     * @param logPackets whether to emit diagnostic packet logging
     * @throws IllegalArgumentException if the payload limit is nonpositive
     */
    public TransportOptions(int maxPayloadBytes, boolean logPackets) {
        this(maxPayloadBytes, logPackets, false);
    }

    /**
     * Preserves default socket behavior unless the explicit diagnostic override is supplied.
     *
     * @return default options with the launcher's explicit TCP no-delay override applied
     */
    public static TransportOptions tcpDefaults() {
        return new TransportOptions(DEFAULT.maxPayloadBytes(), DEFAULT.logPackets(), Boolean.getBoolean("spaceflight.tcpNoDelay"));
    }
}
