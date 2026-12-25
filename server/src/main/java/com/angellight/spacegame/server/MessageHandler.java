package com.angellight.spacegame.server;

import java.util.Objects;

import com.angellight.spacegame.network.GameplayPacket;
import com.angellight.spacegame.network.ConstructionRequest;
import com.angellight.spacegame.network.ComponentControlPacket;
import com.angellight.spacegame.network.PacketSerializer;
import com.angellight.spacegame.network.PacketType;
import com.angellight.spacegame.network.PingPacket;
import com.angellight.spacegame.network.TimeAccelerationPacket;
import com.angellight.spacegame.network.transport.TransportEvent;

/** Routes authenticated observer messages without assigning player or spacecraft identities. */
final class MessageHandler {
    private final ConnectionManager connections;
    private final GameplayHandlers gameplay;
    private final System.Logger logger;

    /** Creates the routing boundary around handshake state and observer operations. */
    MessageHandler(ConnectionManager connections, GameplayHandlers gameplay, System.Logger logger) {
        this.connections = Objects.requireNonNull(connections, "connections");
        this.gameplay = Objects.requireNonNull(gameplay, "gameplay");
        this.logger = Objects.requireNonNull(logger, "logger");
    }

    /** Routes one client message after transport event ordering has been preserved. */
    void routeMessage(TransportEvent.Message message, double secondsPerUpdate) {
        long connectionId = message.connectionId();
        if (connections.hasPendingHandshake(connectionId)) {
            completeHandshake(message);
            return;
        }
        if (!connections.isAuthenticated(connectionId)) {
            connections.rejectUnauthenticatedConnection(message);
            return;
        }
        dispatchObserverRequest(message, secondsPerUpdate);
    }

    /** Completes the existing challenge-response protocol before granting observer access. */
    private void completeHandshake(TransportEvent.Message message) {
        if (connections.completeHandshake(message)) {
            gameplay.authenticated(message.connectionId());
        }
    }

    /** Dispatches the observer operations that remain active in Stage 0. */
    private void dispatchObserverRequest(TransportEvent.Message message, double secondsPerUpdate) {
        try {
            GameplayPacket<?> packet = PacketSerializer.deserializeGameplay(message.payload());
            if (packet.getType() == PacketType.TIME_ACCELERATION) {
                gameplay.applyTimeAcceleration(message.connectionId(), (TimeAccelerationPacket) packet, secondsPerUpdate);
            }
            else if (packet instanceof ComponentControlPacket control) {
                gameplay.controlComponent(message.connectionId(), control);
            }
            else if (packet instanceof ConstructionRequest edit) {
                gameplay.construction(message.connectionId(), edit);
            }
            else if (packet.getType() == PacketType.PING) {
                gameplay.replyToProbe(message, (PingPacket) packet);
            }
            else {
                logger.log(System.Logger.Level.WARNING, "Ignored inactive gameplay request {0} from authenticated observer {1}", packet.getType(), message.connectionId());
            }
        } catch (IllegalArgumentException invalid) {
            logger.log(System.Logger.Level.WARNING, "Rejected gameplay packet from connection {0}: {1}", message.connectionId(), invalid.getMessage());
        }
    }

    /** Existing server operations available to authenticated observers. */
    interface GameplayHandlers {
        /** Queues a world snapshot for a newly authenticated observer. */
        void authenticated(long connectionId);

        /** Applies an authorized component operating request. */
        void controlComponent(long connectionId, ComponentControlPacket packet);

        void construction(long connectionId, ConstructionRequest request);

        /** Applies one validated time multiplier request from an observer. */
        void applyTimeAcceleration(long connectionId, TimeAccelerationPacket packet, double secondsPerUpdate);

        /** Replies to one rate-limited latency probe. */
        void replyToProbe(TransportEvent.Message message, PingPacket packet);
    }
}
