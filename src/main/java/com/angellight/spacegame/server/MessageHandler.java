package com.angellight.spacegame.server;

import java.util.Objects;

import com.angellight.spacegame.network.DiagnosticCapturePacket;
import com.angellight.spacegame.network.FireProjectilePacket;
import com.angellight.spacegame.network.GameplayPacket;
import com.angellight.spacegame.network.PacketSerializer;
import com.angellight.spacegame.network.PingPacket;
import com.angellight.spacegame.network.RespawnRequestPacket;
import com.angellight.spacegame.network.SpaceShipIntentPacket;
import com.angellight.spacegame.network.TimeAccelerationPacket;
import com.angellight.spacegame.GameState;
import com.angellight.spacegame.network.transport.TransportEvent;

/** Routes verified client messages and dispatches gameplay packets to ServerLoop operations. */
final class MessageHandler {
    private final ConnectionManager connections;
    private final GameplayHandlers gameplay;
    private final System.Logger logger;

    /**
     * Creates the routing boundary around connection state and narrow gameplay operations.
     *
     * @param connections manager for handshake state and player associations
     * @param gameplay existing ServerLoop operations used by packet dispatch
     * @param logger logger retaining the server's existing network log category
     */
    MessageHandler(ConnectionManager connections, GameplayHandlers gameplay, System.Logger logger) {
        this.connections = Objects.requireNonNull(connections, "connections");
        this.gameplay = Objects.requireNonNull(gameplay, "gameplay");
        this.logger = Objects.requireNonNull(logger, "logger");
    }

    /** Routes one message without changing the order in which ServerLoop drained it. */
    void routeMessage(TransportEvent.Message message, double secondsPerUpdate, boolean simulationFaulted) {
        long connectionId = message.connectionId();
        boolean handshakePending = connections.hasPendingHandshake(connectionId);
        GameState.Player player = connections.playerForConnection(connectionId).orElse(null);
        switch (determineMessageRoute(handshakePending, player, simulationFaulted)) {
            case HANDSHAKE -> completeHandshake(message);
            case UNASSIGNED -> connections.rejectUnassignedConnection(message);
            case PAUSED -> applyPausedGameplay(message, player);
            case GAMEPLAY -> dispatchGameplay(message, player, secondsPerUpdate);
        }
    }

    /** Retains handshake, assignment, fault, then normal gameplay priority. */
    private MessageRoute determineMessageRoute(boolean handshakePending, GameState.Player player, boolean simulationFaulted) {
        if (handshakePending) return MessageRoute.HANDSHAKE;
        if (player == null) return MessageRoute.UNASSIGNED;
        if (simulationFaulted) return MessageRoute.PAUSED;
        return MessageRoute.GAMEPLAY;
    }

    /** Completes verification before asking ServerLoop to create and assign a player. */
    private void completeHandshake(TransportEvent.Message message) {
        if (!connections.completeHandshake(message)) {
            return;
        }
        try {
            gameplay.assignPlayer(message.connectionId());
        } catch (IllegalArgumentException invalid) {
            connections.rejectHandshakeAndDisconnect(message.connectionId(), "malformed response: " + invalid.getMessage());
        }
    }

    /** Decodes and dispatches one authorized client gameplay request. */
    private void dispatchGameplay(TransportEvent.Message message, GameState.Player player, double secondsPerUpdate) {
        try {
            GameplayPacket<?> packet = PacketSerializer.deserializeGameplay(message.payload());
            switch (packet.getType()) {
                case SHIP_INTENT -> gameplay.applyShipIntent(player, (SpaceShipIntentPacket) packet);
                case RESPAWN_REQUEST -> gameplay.respawnPlayer(message, player, (RespawnRequestPacket) packet);
                case TIME_ACCELERATION -> gameplay.applyTimeAcceleration(player, (TimeAccelerationPacket) packet, secondsPerUpdate);
                case FIRE_PROJECTILE -> gameplay.fireProjectile(message, player, (FireProjectilePacket) packet);
                case PING -> gameplay.replyToProbe(message, (PingPacket) packet);
                case DIAGNOSTIC_CAPTURE -> gameplay.recordDiagnosticCapture(message, player, (DiagnosticCapturePacket) packet);
                default -> throw new IllegalArgumentException("No gameplay handler for packet type " + packet.getType());
            }
        } catch (IllegalArgumentException invalid) {
            logger.log(System.Logger.Level.WARNING, "Rejected gameplay packet from connection {0}: {1}", message.connectionId(), invalid.getMessage());
        }
    }

    /** Keeps latency probes available while refusing gameplay changes during a numerical pause. */
    private void applyPausedGameplay(TransportEvent.Message message, GameState.Player player) {
        try {
            GameplayPacket<?> packet = PacketSerializer.deserializeGameplay(message.payload());
            switch (packet.getType()) {
                case PING -> gameplay.replyToProbe(message, (PingPacket) packet);
                case DIAGNOSTIC_CAPTURE -> gameplay.recordDiagnosticCapture(message, player, (DiagnosticCapturePacket) packet);
                default -> { }
            }
        } catch (IllegalArgumentException invalid) {
            logger.log(System.Logger.Level.WARNING, "Rejected gameplay packet while simulation is paused: {0}", invalid.getMessage());
        }
    }

    /** Supplies existing authoritative ServerLoop operations without exposing the loop itself. */
    interface GameplayHandlers {
        /** Assigns a player after a connection has passed handshake verification. */
        void assignPlayer(long connectionId);

        /** Applies one validated spacecraft intent. */
        void applyShipIntent(GameState.Player player, SpaceShipIntentPacket packet);

        /** Applies one authoritative respawn request. */
        void respawnPlayer(TransportEvent.Message message, GameState.Player player, RespawnRequestPacket packet);

        /** Applies one time multiplier request for the assigned player. */
        void applyTimeAcceleration(GameState.Player player, TimeAccelerationPacket packet, double secondsPerUpdate);

        /** Applies one validated projectile request. */
        void fireProjectile(TransportEvent.Message message, GameState.Player player, FireProjectilePacket packet);

        /** Replies to one rate-limited diagnostic probe. */
        void replyToProbe(TransportEvent.Message message, PingPacket packet);

        /** Starts or stops a locally authorized diagnostic recording. */
        void recordDiagnosticCapture(TransportEvent.Message message, GameState.Player player, DiagnosticCapturePacket packet);
    }

    private enum MessageRoute {
        HANDSHAKE,
        UNASSIGNED,
        PAUSED,
        GAMEPLAY
    }
}
