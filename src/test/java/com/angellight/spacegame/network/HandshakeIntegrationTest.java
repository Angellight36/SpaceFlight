package com.angellight.spacegame.network;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

import com.angellight.engine.input.KeyboardState;
import com.angellight.engine.input.MouseInput;
import com.angellight.engine.render.transform.WorldScale;
import com.angellight.spacegame.client.ClientLoop;
import com.angellight.spacegame.server.ServerLoop;
import com.angellight.spacegame.GameInitializer;
import com.angellight.spacegame.client.camera.Camera;
import com.angellight.spacegame.network.transport.InProcessTransport;
import com.angellight.spacegame.network.transport.TcpTransport;
import com.angellight.spacegame.network.transport.Transport;
import com.angellight.spacegame.network.transport.TransportEvent;
import com.angellight.spacegame.network.transport.TransportOptions;
import com.angellight.spacegame.client.render.RenderableRegistry;
import com.angellight.spacegame.client.ui.UIRegistry;
import com.angellight.spacegame.world.SimulationEnvironment;

class HandshakeIntegrationTest {
    @Test
    void timelyResponseRemainsValidAfterDelayedSimulationThreadDispatch() throws Exception {
        var state = GameInitializer.createWorld(SimulationEnvironment.EMPTY_SPACE);
        try (InProcessTransport listener = InProcessTransport.listen(TransportOptions.DEFAULT); Transport client = listener.connect()) {
            long peer = HandshakeTestSupport.connected(client);
            ServerLoop server = new ServerLoop(state, listener, 1, 30, 1000);
            server.update(0.001);
            HandshakeTestSupport.respond(client, peer, HandshakeTestSupport.challenge(client));
            // Model a busy simulation thread after the transport has already received the reply.
            Thread.sleep(1100);
            server.update(0.001);
            assertTrue(HandshakeTestSupport.assignment(client).spacecraftId() >= 0);
            assertEquals(1, count(state.players));
        }
    }

    @Test
    void inProcessConnectionReceivesChallengeBeforeAssignmentAndRepeatedResponsesDoNotRespawn() throws Exception {
        var state = GameInitializer.createWorld(SimulationEnvironment.EMPTY_SPACE);
        try (InProcessTransport listener = InProcessTransport.listen(TransportOptions.DEFAULT); Transport client = listener.connect()) {
            long peer = HandshakeTestSupport.connected(client);
            ServerLoop server = new ServerLoop(state, listener, 1, 30, 1000);
            server.update(0.001);

            HandshakeChallengePacket challenge = HandshakeTestSupport.challenge(client);
            assertEquals(HandshakeChallengePacket.PROTOCOL_VERSION, challenge.protocolVersion());
            assertFalse(state.players.iterator().hasNext());
            assertFalse(state.spacecraft.iterator().hasNext());
            assertTrue(client.pollEvent() == null);

            HandshakeTestSupport.respond(client, peer, challenge);
            server.update(0.001);
            PlayerAssignmentPacket assignment = HandshakeTestSupport.assignment(client);
            assertEquals(1, count(state.players));
            assertEquals(1, count(state.spacecraft));
            assertEquals(1, state.physics.bodies.size());
            assertEquals(assignment.playerId(), server.playerForConnection(1).orElseThrow().getID());

            assertTrue(client.send(peer, PacketSerializer.serialize(new HandshakeResponsePacket(challenge.challenge(), challenge.protocolVersion()))));
            server.update(0.001);
            assertEquals(1, count(state.players));
            assertEquals(1, count(state.spacecraft));
        }
    }

    @Test
    void malformedUnexpectedMismatchedAndIncompatibleResponsesNeverCreateGameplayEntities() throws Exception {
        var state = GameInitializer.createWorld(SimulationEnvironment.EMPTY_SPACE);
        try (InProcessTransport listener = InProcessTransport.listen(TransportOptions.DEFAULT)) {
            ServerLoop server = new ServerLoop(state, listener, 1, 30, 1000);
            reject(listener, server, "not a packet", 0);
            reject(listener, server, PacketSerializer.serialize(new TimeAccelerationPacket(2)), 1);
            reject(listener, server, "", 2);
            reject(listener, server, "", 3);
            reject(listener, server, "", 4);
            assertFalse(state.players.iterator().hasNext());
            assertFalse(state.spacecraft.iterator().hasNext());
            assertFalse(state.physics.bodies.iterator().hasNext());
        }
    }

