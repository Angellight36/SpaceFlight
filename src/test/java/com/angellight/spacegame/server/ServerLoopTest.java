package com.angellight.spacegame.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import com.angellight.spacegame.GameInitializer;
import com.angellight.spacegame.network.FireProjectilePacket;
import com.angellight.spacegame.network.HandshakeTestSupport;
import com.angellight.spacegame.network.Packet;
import com.angellight.spacegame.network.PacketSerializer;
import com.angellight.spacegame.network.RespawnRequestPacket;
import com.angellight.spacegame.network.TimeAccelerationPacket;
import com.angellight.spacegame.network.WorldSnapshotPacket;
import com.angellight.spacegame.network.transport.InProcessTransport;
import com.angellight.spacegame.network.transport.Transport;
import com.angellight.spacegame.network.transport.TransportEvent;
import com.angellight.spacegame.network.transport.TransportOptions;
import com.angellight.spacegame.world.SimulationEnvironment;

class ServerLoopTest {
    @Test
    void ignoresPreservedGameplayPacketsAndHonorsAuthenticatedObserverTimeRequests() throws Exception {
        var state = GameInitializer.createWorld(SimulationEnvironment.SINGLE_PLANET);
        int initialBodyCount = state.physics.bodies.size();
        try (InProcessTransport listener = InProcessTransport.listen(TransportOptions.DEFAULT); Transport client = listener.connect()) {
            long connectionId = HandshakeTestSupport.connected(client);
            ServerLoop server = new ServerLoop(state, listener, 2, 30, 1000);
            server.update(0.01);
            HandshakeTestSupport.respond(client, connectionId, HandshakeTestSupport.challenge(client));
            server.update(0.01);
            drainSnapshots(client);

            assertTrue(client.send(connectionId, PacketSerializer.serialize(new FireProjectilePacket(0, 1))));
            assertTrue(client.send(connectionId, PacketSerializer.serialize(new RespawnRequestPacket(0))));
            server.update(0.01);
            assertEquals(initialBodyCount, state.physics.bodies.size());
            double beforePause = state.getSimulationSeconds();

            assertTrue(client.send(connectionId, PacketSerializer.serialize(new TimeAccelerationPacket(0))));
            server.update(0.05);
            assertEquals(beforePause, state.getSimulationSeconds());
            WorldSnapshotPacket snapshot = latestSnapshot(client);
            assertEquals(0, snapshot.context().timeAcceleration());
            assertEquals(initialBodyCount, snapshot.entities().size());
        }
    }

    private static void drainSnapshots(Transport client) {
        TransportEvent event;
        while ((event = client.pollEvent()) != null) {
            if (event instanceof TransportEvent.Message message) {
                PacketSerializer.deserialize(message.payload());
            }
        }
    }

    private static WorldSnapshotPacket latestSnapshot(Transport client) {
        WorldSnapshotPacket result = null;
        TransportEvent event;
        while ((event = client.pollEvent()) != null) {
            if (event instanceof TransportEvent.Message message) {
                Packet<?> packet = PacketSerializer.deserialize(message.payload());
                if (packet instanceof WorldSnapshotPacket snapshot) {
                    result = snapshot;
                }
            }
        }
        if (result == null) {
            throw new AssertionError("Expected authoritative world snapshot");
        }
        return result;
    }
}
