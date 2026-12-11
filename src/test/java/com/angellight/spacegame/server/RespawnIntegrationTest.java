package com.angellight.spacegame.server;

// TODO [DAMAGE-REWORK] Review this code when reworking damage and collision results.

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import com.angellight.spacegame.network.HandshakeTestSupport;
import com.angellight.spacegame.network.Packet;
import com.angellight.spacegame.network.PacketSerializer;
import com.angellight.spacegame.network.RespawnRequestPacket;
import com.angellight.spacegame.network.SpaceShipIntentPacket;
import com.angellight.spacegame.network.PlayerAssignmentPacket;
import com.angellight.spacegame.GameInitializer;
import com.angellight.spacegame.GameSimulation;
import com.angellight.spacegame.math.Vec2;
import com.angellight.spacegame.network.transport.InProcessTransport;
import com.angellight.spacegame.network.transport.Transport;
import com.angellight.spacegame.network.transport.TransportEvent;
import com.angellight.spacegame.network.transport.TransportOptions;
import com.angellight.spacegame.physics.CircleCollider;
import com.angellight.spacegame.physics.PhysicalBody;
import com.angellight.spacegame.ship.SpaceShipIntent;
import com.angellight.spacegame.world.SimulationEnvironment;
import com.angellight.spacegame.serialization.SaveStorage;
import java.util.Map;

class RespawnIntegrationTest {
    @Test
    void localLoadRestoresWreckAssignmentAndAllowsAnotherRespawn(@TempDir Path directory) throws Exception {
        var state = GameInitializer.createWorld(SimulationEnvironment.EMPTY_SPACE);
        try (InProcessTransport server = InProcessTransport.listen(TransportOptions.DEFAULT); Transport client = server.connect()) {
            long connection = ((TransportEvent.Connected) client.pollEvent()).connectionId();
            ServerLoop loop = new ServerLoop(state, server, 1);
            HandshakeTestSupport.authenticate(loop, client, connection, 0.001);
            PlayerAssignmentPacket initial = assignment(client);
            var ship = state.getFirstPlayer().spacecraft();
            ship.physicalBody.setVelocity(300, 0);
            PhysicalBody obstacle = new PhysicalBody(state.identification, 1);
            obstacle.setCollider(new CircleCollider(0.5));
            obstacle.setPosition(2, 0);
            state.physics.bodies.add(obstacle);
            new GameSimulation(state).step(0.1, Map.of());
            assertTrue(ship.isWreck());
            SaveStorage storage = new SaveStorage(directory);
            var saved = loop.enqueueLocal(storage, "wreck", ServerLoop.LocalOperation.SAVE);
            loop.update(0.001);
            saved.join();
            assertTrue(client.send(connection, PacketSerializer.serialize(new RespawnRequestPacket(initial.spacecraftId()))));
            loop.update(0.001);
            PlayerAssignmentPacket replacement = assignment(client);
            assertNotEquals(initial.spacecraftId(), replacement.spacecraftId());
            var loaded = loop.enqueueLocal(storage, "wreck", ServerLoop.LocalOperation.LOAD);
            loop.update(0.001);
            loaded.join();
            assertEquals(initial, assignment(client));
            assertTrue(loop.getState().getFirstPlayer().spacecraft().isWreck());
            assertTrue(client.send(connection, PacketSerializer.serialize(new RespawnRequestPacket(initial.spacecraftId()))));
            loop.update(0.001);
            PlayerAssignmentPacket restoredReplacement = assignment(client);
            assertEquals(initial.playerId(), restoredReplacement.playerId());
            assertNotEquals(initial.spacecraftId(), restoredReplacement.spacecraftId());
        }
    }

    @Test
    void onlyAssignedWreckRespawnsAndStaleRequestsCannotControlReplacement() throws Exception {
        var state = GameInitializer.createWorld(SimulationEnvironment.EMPTY_SPACE);
        try (InProcessTransport server = InProcessTransport.listen(TransportOptions.DEFAULT); Transport first = server.connect(); Transport second = server.connect()) {
            long firstConnection = ((TransportEvent.Connected) first.pollEvent()).connectionId();
            long secondConnection = ((TransportEvent.Connected) second.pollEvent()).connectionId();
            ServerLoop loop = new ServerLoop(state, server, 1);
            loop.update(0.0005);
            HandshakeTestSupport.respond(first, firstConnection, HandshakeTestSupport.challenge(first));
            HandshakeTestSupport.respond(second, secondConnection, HandshakeTestSupport.challenge(second));
            loop.update(0.0005);
            PlayerAssignmentPacket initial = assignment(first);
            PlayerAssignmentPacket other = assignment(second);
            first.pollEvent();
            second.pollEvent();
            var player = loop.playerForConnection(1).orElseThrow();
            var old = player.spacecraft();
            loop.playerForConnection(2).orElseThrow().spacecraft().physicalBody.setPosition(100, 0);
            old.physicalBody.setPosition(0, 0);
            old.physicalBody.setVelocity(300, 0);
            PhysicalBody obstacle = new PhysicalBody(state.identification, 1);
            obstacle.setCollider(new CircleCollider(0.5));
            obstacle.setPosition(2, 0);
            state.physics.bodies.add(obstacle);
            new GameSimulation(state).step(0.1, Map.of());
            assertTrue(old.isWreck());
            assertTrue(second.send(secondConnection, PacketSerializer.serialize(new RespawnRequestPacket(initial.spacecraftId()))));
            loop.update(0.001);
            assertEquals(other.spacecraftId(), loop.playerForConnection(2).orElseThrow().spacecraft().getID());
            assertTrue(first.send(firstConnection, PacketSerializer.serialize(new RespawnRequestPacket(initial.spacecraftId()))));
            assertTrue(first.send(firstConnection, PacketSerializer.serialize(new RespawnRequestPacket(initial.spacecraftId()))));
            assertTrue(first.send(firstConnection, PacketSerializer.serialize(new SpaceShipIntentPacket(new SpaceShipIntent(0.8, 0), 1, initial.spacecraftId()))));
            loop.update(0.001);
            PlayerAssignmentPacket replacement = assignment(first);
            assertEquals(initial.playerId(), replacement.playerId());
            assertNotEquals(initial.spacecraftId(), replacement.spacecraftId());
            assertEquals(replacement.spacecraftId(), player.spacecraft().getID());
            assertEquals(0, player.spacecraft().physicalBody.getVelocity().x, 1e-9);
            assertTrue(old.physicalBody.getCollider().getGeometry().contains(0, 0));
            assertTrue(first.send(firstConnection, PacketSerializer.serialize(new SpaceShipIntentPacket(new SpaceShipIntent(0.8, 0), 2, replacement.spacecraftId()))));
            loop.update(0.01);
            assertEquals(0.04, player.spacecraft().physicalBody.getVelocity().x, 1e-8);
            int count = 0;
            for (var ship : state.spacecraft) count++;
            assertEquals(3, count);
        }
    }

    private static PlayerAssignmentPacket assignment(Transport transport) {
        TransportEvent event;
        while ((event = transport.pollEvent()) != null) {
            if (event instanceof TransportEvent.Message message) {
                Packet<?> packet = PacketSerializer.deserialize(message.payload());
                if (packet instanceof PlayerAssignmentPacket assignment) {
                    return assignment;
                }
            }
        }
        throw new AssertionError("Missing assignment");
    }
}
