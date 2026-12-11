package com.angellight.spacegame.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

import com.angellight.engine.Engine;
import com.angellight.spacegame.network.HandshakeChallengePacket;
import com.angellight.spacegame.network.HandshakeTestSupport;
import com.angellight.spacegame.network.Packet;
import com.angellight.spacegame.network.PacketSerializer;
import com.angellight.spacegame.network.PingPacket;
import com.angellight.spacegame.network.PlayerAssignmentPacket;
import com.angellight.spacegame.network.PongPacket;
import com.angellight.spacegame.network.SpaceShipIntentPacket;
import com.angellight.spacegame.network.TimeAccelerationPacket;
import com.angellight.spacegame.network.WorldSnapshotPacket;
import com.angellight.spacegame.GameInitializer;
import com.angellight.spacegame.GameState;
import com.angellight.spacegame.geometry.Circle;
import com.angellight.spacegame.math.Vec2;
import com.angellight.spacegame.physics.Collider;
import com.angellight.spacegame.physics.PhysicalBody;
import com.angellight.spacegame.network.transport.InProcessTransport;
import com.angellight.spacegame.network.transport.TcpTransport;
import com.angellight.spacegame.network.transport.Transport;
import com.angellight.spacegame.network.transport.TransportEvent;
import com.angellight.spacegame.network.transport.TransportOptions;
import com.angellight.spacegame.ship.SpaceShipIntent;
import com.angellight.spacegame.snapshot.CollisionSnapshot;
import com.angellight.spacegame.snapshot.ForceSampleSnapshot;
import com.angellight.spacegame.world.SimulationEnvironment;

class ServerLoopTest {
    @Test
    void defaultPublicationCountsUnscaledTicksAndBootstrapsNewPeers() throws InterruptedException {
        GameState state = GameInitializer.createWorld(SimulationEnvironment.EMPTY_SPACE);
        try (InProcessTransport server = InProcessTransport.listen(TransportOptions.DEFAULT);
                Transport client = server.connect()) {
            long peer = connected(client);
            ServerLoop loop = new ServerLoop(state, server, 1);
            double dt = 1.0 / 240;
            loop.update(dt / 2);
            HandshakeTestSupport.respond(client, peer, HandshakeTestSupport.challenge(client));
            loop.update(dt / 2);
            assignment(client);
            assertEquals(2, world(client).context().update());
            assertTrue(client.send(peer, PacketSerializer.serialize(new TimeAccelerationPacket(0))));
            for (int tick = 2; tick <= 17; tick++) {
                loop.update(dt);
                if (tick == 9 || tick == 17) {
                    var paused = world(client);
                    assertEquals(tick + 1, paused.context().update());
                    assertEquals(dt, paused.context().simulationSeconds());
                    assertEquals(0, paused.context().timeAcceleration());
                    assertFalse(paused.context().numericalFailurePaused());
                } else {
                    assertNull(client.pollEvent());
                }
            }
            try (Transport newPeer = server.connect()) {
                long newPeerId = connected(newPeer);
                loop.update(dt / 2);
                HandshakeTestSupport.respond(newPeer, newPeerId, HandshakeTestSupport.challenge(newPeer));
                loop.update(dt / 2);
                assignment(newPeer);
                assertEquals(20, world(newPeer).context().update());
            }
        }
    }

