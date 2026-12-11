package com.angellight.spacegame.network;

import java.util.concurrent.TimeUnit;
import java.util.Set;

import org.junit.jupiter.api.Assertions;

import com.angellight.engine.input.KeyboardState;
import com.angellight.engine.input.MouseInput;
import com.angellight.spacegame.client.ClientLoop;
import com.angellight.spacegame.server.ServerLoop;
import com.angellight.spacegame.network.transport.Transport;
import com.angellight.spacegame.network.transport.TransportEvent;

/** Drives the in-process protocol handshake for client/server integration tests. */
public final class HandshakeTestSupport {
    private HandshakeTestSupport() { }

    public static long connected(Transport client) throws InterruptedException {
        TransportEvent event;
        while ((event = client.pollEvent(2, TimeUnit.SECONDS)) != null) {
            if (event instanceof TransportEvent.Connected connected) {
                return connected.connectionId();
            }
        }
        throw new AssertionError("Missing connection event");
    }

    public static HandshakeChallengePacket challenge(Transport client) throws InterruptedException {
        TransportEvent event;
        while ((event = client.pollEvent(2, TimeUnit.SECONDS)) != null) {
            if (event instanceof TransportEvent.Message message) {
                Packet<?> packet = PacketSerializer.deserialize(message.payload());
                if (packet instanceof HandshakeChallengePacket challenge) {
                    return challenge;
                }
            }
        }
        throw new AssertionError("Missing handshake challenge");
    }

    public static void respond(Transport client, long connectionId, HandshakeChallengePacket challenge) {
        HandshakeResponsePacket response = new HandshakeResponsePacket(challenge.challenge(), HandshakeChallengePacket.PROTOCOL_VERSION);
        Assertions.assertTrue(client.send(connectionId, PacketSerializer.serialize(response)));
    }

    /** Completes a raw transport handshake while retaining both server updates. */
    public static void authenticate(ServerLoop server, Transport client, long connectionId, double totalSeconds) throws InterruptedException {
        server.update(totalSeconds / 2);
        respond(client, connectionId, challenge(client));
        server.update(totalSeconds / 2);
    }

    /** Completes the handshake through the actual desktop client loop. */
    public static void authenticate(ServerLoop server, ClientLoop client, double totalSeconds) {
        double halfSeconds = totalSeconds / 2;
        server.update(halfSeconds);
        client.step(halfSeconds, new KeyboardState(), new MouseInput(false, 0, 0, Set.of()));
        server.update(halfSeconds);
        client.step(halfSeconds, new KeyboardState(), new MouseInput(false, 0, 0, Set.of()));
    }

    public static PlayerAssignmentPacket assignment(Transport client) throws InterruptedException {
        TransportEvent event;
        while ((event = client.pollEvent(2, TimeUnit.SECONDS)) != null) {
            if (event instanceof TransportEvent.Message message) {
                Packet<?> packet = PacketSerializer.deserialize(message.payload());
                if (packet instanceof PlayerAssignmentPacket assignment) {
                    return assignment;
                }
            }
        }
        throw new AssertionError("Missing player assignment");
    }

    static boolean disconnected(Transport client) throws InterruptedException {
        TransportEvent event;
        while ((event = client.pollEvent(2, TimeUnit.SECONDS)) != null) {
            if (event instanceof TransportEvent.Disconnected) {
                return true;
            }
        }
        return false;
    }
}