    @Test
    void unansweredHandshakeExpiresAndOrdinaryTcpConnectionDoesNotSpawnAPlayer() throws Exception {
        var state = GameInitializer.createWorld(SimulationEnvironment.EMPTY_SPACE);
        try (InProcessTransport listener = InProcessTransport.listen(TransportOptions.DEFAULT); Transport local = listener.connect()) {
            ServerLoop server = new ServerLoop(state, listener, 1, 30, 1);
            server.update(0.001);
            HandshakeTestSupport.challenge(local);
            Thread.sleep(10);
            server.update(0.001);
            assertTrue(HandshakeTestSupport.disconnected(local));
            assertFalse(state.players.iterator().hasNext());
            assertFalse(state.spacecraft.iterator().hasNext());
        }

        var tcpState = GameInitializer.createWorld(SimulationEnvironment.EMPTY_SPACE);
        try (TcpTransport listener = TcpTransport.listen(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), TransportOptions.DEFAULT);
                Transport rawClient = TcpTransport.connect(listener.localAddress(), TransportOptions.DEFAULT)) {
            long peer = HandshakeTestSupport.connected(rawClient);
            ServerLoop server = new ServerLoop(tcpState, listener, 1, 30, 1000);
            HandshakeChallengePacket challenge = null;
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
            while (challenge == null && System.nanoTime() < deadline) {
                server.update(0.001);
                TransportEvent event = rawClient.pollEvent(20, TimeUnit.MILLISECONDS);
                if (event instanceof TransportEvent.Message message) {
                    challenge = assertInstanceOf(HandshakeChallengePacket.class, PacketSerializer.deserialize(message.payload()));
                }
            }
            assertTrue(challenge != null, "TCP listener should issue a challenge to an ordinary connection");
            assertFalse(tcpState.players.iterator().hasNext());
            assertFalse(tcpState.spacecraft.iterator().hasNext());
            assertTrue(rawClient.send(peer, PacketSerializer.serialize(new TimeAccelerationPacket(1))));
            boolean disconnected = false;
            long rejectionDeadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
            while (!disconnected && System.nanoTime() < rejectionDeadline) {
                server.update(0.001);
                TransportEvent event = rawClient.pollEvent(20, TimeUnit.MILLISECONDS);
                disconnected = event instanceof TransportEvent.Disconnected;
            }
            assertTrue(disconnected, "unexpected pre-handshake gameplay must disconnect the TCP peer");
            assertFalse(tcpState.players.iterator().hasNext());
            assertFalse(tcpState.spacecraft.iterator().hasNext());
            rawClient.close();
            server.update(0.001);
            assertFalse(tcpState.players.iterator().hasNext());
            assertFalse(tcpState.spacecraft.iterator().hasNext());
        }
    }

    @Test
    void tcpClientLoopCompletesHandshakeThroughTheSharedApplicationProtocol() throws Exception {
        var state = GameInitializer.createWorld(SimulationEnvironment.EMPTY_SPACE);
        try (TcpTransport listener = TcpTransport.listen(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), TransportOptions.DEFAULT);
                Transport connection = TcpTransport.connect(listener.localAddress(), TransportOptions.DEFAULT)) {
            ServerLoop server = new ServerLoop(state, listener, 1, 30, 1000);
            RenderableRegistry renderables = new RenderableRegistry();
            ClientLoop client = new ClientLoop(connection, renderables, new Camera(renderables, new WorldScale(1)), new UIRegistry());
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (client.getAssignment().isEmpty() && System.nanoTime() < deadline) {
                server.update(0.001);
                client.step(0.001, new KeyboardState(), new MouseInput(false, 0, 0, Set.of()));
                Thread.sleep(2);
            }
            assertTrue(client.getAssignment().isPresent(), "TCP client should answer the challenge before assignment");
            assertEquals(1, count(state.players));
            assertEquals(1, count(state.spacecraft));
        }
    }

    private static void reject(InProcessTransport listener, ServerLoop server, String supplied, int kind) throws Exception {
        try (Transport client = listener.connect()) {
            long peer = HandshakeTestSupport.connected(client);
            server.update(0.001);
            HandshakeChallengePacket challenge = HandshakeTestSupport.challenge(client);
            String payload = supplied;
            if (kind == 2) {
                payload = PacketSerializer.serialize(new HandshakeResponsePacket("0".repeat(64), HandshakeChallengePacket.PROTOCOL_VERSION));
            }
            if (kind == 3 || kind == 4) {
                int incompatibleVersion = kind == 3 ? HandshakeChallengePacket.PROTOCOL_VERSION - 1 : HandshakeChallengePacket.PROTOCOL_VERSION + 1;
                payload = PacketSerializer.serialize(new HandshakeResponsePacket(challenge.challenge(), incompatibleVersion));
            }
            assertTrue(client.send(peer, payload));
            server.update(0.001);
            assertTrue(HandshakeTestSupport.disconnected(client));
            assertFalse(server.getState().players.iterator().hasNext());
            assertFalse(server.getState().spacecraft.iterator().hasNext());
        }
    }

    private static int count(Iterable<?> values) {
        int count = 0;
        for (Object ignored : values) count++;
        return count;
    }
}