    @Test
    void collisionFaultPublishesAClientVisibleNumericalPauseAndCompleteLogText() throws InterruptedException {
        GameState state = GameInitializer.createWorld(SimulationEnvironment.EMPTY_SPACE);
        try (InProcessTransport serverTransport = InProcessTransport.listen(TransportOptions.DEFAULT); Transport client = serverTransport.connect()) {
            long peer = connected(client);
            ServerLoop server = new ServerLoop(state, serverTransport, 1);
            HandshakeTestSupport.authenticate(server, client, peer, 1.0 / 240);
            assignment(client);
            assertFalse(world(client).context().numericalFailurePaused());

            GameState.Player player = server.playerForConnection(peer).orElseThrow();
            PhysicalBody ship = player.spacecraft().physicalBody;
            PhysicalBody obstacle = new PhysicalBody(state.identification, Double.MIN_VALUE);
            obstacle.setCollider(new Collider(new Circle(0.5)));
            ship.setPosition(0, 0);
            ship.setVelocity(0, 0);
            obstacle.setPosition(0.95, 0);
            state.physics.bodies.add(obstacle);

            double beforeFailure = state.getSimulationSeconds();
            server.update(1.0 / 240);
            assertNotNull(server.getSimulationFault());
            assertTrue(server.getSimulationFault().getMessage().contains("Overlapping contact has no finite effective mass"), server.getSimulationFault().getMessage());
            assertEquals(beforeFailure, state.getSimulationSeconds());

            for (int tick = 0; tick < 10; tick++) server.update(1.0 / 240);
            WorldSnapshotPacket paused = world(client);
            assertEquals(0, paused.context().timeAcceleration());
            assertTrue(paused.context().numericalFailurePaused());
            String log = ServerLoop.collisionFailureMessage(state.getSimulationSeconds(), 1, server.getSimulationFault());
            assertTrue(log.contains("Overlapping contact has no finite effective mass"), log);

            assertTrue(client.send(peer, PacketSerializer.serialize(new PingPacket(1))));
            server.update(1.0 / 240);
            TransportEvent.Message response = assertInstanceOf(TransportEvent.Message.class, client.pollEvent(5, TimeUnit.SECONDS));
            assertEquals(1, assertInstanceOf(PongPacket.class, PacketSerializer.deserialize(response.payload())).sequence());
            assertEquals(beforeFailure, state.getSimulationSeconds());
        }
    }
    @Test
    void queuedConnectionsJoinTheSameUniverseWithDistinctAssignmentsAndSpawns() throws InterruptedException {
        GameState state = GameInitializer.createWorld(SimulationEnvironment.SINGLE_PLANET);
        var system = state.universe.starSystems.get(0);
        assertFalse(state.players.iterator().hasNext());
        assertFalse(state.spacecraft.iterator().hasNext());

        try (InProcessTransport server = InProcessTransport.listen(TransportOptions.DEFAULT);
                Transport first = server.connect();
                Transport second = server.connect()) {
            ServerLoop loop = new ServerLoop(state, server, 4);
            assertFalse(state.players.iterator().hasNext());
            long firstPeer = assertInstanceOf(TransportEvent.Connected.class, first.pollEvent()).connectionId();
            long secondPeer = assertInstanceOf(TransportEvent.Connected.class, second.pollEvent()).connectionId();
            assertNull(first.pollEvent());
            loop.update(0.0005);
            HandshakeTestSupport.respond(first, firstPeer, HandshakeTestSupport.challenge(first));
            HandshakeTestSupport.respond(second, secondPeer, HandshakeTestSupport.challenge(second));
            loop.update(0.0005);

            GameState.Player a = loop.playerForConnection(1).orElseThrow();
            GameState.Player b = loop.playerForConnection(2).orElseThrow();
            assertEquals(new PlayerAssignmentPacket(a.getID(), a.spacecraft().getID()), assignment(first));
            assertEquals(new PlayerAssignmentPacket(b.getID(), b.spacecraft().getID()), assignment(second));
            assertNotEquals(a.id(), b.id());
            assertSame(system, state.universe.starSystems.get(0));
            assertEquals(1, state.universe.starSystems.size());
            assertEquals(3, state.physics.bodies.size());
            assertSeparate(a, b);
            assertEquals(0.001, state.getSimulationSeconds());
            WorldSnapshotPacket snapshot = world(first);
            assertEquals(snapshot, world(second));
            assertEquals(2, snapshot.context().update());
            assertEquals(3, snapshot.entities().size());
            assertEquals(0.001, snapshot.context().simulationSeconds());
            assertTrue(snapshot.entities().get(0).component(ForceSampleSnapshot.class).isPresent());
            var planet = snapshot.entities().get(0).component(CollisionSnapshot.class).orElseThrow();
            assertEquals(state.physics.bodies.get(0).getCollider().getRadius(), planet.boundingRadius());
            assertTrue(planet.contacts().get(0).force().length() > 0);
            assertNull(first.pollEvent());
            assertNull(second.pollEvent());
        }
    }

