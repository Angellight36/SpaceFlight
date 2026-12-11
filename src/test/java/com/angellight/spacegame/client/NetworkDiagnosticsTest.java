package com.angellight.spacegame.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import com.angellight.spacegame.network.HandshakeTestSupport;
import com.angellight.spacegame.network.Packet;
import com.angellight.spacegame.network.PacketSerializer;
import com.angellight.spacegame.network.PingPacket;
import com.angellight.spacegame.network.PlayerAssignmentPacket;
import com.angellight.spacegame.network.PongPacket;
import com.angellight.spacegame.network.SpaceShipIntentPacket;
import com.angellight.spacegame.network.TimeAccelerationPacket;
import com.angellight.spacegame.network.WorldSnapshotPacket;
import com.angellight.spacegame.server.ServerLoop;
import com.angellight.spacegame.network.ServerTelemetry;
import com.angellight.spacegame.GameInitializer;
import com.angellight.spacegame.math.Vec2;
import com.angellight.spacegame.network.transport.InProcessTransport;
import com.angellight.spacegame.network.transport.Transport;
import com.angellight.spacegame.network.transport.TransportEvent;
import com.angellight.spacegame.network.transport.TransportOptions;
import com.angellight.spacegame.ship.SpaceShipIntent;
import com.angellight.spacegame.snapshot.ForceSampleSnapshot;
import com.angellight.spacegame.world.SimulationEnvironment;

class NetworkDiagnosticsTest {
    @Test
    void acknowledgesOnlyExecutedThrustAndRejectsOlderCommands() throws InterruptedException {
        try (InProcessTransport listener = InProcessTransport.listen(TransportOptions.DEFAULT);
                Transport client = listener.connect()) {
            long peer = assertInstanceOf(TransportEvent.Connected.class, client.pollEvent()).connectionId();
            ServerLoop loop = new ServerLoop(GameInitializer.createWorld(SimulationEnvironment.EMPTY_SPACE), listener, 2, 100);
            loop.update(0.005);
            HandshakeTestSupport.respond(client, peer, HandshakeTestSupport.challenge(client));
            loop.update(0.005);
            long ship = packet(client, PlayerAssignmentPacket.class).spacecraftId();
            assertTrue(packet(client, WorldSnapshotPacket.class).appliedIntents().isEmpty());

            send(client, peer, new TimeAccelerationPacket(0));
            send(client, peer, new SpaceShipIntentPacket(new SpaceShipIntent(0.4, 0), 2));
            send(client, peer, new SpaceShipIntentPacket(SpaceShipIntent.NONE, 1));
            send(client, peer, new PingPacket(22));
            loop.update(0.01);
            PongPacket pong = packet(client, PongPacket.class);
            assertEquals(22, pong.sequence());
            assertTrue(pong.transport().receivedBytes() > 0);
            assertTrue(pong.transport().sentBytes() > 0);
            assertEquals(0, pong.transport().outgoing());
            assertEquals(0, pong.telemetry().substepsPerSecond());
            assertFalse(packet(client, WorldSnapshotPacket.class).appliedIntents().containsKey(ship));
            assertNull(client.pollEvent());

            send(client, peer, new TimeAccelerationPacket(1));
            loop.update(0.01);
            WorldSnapshotPacket resumed = packet(client, WorldSnapshotPacket.class);
            assertEquals(2L, resumed.appliedIntents().get(ship));
            assertEquals(2, resumed.entities().get(0).component(ForceSampleSnapshot.class).orElseThrow().propulsion().x());
        }
    }

    @Test
    void receiptDoesNotStopThePresentationClockAndUnpaintedIntentsAreSuperseded() {
        try (var link = InProcessTransport.listen(TransportOptions.DEFAULT)) {
            NetworkDiagnostics diagnostics = new NetworkDiagnostics(link);
            diagnostics.sentIntent(1, 100, 130);
            diagnostics.sentIntent(2, 120, 130);
            diagnostics.acknowledge(1, 150);
            diagnostics.appliedSnapshot(1, null, 150, 165, 170);
            assertEquals(50, diagnostics.reading().authoritativeNanos());
            assertEquals(-1, diagnostics.reading().presentationNanos());
            diagnostics.acknowledge(2, 175);
            diagnostics.appliedSnapshot(2, null, 175, 185, 190);
            diagnostics.recordPaint(205);
            assertEquals(55, diagnostics.reading().authoritativeNanos());
            assertEquals(85, diagnostics.reading().presentationNanos());
            assertEquals(15, diagnostics.reading().paintDelayNanos());
            assertEquals(2, diagnostics.reading().paintedSequence());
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
            PingPacket first = packet(listener, PingPacket.class);
            PingPacket second = packet(listener, PingPacket.class);
            assertEquals(2, second.sequence());
            diagnostics.receivedPong(new PongPacket(first.sequence(), ServerTelemetry.EMPTY, listener.statistics(), 10, 750L), 1_500_000_100);
            assertEquals(1_500_000_000, diagnostics.reading().rttNanos());
            diagnostics.appliedSnapshot(1, 750L, 1_500_000_100, 1_500_000_150, 1_500_000_170);
            diagnostics.recordPaint(1_500_000_200);
            assertEquals(750_000_100, diagnostics.reading().snapshotAgeNanos());
        }
    }

    private static void send(Transport transport, long peer, Packet<?> packet) {
        assertTrue(transport.send(peer, PacketSerializer.serialize(packet)));
    }

    private static <T> T packet(Transport transport, Class<T> type) {
        String payload = assertInstanceOf(TransportEvent.Message.class, transport.pollEvent()).payload();
        return assertInstanceOf(type, PacketSerializer.deserialize(payload));
    }
}
