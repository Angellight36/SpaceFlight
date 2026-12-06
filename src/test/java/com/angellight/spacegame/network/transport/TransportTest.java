package com.angellight.spacegame.network.transport;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

class TransportTest {
    private static final InetSocketAddress LOOPBACK = new InetSocketAddress(InetAddress.getLoopbackAddress(), 0);

    @Test
    void tcpDeliversTargetedAndBroadcastMessagesAcrossPersistentConnections() throws Exception {
        try (TcpTransport server = TcpTransport.listen(LOOPBACK, TransportOptions.DEFAULT);
                Transport first = TcpTransport.connect(server.localAddress(), TransportOptions.DEFAULT);
                Transport second = TcpTransport.connect(server.localAddress(), TransportOptions.DEFAULT)) {
            verifyExchange(server, first, second);
        }
    }

    @Test
    void inProcessEndpointsUseTheSamePublicContract() throws Exception {
        try (InProcessTransport server = InProcessTransport.listen(TransportOptions.DEFAULT);
                Transport first = server.connect(); Transport second = server.connect()) {
            verifyExchange(server, first, second);
        }
    }

    @Test
    void concurrentSendersDeliverEachClientsMessagesInOrder() throws Exception {
        try (TcpTransport server = TcpTransport.listen(LOOPBACK, TransportOptions.DEFAULT);
                Transport first = TcpTransport.connect(server.localAddress(), TransportOptions.DEFAULT);
                Transport second = TcpTransport.connect(server.localAddress(), TransportOptions.DEFAULT)) {
            connected(server);
            connected(server);
            long firstId = connected(first);
            long secondId = connected(second);
            var workers = Executors.newFixedThreadPool(3);
            try {
                var one = workers.submit(new Sender(first, firstId, "first"));
                var two = workers.submit(new Sender(second, secondId, "second"));
                var three = workers.submit(new Sender(first, firstId, "concurrent"));
                Map<String, Integer> next = new HashMap<>();
                Map<String, Long> senders = new HashMap<>();
                for (int i = 0; i < 150; i++) {
                    TransportEvent.Message message = event(server, TransportEvent.Message.class);
                    String[] parts = message.payload().split(" ");
                    int index = next.getOrDefault(parts[0], 0);
                    assertEquals(index, Integer.parseInt(parts[1]));
                    next.put(parts[0], index + 1);
                    senders.putIfAbsent(parts[0], message.connectionId());
                    assertEquals(senders.get(parts[0]).longValue(), message.connectionId());
                }
                one.get(5, TimeUnit.SECONDS);
                two.get(5, TimeUnit.SECONDS);
                three.get(5, TimeUnit.SECONDS);
                assertEquals(Map.of("first", 50, "second", 50, "concurrent", 50), next);
                assertEquals(senders.get("first"), senders.get("concurrent"));
                assertNotEquals(senders.get("first"), senders.get("second"));
            } finally {
                workers.shutdownNow();
            }
        }
    }

    @Test
    void malformedPeerIsDisconnectedAndTheListenerAcceptsMorePeers() throws Exception {
        try (TcpTransport server = TcpTransport.listen(LOOPBACK, new TransportOptions(8, false));
                Socket raw = new Socket()) {
            raw.connect(server.localAddress());
            long badId = connected(server);
            raw.getOutputStream().write("<packet>123456789".getBytes(StandardCharsets.US_ASCII));
            var disconnected = event(server, TransportEvent.Disconnected.class);
            assertEquals(badId, disconnected.connectionId());
            assertTrue(disconnected.reason().contains("Malformed frame"));
            raw.setSoTimeout(5000);
            assertEquals(-1, raw.getInputStream().read());

            try (Transport client = TcpTransport.connect(server.localAddress(), TransportOptions.DEFAULT)) {
                long id = connected(server);
                assertNotEquals(id, badId);
                assertTrue(client.send(connected(client), "valid"));
                assertMessage(server, id, "valid");
            }
        }
    }

    @Test
    void tcpShutdownClosesActivePeersAndStopsAccepting() throws Exception {
        try (TcpTransport server = TcpTransport.listen(LOOPBACK, TransportOptions.DEFAULT);
                Transport client = TcpTransport.connect(server.localAddress(), TransportOptions.DEFAULT)) {
            long serverId = connected(server);
            long clientId = connected(client);
            server.close();
            server.close();
            assertEquals(serverId, event(server, TransportEvent.Disconnected.class).connectionId());
            assertEquals(clientId, event(client, TransportEvent.Disconnected.class).connectionId());
            assertFalse(server.send(serverId, "closed"));
            assertEquals(0, server.broadcast("closed"));
            assertThrows(IOException.class, new Connect(server.localAddress()));
        }
    }

    private static void verifyExchange(Transport server, Transport first, Transport second) throws InterruptedException {
        long firstPeer = connected(first);
        long secondPeer = connected(second);
        // Identify the peers by what they send, regardless of accept order.
        long a = connected(server);
        long b = connected(server);
        assertNotEquals(a, b);
        assertTrue(first.send(firstPeer, "first"));
        assertTrue(second.send(secondPeer, "second"));
        TransportEvent.Message one = event(server, TransportEvent.Message.class);
        TransportEvent.Message two = event(server, TransportEvent.Message.class);
        long firstId = one.payload().equals("first") ? one.connectionId() : two.connectionId();
        long secondId = one.payload().equals("second") ? one.connectionId() : two.connectionId();
        assertNotEquals(firstId, secondId);

        assertTrue(server.send(firstId, "target"));
        assertEquals(2, server.broadcast("all 💫"));
        assertMessage(first, firstPeer, "target");
        assertMessage(first, firstPeer, "all 💫");
        assertMessage(second, secondPeer, "all 💫");

        first.close();
        assertEquals(firstId, event(server, TransportEvent.Disconnected.class).connectionId());
        assertEquals(firstPeer, event(first, TransportEvent.Disconnected.class).connectionId());
        assertFalse(server.send(firstId, "offline"));
        assertTrue(server.disconnect(secondId));
        assertEquals(secondId, event(server, TransportEvent.Disconnected.class).connectionId());
        assertEquals(secondPeer, event(second, TransportEvent.Disconnected.class).connectionId());
    }

    private static void assertMessage(Transport transport, long peer, String payload) throws InterruptedException {
        var message = event(transport, TransportEvent.Message.class);
        assertEquals(peer, message.connectionId());
        assertEquals(payload, message.payload());
        assertEquals(payload.getBytes(StandardCharsets.UTF_8).length, message.payloadBytes());
        assertTrue(System.nanoTime() - message.receivedNanos() >= 0);
        assertTrue(transport.statistics().receivedBytes() >= message.payloadBytes() + 17);
    }

    private static long connected(Transport transport) throws InterruptedException {
        return event(transport, TransportEvent.Connected.class).connectionId();
    }

    private static <T extends TransportEvent> T event(Transport transport, Class<T> type) throws InterruptedException {
        return assertInstanceOf(type, transport.pollEvent(5, TimeUnit.SECONDS));
    }

    private record Sender(Transport transport, long id, String label) implements Runnable {
        @Override
        public void run() {
            for (int i = 0; i < 50; i++) assertTrue(transport.send(id, label + " " + i));
        }
    }

    private record Connect(InetSocketAddress address) implements Executable {
        @Override
        public void execute() throws IOException {
            TcpTransport.connect(address, TransportOptions.DEFAULT).close();
        }
    }
}