    @Test
    void disconnectClearsIntentWithoutRemovingThePlayerOrCraft() throws InterruptedException {
        GameState state = GameInitializer.createWorld(SimulationEnvironment.EMPTY_SPACE);
        try (InProcessTransport server = InProcessTransport.listen(TransportOptions.DEFAULT);
                Transport first = server.connect()) {
            ServerLoop loop = new ServerLoop(state, server, 2);
            long peer = assertInstanceOf(TransportEvent.Connected.class, first.pollEvent()).connectionId();
            HandshakeTestSupport.authenticate(loop, first, peer, 0.125);
            assignment(first);
            world(first);
            GameState.Player player = loop.playerForConnection(1).orElseThrow();

            SpaceShipIntent intent = new SpaceShipIntent(0.4, 0);
            assertTrue(first.send(peer, PacketSerializer.serialize(new SpaceShipIntentPacket(intent))));
            loop.update(0.125);
            assertEquals(0.25, player.spacecraft().physicalBody.getVelocity().x);
            loop.update(0.125);
            assertEquals(0.5, player.spacecraft().physicalBody.getVelocity().x);
            assertTrue(first.send(peer, PacketSerializer.serialize(new SpaceShipIntentPacket(SpaceShipIntent.NONE))));
            loop.update(0.125);
            assertEquals(0.5, player.spacecraft().physicalBody.getVelocity().x);
            // A message already queued from this connection cannot override its disconnect.
            assertTrue(first.send(peer, PacketSerializer.serialize(new SpaceShipIntentPacket(intent))));
            first.close();
            assertSame(player, loop.playerForConnection(1).orElseThrow());
            loop.update(0.125);
            assertTrue(loop.playerForConnection(1).isEmpty());
            assertSame(player, state.getPlayer(player.id()));
            assertSame(player.spacecraft(), state.spacecraft.iterator().next());
            assertSame(player.spacecraft().physicalBody, state.physics.bodies.get(0));
            assertEquals(0.5, player.spacecraft().physicalBody.getVelocity().x);

            try (Transport rejoined = server.connect()) {
                long rejoinedPeer = connected(rejoined);
                HandshakeTestSupport.authenticate(loop, rejoined, rejoinedPeer, 0.125);
                GameState.Player replacement = loop.playerForConnection(2).orElseThrow();
                assertNotEquals(player.getID(), assignment(rejoined).playerId());
                assertNotEquals(player.id(), replacement.id());
                assertSeparate(player, replacement);
            }
        }
    }

