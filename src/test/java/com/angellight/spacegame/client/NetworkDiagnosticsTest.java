package com.angellight.spacegame.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

import com.angellight.spacegame.GameInitializer;
import com.angellight.spacegame.network.HandshakeTestSupport;
import com.angellight.spacegame.network.Packet;
import com.angellight.spacegame.network.PacketSerializer;
import com.angellight.spacegame.network.PingPacket;
import com.angellight.spacegame.network.PongPacket;
import com.angellight.spacegame.network.ServerTelemetry;
import com.angellight.spacegame.network.TimeAccelerationPacket;
import com.angellight.spacegame.network.WorldSnapshotPacket;
import com.angellight.spacegame.network.transport.InProcessTransport;
import com.angellight.spacegame.network.transport.Transport;
import com.angellight.spacegame.network.transport.TransportEvent;
import com.angellight.spacegame.network.transport.TransportOptions;
import com.angellight.spacegame.server.ServerLoop;
import com.angellight.spacegame.snapshot.ShipSnapshot;
import com.angellight.spacegame.world.SimulationEnvironment;

class NetworkDiagnosticsTest {
    @Test
    void authenticatedObserverCanPingWithoutAssignment() throws Exception {
        var state = GameInitializer.createWorld(SimulationEnvironment.EMPTY_SPACE);
        int bodyCount = state.physics.size();
        try (InProcessTransport listener = InProcessTransport.listen(TransportOptions.DEFAULT); Transport client = listener.connect()) {
            long peer = HandshakeTestSupport.connected(client);
            ServerLoop server = new ServerLoop(state, listener, 2, 100);
            server.update(0.005);
            HandshakeTestSupport.respond(client, peer, HandshakeTestSupport.challenge(client));
            server.update(0.005);
            assertInstanceOf(com.angellight.spacegame.network.ConstructionSession.class, readPacket(client));
            WorldSnapshotPacket initial = assertInstanceOf(WorldSnapshotPacket.class, readPacket(client));
            assertEquals(bodyCount, initial.entities().size());
            double beforePause = state.getSimulationSeconds();

            send(client, peer, new TimeAccelerationPacket(0));
            send(client, peer, new PingPacket(22));
            server.update(0.01);

            List<Packet<?>> packets = drainPackets(client);
            PongPacket pong = find(packets, PongPacket.class);
            WorldSnapshotPacket publication = find(packets, WorldSnapshotPacket.class);
            assertEquals(22, pong.sequence());
            assertTrue(pong.transport().receivedBytes() > 0);
            assertTrue(pong.transport().sentBytes() > 0);
            assertEquals(0, pong.transport().outgoing());
            assertEquals(0, pong.telemetry().substepsPerSecond());
            assertEquals(bodyCount, publication.entities().size());
            for (var entity : publication.entities()) {
                assertFalse(entity.component(ShipSnapshot.class).isPresent());
            }
            assertEquals(beforePause, state.getSimulationSeconds());
        }
    }

    @Test
    void recordsApplyToPaintLatencyForTheLatestWorldSnapshot() {
        try (var link = InProcessTransport.listen(TransportOptions.DEFAULT)) {
            NetworkDiagnostics diagnostics = new NetworkDiagnostics(link);
            diagnostics.appliedSnapshot(null, 150, 165, 170);
            diagnostics.appliedSnapshot(null, 175, 185, 190);
            diagnostics.recordPaint(205);
            assertEquals(15, diagnostics.reading().paintDelayNanos());
        }
    }

    @Test
    void matchesDelayedPongEvenAfterSendingTheNextProbe() {
        try (var listener = InProcessTransport.listen(TransportOptions.DEFAULT); Transport client = listener.connect()) {
            long peer = assertInstanceOf(TransportEvent.Connected.class, client.pollEvent()).connectionId();
            listener.pollEvent();
            NetworkDiagnostics diagnostics = new NetworkDiagnostics(client);
            diagnostics.toggle();
            diagnostics.probe(peer, 100);
            diagnostics.probe(peer, 1_000_000_100);
            PingPacket first = assertInstanceOf(PingPacket.class, readPacket(listener));
            PingPacket second = assertInstanceOf(PingPacket.class, readPacket(listener));
            assertEquals(2, second.sequence());
            diagnostics.receivedPong(new PongPacket(first.sequence(), ServerTelemetry.EMPTY, listener.statistics(), 10, 750L), 1_500_000_100);
            assertEquals(1_500_000_000, diagnostics.reading().rttNanos());
            diagnostics.appliedSnapshot(750L, 1_500_000_100, 1_500_000_150, 1_500_000_170);
            diagnostics.recordPaint(1_500_000_200);
            assertEquals(750_000_100, diagnostics.reading().snapshotAgeNanos());
        }
    }

    private static void send(Transport transport, long peer, Packet<?> packet) {
        assertTrue(transport.send(peer, PacketSerializer.serialize(packet)));
    }

    private static Packet<?> readPacket(Transport transport) {
        String payload = assertInstanceOf(TransportEvent.Message.class, transport.pollEvent()).payload();
        return PacketSerializer.deserialize(payload);
    }

    private static List<Packet<?>> drainPackets(Transport transport) {
        List<Packet<?>> result = new ArrayList<>();
        TransportEvent event;
        while ((event = transport.pollEvent()) != null) {
            if (event instanceof TransportEvent.Message message) {
                result.add(PacketSerializer.deserialize(message.payload()));
            }
        }
        return result;
    }

    private static <T extends Packet<?>> T find(List<Packet<?>> packets, Class<T> type) {
        for (Packet<?> packet : packets) {
            if (type.isInstance(packet)) {
                return type.cast(packet);
            }
        }
        throw new AssertionError("Missing packet " + type.getSimpleName());
    }
}
