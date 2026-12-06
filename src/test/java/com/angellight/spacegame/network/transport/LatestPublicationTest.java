package com.angellight.spacegame.network.transport;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

/** Covers the replaceable lane independently of the window, socket timing, and game loop. */
class LatestPublicationTest {
    @Test
    void socketWriterKeepsClaimedBytesAndReliableOrderWhileReplacingPendingSnapshots() throws Exception {
        TcpOutbox queue = new TcpOutbox(2);
        assertFalse(queue.offerLatest(bytes(1), 100));
        TcpOutbox.Frame inFlight = queue.take();
        assertEquals(1, inFlight.payload()[0]);
        assertTrue(queue.offer(bytes(5), 120));
        assertFalse(queue.offerLatest(bytes(2), 130));
        assertTrue(queue.offerLatest(bytes(3), 140));
        assertTrue(queue.offer(bytes(6), 150));
        assertFalse(queue.offer(bytes(7), 160));
        assertEquals(3, queue.peak());
        assertEquals(1, inFlight.payload()[0]);
        assertEquals(5, queue.take().payload()[0]);
        assertEquals(6, queue.take().payload()[0]);
        var snapshot = queue.take();
        assertTrue(snapshot.snapshot());
        assertEquals(3, snapshot.payload()[0]);
        assertEquals(140, snapshot.enqueuedNanos());
        assertEquals(0, queue.depth());
        queue.close();
        assertNull(queue.take());
    }

    @Test
    void localSlowPeerKeepsOnePublicationWhileFastPeerRemainsIndependent() {
        try (var server = InProcessTransport.listen(TransportOptions.DEFAULT);
                var fast = server.connect();
                var slow = server.connect()) {
            long first = assertInstanceOf(TransportEvent.Connected.class, server.pollEvent()).connectionId();
            long second = assertInstanceOf(TransportEvent.Connected.class, server.pollEvent()).connectionId();
            fast.pollEvent();
            slow.pollEvent();

            server.publishLatest(List.of(first, second), "old");
            assertEquals("old", message(fast));
            assertTrue(server.send(second, "assignment"));
            server.publishLatest(List.of(first, second), "new");
            assertEquals("new", message(fast));
            assertEquals("assignment", message(slow));
            assertEquals("new", message(slow));
            assertEquals(1, server.statistics().snapshotsSuperseded());
            assertNull(slow.pollEvent());
        }
    }

    private static byte[] bytes(int value) { return new byte[] {(byte) value}; }

    private static String message(Transport transport) {
        return assertInstanceOf(TransportEvent.Message.class, transport.pollEvent()).payload();
    }
}