    @Test
    void loopbackTcpReconnectGetsFreshAssignmentAndRejectsStaleShipTarget() throws Exception {
        GameState state = GameInitializer.createWorld(SimulationEnvironment.EMPTY_SPACE);
        var address = new InetSocketAddress(InetAddress.getLoopbackAddress(), 0);
        try (TcpTransport listener = TcpTransport.listen(address, TransportOptions.DEFAULT);
                Transport first = TcpTransport.connect(listener.localAddress(), TransportOptions.DEFAULT)) {
            ServerLoop loop = new ServerLoop(state, listener, 2);
            long firstPeer = connected(first);
            PlayerAssignmentPacket originalAssignment = authenticateTcp(loop, first, firstPeer);
            GameState.Player original = loop.playerForConnection(1).orElseThrow();
            assertEquals(originalAssignment.playerId(), original.getID());
            assertEquals(originalAssignment.spacecraftId(), original.spacecraft().getID());

            SpaceShipIntent intent = new SpaceShipIntent(0.4, 0);
            assertTrue(first.send(firstPeer, PacketSerializer.serialize(new SpaceShipIntentPacket(intent, 1, originalAssignment.spacecraftId()))));
            long intentDeadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
            while (original.spacecraft().physicalBody.getVelocity().x == 0 && System.nanoTime() < intentDeadline) {
                loop.update(0.01);
                Thread.sleep(2);
            }
            assertTrue(original.spacecraft().physicalBody.getVelocity().x > 0, "The first TCP client should control its assigned craft");
            assertTrue(first.send(firstPeer, PacketSerializer.serialize(new SpaceShipIntentPacket(SpaceShipIntent.NONE, 2, originalAssignment.spacecraftId()))));
            for (int tick = 0; tick < 10; tick++) {
                loop.update(0.01);
                Thread.sleep(2);
            }
            double retainedVelocity = original.spacecraft().physicalBody.getVelocity().x;

            first.close();
            long disconnectDeadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
            while (loop.playerForConnection(1).isPresent() && System.nanoTime() < disconnectDeadline) {
                loop.update(0.001);
                Thread.sleep(2);
            }
            assertTrue(loop.playerForConnection(1).isEmpty(), "The server should clear the disconnected TCP association");
            assertSame(original, state.getPlayer(original.id()), "Disconnect should retain the world player");

            try (Transport rejoined = TcpTransport.connect(listener.localAddress(), TransportOptions.DEFAULT)) {
                long rejoinedPeer = connected(rejoined);
                PlayerAssignmentPacket replacementAssignment = authenticateTcp(loop, rejoined, rejoinedPeer);
                GameState.Player replacement = loop.playerForConnection(2).orElseThrow();
                assertNotEquals(originalAssignment.playerId(), replacementAssignment.playerId());
                assertNotEquals(originalAssignment.spacecraftId(), replacementAssignment.spacecraftId());
                assertEquals(replacementAssignment.playerId(), replacement.getID());

                assertTrue(rejoined.send(rejoinedPeer, PacketSerializer.serialize(new SpaceShipIntentPacket(intent, 99, originalAssignment.spacecraftId()))));
                assertTrue(rejoined.send(rejoinedPeer, PacketSerializer.serialize(new SpaceShipIntentPacket(intent, 1, replacementAssignment.spacecraftId()))));
                WorldSnapshotPacket acknowledged = null;
                long replacementDeadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
                while (acknowledged == null && System.nanoTime() < replacementDeadline) {
                    loop.update(0.01);
                    TransportEvent event = rejoined.pollEvent(20, TimeUnit.MILLISECONDS);
                    if (event instanceof TransportEvent.Message message) {
                        Packet<?> packet = PacketSerializer.deserialize(message.payload());
                        if (packet instanceof WorldSnapshotPacket snapshot && snapshot.appliedIntents().containsKey(replacementAssignment.spacecraftId())) {
                            acknowledged = snapshot;
                        }
                    }
                }
                assertEquals(retainedVelocity, original.spacecraft().physicalBody.getVelocity().x, 1e-9, "A stale target from the first assignment must not affect the retained craft");
                assertNotNull(acknowledged, "The replacement craft should publish a control acknowledgment");
                assertEquals(1L, acknowledged.appliedIntents().get(replacementAssignment.spacecraftId()), "The stale target must not consume the replacement's fresh sequence");
                assertTrue(replacement.spacecraft().physicalBody.getVelocity().x > 0.01, "A fresh low command sequence should control the reconnected client's new craft");
            }
        }
    }

    @Test
    void appliesTheLowestRequestAndPublishesOneSnapshotEvenWhenPaused() throws InterruptedException {
        GameState state = GameInitializer.createWorld(SimulationEnvironment.EMPTY_SPACE);
        try (InProcessTransport server = InProcessTransport.listen(TransportOptions.DEFAULT);
                Transport first = server.connect();
                Transport second = server.connect()) {
            long firstId = connected(first);
            long secondId = connected(second);
            ServerLoop loop = new ServerLoop(state, server, 4);
            loop.update(0.125);
            HandshakeTestSupport.respond(first, firstId, HandshakeTestSupport.challenge(first));
            HandshakeTestSupport.respond(second, secondId, HandshakeTestSupport.challenge(second));
            assertTrue(first.send(firstId, PacketSerializer.serialize(new TimeAccelerationPacket(4))));
            loop.update(0.125);
            assignment(first);
            assignment(second);
            assertTick(first, second, 2, 0.25, 1);

            assertTrue(second.send(secondId, PacketSerializer.serialize(new TimeAccelerationPacket(0.5f))));
            loop.update(0.25);
            assertTick(first, second, 3, 0.375, 0.5f);

            assertTrue(first.send(firstId, PacketSerializer.serialize(new TimeAccelerationPacket(0))));
            assertTrue(second.send(secondId, PacketSerializer.serialize(new TimeAccelerationPacket(2))));
            loop.update(0.25);
            assertTick(first, second, 4, 0.375, 0);

            first.close();
            loop.update(0.25);
            WorldSnapshotPacket resumed = world(second);
            assertEquals(2, resumed.context().timeAcceleration());
            assertEquals(0.875, resumed.context().simulationSeconds());
            assertEquals(2, resumed.entities().size());
            second.close();
            loop.update(0.25);
            assertEquals(1.125, state.getSimulationSeconds());
        }
    }

