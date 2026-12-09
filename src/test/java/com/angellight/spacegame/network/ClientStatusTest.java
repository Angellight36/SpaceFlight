package com.angellight.spacegame.network;

import static org.junit.jupiter.api.Assertions.*;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

class ClientStatusTest {
    @Test
    void missingPublicationsAreVisibleEvenWhileLocalPresentationCanStillUpdate() {
        AtomicLong clock = new AtomicLong();
        ClientStatus status = new ClientStatus(clock::get);
        status.awaitingHandshake();
        assertTrue(status.message().contains("Verifying"));
        status.awaitingWorld();
        assertTrue(status.message().contains("authoritative world"));
        status.published();
        assertEquals("", status.message());
        clock.set(3_000_000_000L);
        assertTrue(status.message().contains("No authoritative update"));
        status.published();
        assertEquals("", status.message(), "Normal and paused publications both clear the warning");
        status.disconnected("peer closed", false);
        assertTrue(status.message().contains("protocol verification"));
        assertTrue(status.message().contains("peer closed"));
        status.disconnected("peer closed", true);
        assertTrue(status.message().contains("Restart the client to reconnect"));
    }
}
