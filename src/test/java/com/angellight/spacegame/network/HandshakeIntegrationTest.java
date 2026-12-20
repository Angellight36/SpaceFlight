package com.angellight.spacegame.network;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import com.angellight.spacegame.GameInitializer;
import com.angellight.spacegame.network.transport.InProcessTransport;
import com.angellight.spacegame.network.transport.Transport;
import com.angellight.spacegame.network.transport.TransportEvent;
import com.angellight.spacegame.network.transport.TransportOptions;
import com.angellight.spacegame.server.ServerLoop;
import com.angellight.spacegame.snapshot.CelestialSnapshot;
import com.angellight.spacegame.world.SimulationEnvironment;

class HandshakeIntegrationTest {
    @Test
    void authenticatedPlayerReceivesComponentAssignmentAndWorldSnapshot() throws Exception {
        var state = GameInitializer.createWorld(SimulationEnvironment.SINGLE_PLANET);
        int celestialBodies = state.physics.size();
        try (InProcessTransport listener = InProcessTransport.listen(TransportOptions.DEFAULT); Transport client = listener.connect()) {
            long connectionId = HandshakeTestSupport.connected(client);
            ServerLoop server = new ServerLoop(state, listener, 1, 30, 1000);
            server.update(0.01);
            HandshakeChallengePacket challenge = HandshakeTestSupport.challenge(client);
            assertEquals(HandshakeChallengePacket.PROTOCOL_VERSION, challenge.protocolVersion());

            HandshakeTestSupport.respond(client, connectionId, challenge);
            server.update(0.01);

            TransportEvent event = client.pollEvent();
            assertInstanceOf(TransportEvent.Message.class, event);
            ComponentAssignmentPacket assignment = assertInstanceOf(ComponentAssignmentPacket.class, PacketSerializer.deserialize(((TransportEvent.Message) event).payload()));
            event = client.pollEvent();
            assertInstanceOf(TransportEvent.Message.class, event);
            Packet<?> packet = PacketSerializer.deserialize(((TransportEvent.Message) event).payload());
            WorldSnapshotPacket snapshot = assertInstanceOf(WorldSnapshotPacket.class, packet);
            assertEquals(celestialBodies + 10, snapshot.entities().size());
            assertEquals(celestialBodies + 10, state.physics.size());
            boolean found = false;
            for (var entity : snapshot.entities()) {
                if (entity.identity().id() == assignment.structure()) found = true;
            }
            assertTrue(found);
        }
    }

    @Test
    void mismatchedChallengeResponseDoesNotAuthenticateObserverOrCreateEntities() throws Exception {
        var state = GameInitializer.createWorld(SimulationEnvironment.EMPTY_SPACE);
        int initialBodies = state.physics.size();
        try (InProcessTransport listener = InProcessTransport.listen(TransportOptions.DEFAULT); Transport client = listener.connect()) {
            long connectionId = HandshakeTestSupport.connected(client);
            ServerLoop server = new ServerLoop(state, listener, 1, 30, 1000);
            server.update(0.01);
            HandshakeChallengePacket challenge = HandshakeTestSupport.challenge(client);
            assertTrue(client.send(connectionId, PacketSerializer.serialize(new HandshakeResponsePacket("0".repeat(64), challenge.protocolVersion()))));
            server.update(0.01);

            assertTrue(HandshakeTestSupport.disconnected(client));
            assertEquals(initialBodies, state.physics.size());
            assertFalse(client.pollEvent() instanceof TransportEvent.Message);
        }
    }
}