    @Test
    void invalidAndServerOnlyPacketsLeaveTheLastValidRequestAndIntentUnchanged() throws InterruptedException {
        GameState state = GameInitializer.createWorld(SimulationEnvironment.EMPTY_SPACE);
        try (InProcessTransport server = InProcessTransport.listen(TransportOptions.DEFAULT);
                Transport client = server.connect()) {
            long id = connected(client);
            ServerLoop loop = new ServerLoop(state, server, 2);
            loop.update(0.0625);
            HandshakeTestSupport.respond(client, id, HandshakeTestSupport.challenge(client));
            assertTrue(client.send(id, PacketSerializer.serialize(new TimeAccelerationPacket(2))));
            assertTrue(client.send(id, PacketSerializer.serialize(new SpaceShipIntentPacket(new SpaceShipIntent(0.2, 0)))));
            loop.update(0.0625);
            assignment(client);
            WorldSnapshotPacket initial = world(client);

            String invalidIntent = "Type:SHIP_INTENT\nPayload{\nForce{\nX:NaN\nY:0\n}\nOffset{\nX:0\nY:0\n}\n}\n";
            String invalidAcceleration = "Type:TIME_ACCELERATION\nPayload{\nMultiplier:-1\n}\n";
            String nested = "Type:TIME_ACCELERATION\n" + "Payload{\n".repeat(10_000);
            assertTrue(client.send(id, invalidIntent));
            assertTrue(client.send(id, invalidAcceleration));
            assertTrue(client.send(id, nested));
            assertTrue(client.send(id, PacketSerializer.serialize(new TimeAccelerationPacket(Float.MIN_VALUE))));
            assertTrue(client.send(id, "Type:SHIP_INTENT\nPayload{\nPower:9\nDesiredHeading:0\nHeadingReferenceAngularVelocity:0\n}\n"));
            assertTrue(client.send(id, PacketSerializer.serialize(new PlayerAssignmentPacket(10, 11))));
            assertTrue(client.send(id, PacketSerializer.serialize(initial)));
            loop.update(0.125);

            WorldSnapshotPacket next = world(client);
            assertEquals(2, next.context().timeAcceleration());
            assertEquals(0.4375, next.context().simulationSeconds());
            assertEquals(0.375, state.getFirstPlayer().spacecraft().physicalBody.getVelocity().x);
            assertNull(client.pollEvent());
        }
    }

    @Test
    void joinsAvoidExistingCraftEvenWhenItIsOutsideThePhysicsRegistry() throws InterruptedException {
        GameState state = GameInitializer.create(SimulationEnvironment.EMPTY_SPACE);
        GameState.Player existing = state.getFirstPlayer();
        state.physics.bodies.remove(existing.spacecraft().physicalBody);
        try (InProcessTransport server = InProcessTransport.listen(TransportOptions.DEFAULT);
                Transport client = server.connect()) {
            ServerLoop loop = new ServerLoop(state, server, 1);
            long peer = connected(client);
            HandshakeTestSupport.authenticate(loop, client, peer, 0.125);
            assignment(client);
            assertSeparate(existing, loop.playerForConnection(1).orElseThrow());
            assertSame(existing, state.getPlayer(1));
            assertEquals(1, state.physics.bodies.size());
        }
    }

