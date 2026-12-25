package com.angellight.spacegame.network;

import static org.junit.jupiter.api.Assertions.*;

import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;

import com.angellight.spacegame.GameState;
import com.angellight.spacegame.construction.ComponentPreset;
import com.angellight.spacegame.network.transport.TcpTransport;
import com.angellight.spacegame.network.transport.Transport;
import com.angellight.spacegame.network.transport.TransportEvent;
import com.angellight.spacegame.network.transport.TransportOptions;
import com.angellight.spacegame.server.ServerLoop;
import com.angellight.spacegame.snapshot.ConstructionSnapshot;
import com.angellight.spacegame.snapshot.SnapshotRotation;
import com.angellight.spacegame.snapshot.SnapshotVector;
import com.angellight.spacegame.world.SimulationEnvironment;

class ConstructionTcpTest {
    @Test
    void twoPeersObserveEditsAndCannotMutateAnotherPlayersComponents() throws Exception {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        try (TcpTransport listener = TcpTransport.listen(new InetSocketAddress("127.0.0.1", 0), TransportOptions.DEFAULT);
                Transport first = TcpTransport.connect(listener.localAddress(), TransportOptions.DEFAULT);
                Transport second = TcpTransport.connect(listener.localAddress(), TransportOptions.DEFAULT);
                ServerLoop server = new ServerLoop(state, listener, 1, 100)) {
            Peer owner = new Peer(first);
            Peer visitor = new Peer(second);
            await(server, owner, visitor, new Condition() {
                @Override public boolean ready() { return owner.session != null && visitor.session != null && owner.world != null && visitor.world != null; }
            });
            assertEquals(0, owner.world.entities().size());
            assertEquals(0, visitor.world.entities().size());
            owner.edit(new ConstructionRequest.Place(ComponentPreset.BLOCK, owner.session.universe(), false, SnapshotVector.ZERO, new SnapshotRotation(0, 0, 0, 1)));
            await(server, owner, visitor, new Condition() {
                @Override public boolean ready() { return owner.results.size() == 1 && visitor.world.entities().size() == 1; }
            });
            long a = owner.results.get(0).entity();
            assertTrue(owner.results.get(0).accepted(), owner.results.get(0).message());
            visitor.edit(new ConstructionRequest.Remove(a));
            owner.edit(new ConstructionRequest.Place(ComponentPreset.BLOCK, a, false, new SnapshotVector(1, 0, 0), new SnapshotRotation(0, 0, 0, 1)));
            await(server, owner, visitor, new Condition() {
                @Override public boolean ready() { return owner.results.size() == 2 && visitor.results.size() == 1 && visitor.world.entities().size() == 2; }
            });
            assertFalse(visitor.results.get(0).accepted());
            long b = owner.results.get(1).entity();
            owner.edit(new ConstructionRequest.Attach(a, b, new SnapshotVector(0.5, 0, 0), new SnapshotVector(1, 0, 0), ConstructionRequest.Joint.HINGE));
            await(server, owner, visitor, new Condition() {
                @Override public boolean ready() { return owner.results.size() == 3 && visitor.links(a) == 2; }
            });
            assertTrue(owner.results.get(2).accepted());
            owner.edit(new ConstructionRequest.Detach(a, b, -1));
            owner.edit(new ConstructionRequest.Remove(b));
            visitor.edit(new ConstructionRequest.Remove(b));
            await(server, owner, visitor, new Condition() {
                @Override public boolean ready() { return owner.results.size() == 5 && visitor.results.size() == 2 && visitor.world.entities().size() == 1 && visitor.links(a) == 0; }
            });
            assertTrue(owner.results.get(3).accepted());
            assertTrue(owner.results.get(4).accepted());
            assertFalse(visitor.results.get(1).accepted());
            assertTrue(first.send(owner.id, "Type:CONSTRUCTION_REQUEST\nPayload{\n    Type:PLACE\n}\n"));
            owner.edit(new ConstructionRequest.Remove(b));
            await(server, owner, visitor, new Condition() {
                @Override public boolean ready() { return owner.results.size() == 6; }
            });
            assertFalse(owner.results.get(5).accepted());
            owner.edit(new ConstructionRequest.Place(ComponentPreset.THRUSTER, owner.session.universe(), false, new SnapshotVector(4, 0, 0), new SnapshotRotation(0, 0, 0, 1)));
            await(server, owner, visitor, new Condition() {
                @Override public boolean ready() { return owner.results.size() == 7; }
            });
            long id = owner.results.get(6).entity();
            var thruster = (com.angellight.spacegame.construction.ForceComponent) state.construction.getComponent(new com.angellight.spacegame.ID(id));
            assertNotNull(thruster);
            owner.edit(new ConstructionRequest.Throttle(id, null, 1));
            await(server, owner, visitor, new Condition() {
                @Override public boolean ready() { return thruster.getThrottle() == 1; }
            });
            server.close();
            server.update(1d / 240);
            assertEquals(0, thruster.getThrottle());
        }
    }

    private static void await(ServerLoop server, Peer first, Peer second, Condition condition) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(6);
        while (!condition.ready() && System.nanoTime() < deadline) {
            server.update(1d / 240);
            first.poll();
            second.poll();
            Thread.sleep(2);
        }
        assertTrue(condition.ready(), "Expected TCP state was not received");
    }

    private interface Condition { boolean ready(); }

    private static final class Peer {
        private final Transport socket;
        private final List<ConstructionResult> results = new ArrayList<>();
        private long id, sequence;
        private ConstructionSession session;
        private WorldSnapshotPacket world;

        private Peer(Transport socket) { this.socket = socket; }

        private void poll() {
            TransportEvent event;
            while ((event = socket.pollEvent()) != null) {
                if (event instanceof TransportEvent.Connected connected)
                    id = connected.connectionId();
                else if (event instanceof TransportEvent.Message message) {
                    Packet<?> packet = PacketSerializer.deserialize(message.payload());
                    if (packet instanceof HandshakeChallengePacket challenge)
                        HandshakeTestSupport.respond(socket, id, challenge);
                    else if (packet instanceof ConstructionSession welcome)
                        session = welcome;
                    else if (packet instanceof ConstructionResult result)
                        results.add(result);
                    else if (packet instanceof WorldSnapshotPacket snapshot)
                        world = snapshot;
                }
            }
        }

        private void edit(ConstructionRequest.Edit edit) {
            assertTrue(socket.send(id, PacketSerializer.serialize(new ConstructionRequest(session.generation(), ++sequence, edit))));
        }

        private int links(long component) {
            for (var entity : world.entities()) {
                if (entity.identity().id() == component)
                    return entity.component(ConstructionSnapshot.class).orElseThrow().links().size();
            }
            return -1;
        }
    }
}
