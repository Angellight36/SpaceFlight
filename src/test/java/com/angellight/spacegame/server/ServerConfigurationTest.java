package com.angellight.spacegame.server;

import com.angellight.spacegame.network.PacketSerializer;
import com.angellight.spacegame.network.PongPacket;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;

class ServerConfigurationTest {
    @Test
    void gameplayDefaultAndExplicitSubdivisionOverridesAreValidated() {
        String previous = System.getProperty("spaceflight.physicsSubsteps");
        try {
            System.clearProperty("spaceflight.physicsSubsteps");
            assertEquals(ServerLoop.DEFAULT_PHYSICS_SUBSTEPS, ServerLoop.configuredPhysicsSubsteps());
            System.setProperty("spaceflight.physicsSubsteps", "1");
            assertEquals(1, ServerLoop.configuredPhysicsSubsteps());
            System.setProperty("spaceflight.physicsSubsteps", "1000");
            assertEquals(1000, ServerLoop.configuredPhysicsSubsteps());
            for (String invalid : new String[] {"0", "-1", "1.5", "unlimited"}) {
                System.setProperty("spaceflight.physicsSubsteps", invalid);
                assertThrows(IllegalArgumentException.class, ServerLoop::configuredPhysicsSubsteps);
            }
        } finally {
            if (previous == null) {
                System.clearProperty("spaceflight.physicsSubsteps");
            }
            else {
                System.setProperty("spaceflight.physicsSubsteps", previous);
            }
        }
    }

    @Test
    void diagnosticRoundTripReportsConfigurationEvenBeforeTheFirstRateWindow() {
        ServerTelemetryMeter meter = new ServerTelemetryMeter();
        meter.configure(10);
        try (var transport = com.angellight.spacegame.network.transport.InProcessTransport.listen(com.angellight.spacegame.network.transport.TransportOptions.DEFAULT)) {
            PongPacket pong = new PongPacket(1, meter.latest(), transport.statistics(), 0, null);
            PongPacket restored = (PongPacket) PacketSerializer.deserialize(PacketSerializer.serialize(pong));
            assertEquals(10, restored.telemetry().configuredSubsteps());
            assertEquals(0, restored.telemetry().substepsPerSecond());
        }
    }
}