    @Test
    void independentEngineSchedulerAdvancesTheAuthoritativeState() throws InterruptedException {
        GameState state = GameInitializer.createWorld(SimulationEnvironment.EMPTY_SPACE);
        try (InProcessTransport server = InProcessTransport.listen(TransportOptions.DEFAULT);
                Transport client = server.connect()) {
            ServerLoop loop = new ServerLoop(state, server, 2);
            Engine engine = new Engine();
            CountDownLatch stopped = new CountDownLatch(1);
            loop.configure(engine, 120);
            engine.setOnStopped(stopped::countDown);
            engine.start();
            long peer = connected(client);
            PlayerAssignmentPacket assigned;
            try {
                HandshakeTestSupport.respond(client, peer, HandshakeTestSupport.challenge(client));
                assigned = assignment(client);
            } finally {
                engine.stop();
                assertTrue(stopped.await(5, TimeUnit.SECONDS));
            }
            assertEquals(assigned.playerId(), state.getFirstPlayer().getID());
            assertTrue(state.getSimulationSeconds() >= 1d / 120);
        }
    }

    private static PlayerAssignmentPacket assignment(Transport client) throws InterruptedException {
        TransportEvent.Message message = assertInstanceOf(TransportEvent.Message.class, client.pollEvent(5, TimeUnit.SECONDS));
        return assertInstanceOf(PlayerAssignmentPacket.class, PacketSerializer.deserialize(message.payload()));
    }

    private static long connected(Transport client) {
        return assertInstanceOf(TransportEvent.Connected.class, client.pollEvent()).connectionId();
    }

    private static PlayerAssignmentPacket authenticateTcp(ServerLoop server, Transport client, long peer) throws Exception {
        HandshakeChallengePacket challenge = null;
        long challengeDeadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
        while (challenge == null && System.nanoTime() < challengeDeadline) {
            server.update(0.001);
            TransportEvent event = client.pollEvent(20, TimeUnit.MILLISECONDS);
            if (event instanceof TransportEvent.Message message) {
                Packet<?> packet = PacketSerializer.deserialize(message.payload());
                if (packet instanceof HandshakeChallengePacket received) {
                    challenge = received;
                }
            }
        }
        assertNotNull(challenge, "TCP client should receive the server handshake challenge");
        HandshakeTestSupport.respond(client, peer, challenge);

        PlayerAssignmentPacket assignment = null;
        long assignmentDeadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
        while (assignment == null && System.nanoTime() < assignmentDeadline) {
            server.update(0.001);
            TransportEvent event = client.pollEvent(20, TimeUnit.MILLISECONDS);
            if (event instanceof TransportEvent.Message message) {
                Packet<?> packet = PacketSerializer.deserialize(message.payload());
                if (packet instanceof PlayerAssignmentPacket received) {
                    assignment = received;
                }
            }
        }
        assertNotNull(assignment, "Verified TCP client should receive its assignment");
        return assignment;
    }

    private static WorldSnapshotPacket world(Transport client) throws InterruptedException {
        TransportEvent.Message message = assertInstanceOf(TransportEvent.Message.class, client.pollEvent(5, TimeUnit.SECONDS));
        return assertInstanceOf(WorldSnapshotPacket.class, PacketSerializer.deserialize(message.payload()));
    }

    private static void assertTick(Transport a, Transport b, long update, double seconds, float acceleration) throws InterruptedException {
        WorldSnapshotPacket first = world(a);
        assertEquals(first, world(b));
        assertEquals(update, first.context().update());
        assertEquals(seconds, first.context().simulationSeconds());
        assertEquals(acceleration, first.context().timeAcceleration());
        assertNull(a.pollEvent());
        assertNull(b.pollEvent());
    }

    private static void assertSeparate(GameState.Player a, GameState.Player b) {
        var bodyA = a.spacecraft().physicalBody;
        var bodyB = b.spacecraft().physicalBody;
        double distance = Math.hypot(bodyA.getPositionRef().x - bodyB.getPositionRef().x, bodyA.getPositionRef().y - bodyB.getPositionRef().y);
        assertTrue(distance > bodyA.getCollider().getRadius() + bodyB.getCollider().getRadius());
    }
}
