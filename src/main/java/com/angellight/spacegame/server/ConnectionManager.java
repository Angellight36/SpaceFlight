package com.angellight.spacegame.server;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

import com.angellight.spacegame.network.HandshakeChallengePacket;
import com.angellight.spacegame.network.HandshakeResponsePacket;
import com.angellight.spacegame.network.Packet;
import com.angellight.spacegame.network.PacketSerializer;
import com.angellight.spacegame.GameState;
import com.angellight.spacegame.network.transport.Transport;
import com.angellight.spacegame.network.transport.TransportEvent;

/** Owns server-side connection associations and the application handshake lifecycle. */
final class ConnectionManager {
    static final long DEFAULT_HANDSHAKE_TIMEOUT_MILLIS = 10_000;
    private final System.Logger logger;
    private final Transport transport;
    private final long handshakeTimeoutNanos;
    private final SecureRandom challengeRandom = new SecureRandom();
    private final Map<Long, GameState.Player> connectedPlayers = new HashMap<>();
    private final Map<Long, PendingHandshake> pendingHandshakes = new HashMap<>();
    private final Collection<GameState.Player> assignedPlayers = Collections.unmodifiableCollection(connectedPlayers.values());
    private final Set<Long> assignedConnectionIds = Collections.unmodifiableSet(connectedPlayers.keySet());

    /**
     * Creates a connection manager using an already validated timeout.
     *
     * @param transport endpoint used to send challenges and disconnect rejected peers
     * @param handshakeTimeoutNanos monotonic-clock duration allowed for a response
     * @param logger logger retaining the server's existing network log category
     */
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

    /** Converts constructor configuration before ServerLoop begins changing runtime state. */
    static long timeoutNanos(long timeoutMillis) {
        if (timeoutMillis < 1 || timeoutMillis > Long.MAX_VALUE / 1_000_000L) {
            throw new IllegalArgumentException("Handshake timeout must be positive and finite in nanoseconds");
        }
        return timeoutMillis * 1_000_000L;
    }

    /** Starts protocol verification for a newly connected transport peer. */
    void beginHandshake(long connectionId) {
        if (connectedPlayers.containsKey(connectionId) || pendingHandshakes.containsKey(connectionId)) {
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

    /**
     * Verifies a response at its transport receipt time and removes successful pending state.
     *
     * @return true when the peer passed verification and can be assigned a player
     */
    boolean completeHandshake(TransportEvent.Message message) {
        long connectionId = message.connectionId();
        PendingHandshake pending = pendingHandshakes.get(connectionId);
        if (pending == null) {
            return false;
        }
        // A timely response may wait behind a long physics tick. Network receipt,
        // rather than eventual simulation-thread dispatch, defines the deadline.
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

    /** Disconnects messages that arrive before a connection has an active player assignment. */
    void rejectUnassignedConnection(TransportEvent.Message message) {
        logger.log(System.Logger.Level.WARNING, "Rejected packet from unassigned connection {0}", message.connectionId());
        transport.disconnect(message.connectionId());
    }

    /** Removes connection state, returning its player so ServerLoop can clear gameplay-owned state. */
    GameState.Player removeConnection(long connectionId) {
        pendingHandshakes.remove(connectionId);
        return connectedPlayers.remove(connectionId);
    }

    /** Records or replaces the player associated with a verified transport peer. */
    void associatePlayer(long connectionId, GameState.Player player) {
        connectedPlayers.put(connectionId, Objects.requireNonNull(player, "player"));
    }

    /** Returns the current player assignment for a transport peer, if one exists. */
    Optional<GameState.Player> playerForConnection(long connectionId) {
        return Optional.ofNullable(connectedPlayers.get(connectionId));
    }

    /** Exposes assigned players for same-thread server maintenance without exposing mutable map operations. */
    Collection<GameState.Player> assignedPlayers() {
        return assignedPlayers;
    }

    /** Exposes assigned peer IDs for publication and local-save coordination. */
    Set<Long> assignedConnectionIds() {
        return assignedConnectionIds;
    }

    /** Returns a stable key/player pair for local save reassignment when exactly one peer is assigned. */
    Map.Entry<Long, GameState.Player> soleAssignedConnection() {
        if (connectedPlayers.size() != 1) {
            throw new IllegalStateException("Exactly one assigned connection is required");
        }
        Map.Entry<Long, GameState.Player> assignment = connectedPlayers.entrySet().iterator().next();
        return Map.entry(assignment.getKey(), assignment.getValue());
    }

    /** Returns the number of peers with active player assignments. */
    int assignedConnectionCount() {
        return connectedPlayers.size();
    }

    /** Records the rejection reason before disconnecting a peer that failed protocol verification. */
    void rejectHandshakeAndDisconnect(long connectionId, String reason) {
        pendingHandshakes.remove(connectionId);
        logger.log(System.Logger.Level.WARNING, "Handshake rejected for connection {0}: {1}", connectionId, reason);
        transport.disconnect(connectionId);
    }

    private record PendingHandshake(String challenge, long startedNanos) {
    }
}
