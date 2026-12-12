package com.angellight.spacegame.server;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import com.angellight.spacegame.network.HandshakeChallengePacket;
import com.angellight.spacegame.network.HandshakeResponsePacket;
import com.angellight.spacegame.network.Packet;
import com.angellight.spacegame.network.PacketSerializer;
import com.angellight.spacegame.network.transport.Transport;
import com.angellight.spacegame.network.transport.TransportEvent;

/** Owns transport authentication state without assigning gameplay identities. */
final class ConnectionManager {
    static final long DEFAULT_HANDSHAKE_TIMEOUT_MILLIS = 10_000;
    private final System.Logger logger;
    private final Transport transport;
    private final long handshakeTimeoutNanos;
    private final SecureRandom challengeRandom = new SecureRandom();
    private final Set<Long> authenticatedConnections = new HashSet<>();
    private final Set<Long> authenticatedConnectionIds = Collections.unmodifiableSet(authenticatedConnections);
    private final Map<Long, PendingHandshake> pendingHandshakes = new HashMap<>();

    /** Creates the connection manager using a validated monotonic-clock timeout. */
    ConnectionManager(Transport transport, long handshakeTimeoutNanos, System.Logger logger) {
        this.transport = Objects.requireNonNull(transport, "transport");
        if (handshakeTimeoutNanos < 1) {
            throw new IllegalArgumentException("Handshake timeout must be positive and finite in nanoseconds");
        }
        this.handshakeTimeoutNanos = handshakeTimeoutNanos;
        this.logger = Objects.requireNonNull(logger, "logger");
    }

    /** Reads and validates the shared launcher override for handshake timeouts. */
    static long configuredHandshakeTimeoutMillis() {
        long timeout = Long.parseLong(System.getProperty("spaceflight.handshakeTimeoutMillis", Long.toString(DEFAULT_HANDSHAKE_TIMEOUT_MILLIS)));
        if (timeout < 1 || timeout > Long.MAX_VALUE / 1_000_000L) {
            throw new IllegalArgumentException("spaceflight.handshakeTimeoutMillis must be positive and finite");
        }
        return timeout;
    }

    /** Converts constructor configuration before the server changes runtime state. */
    static long timeoutNanos(long timeoutMillis) {
        if (timeoutMillis < 1 || timeoutMillis > Long.MAX_VALUE / 1_000_000L) {
            throw new IllegalArgumentException("Handshake timeout must be positive and finite in nanoseconds");
        }
        return timeoutMillis * 1_000_000L;
    }

    /** Starts protocol verification for a newly connected transport peer. */
    void beginHandshake(long connectionId) {
        if (authenticatedConnections.contains(connectionId) || pendingHandshakes.containsKey(connectionId)) {
            return;
        }
        logger.log(System.Logger.Level.INFO, "Connection {0} established; awaiting handshake", connectionId);
        byte[] bytes = new byte[32];
        challengeRandom.nextBytes(bytes);
        String challenge = HexFormat.of().formatHex(bytes);
        pendingHandshakes.put(connectionId, new PendingHandshake(challenge, System.nanoTime()));
        HandshakeChallengePacket packet = new HandshakeChallengePacket(challenge, HandshakeChallengePacket.PROTOCOL_VERSION);
        if (!transport.send(connectionId, PacketSerializer.serialize(packet))) {
            rejectHandshakeAndDisconnect(connectionId, "could not queue challenge");
        }
    }

    /** Reports whether this peer is still awaiting its challenge response. */
    boolean hasPendingHandshake(long connectionId) {
        return pendingHandshakes.containsKey(connectionId);
    }

    /** Verifies a timely response and grants observer access without creating a player record. */
    boolean completeHandshake(TransportEvent.Message message) {
        long connectionId = message.connectionId();
        PendingHandshake pending = pendingHandshakes.get(connectionId);
        if (pending == null) {
            return false;
        }
        if (message.receivedNanos() - pending.startedNanos() >= handshakeTimeoutNanos) {
            rejectHandshakeAndDisconnect(connectionId, "timed out before a valid response arrived");
            return false;
        }
        try {
            Packet<?> packet = PacketSerializer.deserialize(message.payload());
            if (!(packet instanceof HandshakeResponsePacket response)) {
                rejectHandshakeAndDisconnect(connectionId, "expected a handshake response");
                return false;
            }
            if (response.protocolVersion() != HandshakeChallengePacket.PROTOCOL_VERSION) {
                rejectHandshakeAndDisconnect(connectionId, "incompatible protocol version " + response.protocolVersion());
                return false;
            }
            if (!MessageDigest.isEqual(pending.challenge().getBytes(StandardCharsets.US_ASCII), response.challenge().getBytes(StandardCharsets.US_ASCII))) {
                rejectHandshakeAndDisconnect(connectionId, "challenge did not match");
                return false;
            }
            pendingHandshakes.remove(connectionId);
            authenticatedConnections.add(connectionId);
            logger.log(System.Logger.Level.INFO, "Handshake succeeded for connection {0} using protocol {1}", connectionId, response.protocolVersion());
            return true;
        } catch (IllegalArgumentException invalid) {
            rejectHandshakeAndDisconnect(connectionId, "malformed response: " + invalid.getMessage());
            return false;
        }
    }

    /** Disconnects pending peers whose challenge response missed its monotonic-clock deadline. */
    void expireHandshakes() {
        long now = System.nanoTime();
        List<Long> expired = new ArrayList<>();
        for (Map.Entry<Long, PendingHandshake> entry : pendingHandshakes.entrySet()) {
            if (now - entry.getValue().startedNanos() >= handshakeTimeoutNanos) {
                expired.add(entry.getKey());
            }
        }
        for (long connectionId : expired) {
            rejectHandshakeAndDisconnect(connectionId, "handshake timed out before a response arrived");
        }
    }

    /** Disconnects messages that arrive before authentication completes. */
    void rejectUnauthenticatedConnection(TransportEvent.Message message) {
        logger.log(System.Logger.Level.WARNING, "Rejected packet from unauthenticated connection {0}", message.connectionId());
        transport.disconnect(message.connectionId());
    }

    /** Removes handshake and authentication state when the transport peer disconnects. */
    void removeConnection(long connectionId) {
        pendingHandshakes.remove(connectionId);
        authenticatedConnections.remove(connectionId);
    }

    /** Returns whether this connection completed the existing challenge-response protocol. */
    boolean isAuthenticated(long connectionId) {
        return authenticatedConnections.contains(connectionId);
    }

    /** Exposes peer IDs for publication and local-save coordination. */
    Set<Long> authenticatedConnectionIds() {
        return authenticatedConnectionIds;
    }

    /** Returns the number of authenticated observer peers. */
    int authenticatedConnectionCount() {
        return authenticatedConnections.size();
    }

    /** Records the rejection reason before disconnecting a peer that failed protocol verification. */
    void rejectHandshakeAndDisconnect(long connectionId, String reason) {
        pendingHandshakes.remove(connectionId);
        authenticatedConnections.remove(connectionId);
        logger.log(System.Logger.Level.WARNING, "Handshake rejected for connection {0}: {1}", connectionId, reason);
        transport.disconnect(connectionId);
    }

    private record PendingHandshake(String challenge, long startedNanos) {
    }
}
