package com.angellight.spacegame.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

import com.angellight.spacegame.GameInitializer;
import com.angellight.spacegame.ID;
import com.angellight.spacegame.construction.ForceComponent;
import com.angellight.spacegame.network.ComponentControlPacket;
import com.angellight.spacegame.network.HandshakeTestSupport;
import com.angellight.spacegame.network.PacketSerializer;
import com.angellight.spacegame.network.transport.InProcessTransport;
import com.angellight.spacegame.network.transport.Transport;
import com.angellight.spacegame.network.transport.TransportOptions;
import com.angellight.spacegame.world.SimulationEnvironment;

class ComponentControlIntegrationTest {
    @Test
    void rejectsOtherPlayersControlsAndReleasesSignedThrottleOnDisconnect() throws Exception {
        var state = GameInitializer.createWorld(SimulationEnvironment.SOLAR_SYSTEM);
        try (InProcessTransport listener = InProcessTransport.listen(TransportOptions.DEFAULT); Transport first = listener.connect(); Transport second = listener.connect();
                ServerLoop server = ServerLoop.training(state, listener, 2, 30)) {
            long firstConnection = HandshakeTestSupport.connected(first);
            long secondConnection = HandshakeTestSupport.connected(second);
            server.update(0.01);
            HandshakeTestSupport.respond(first, firstConnection, HandshakeTestSupport.challenge(first));
            HandshakeTestSupport.respond(second, secondConnection, HandshakeTestSupport.challenge(second));
            server.update(0.01);
            ForceComponent[] forces = new ForceComponent[18];
            long structure = -1;
            int index = 0;
            for (var component : state.construction.getComponents()) {
                if (component instanceof ForceComponent force) forces[index++] = force;
                else if (structure < 0) structure = component.getID().getValue();
            }
            assertEquals(18, index);
            first.send(firstConnection, PacketSerializer.serialize(new ComponentControlPacket(forces[9].getID().getValue(), 1)));
            first.send(firstConnection, PacketSerializer.serialize(new ComponentControlPacket(structure, 1)));
            first.send(firstConnection, PacketSerializer.serialize(new ComponentControlPacket(forces[0].getID().getValue(), -1)));
            second.send(secondConnection, PacketSerializer.serialize(new ComponentControlPacket(forces[9].getID().getValue(), 0.5)));
            server.update(0.01);
            assertEquals(-1, forces[0].getThrottle());
            assertEquals(0.5, forces[9].getThrottle());
            second.close();
            server.update(0.01);
            assertEquals(0, forces[9].getThrottle());
            assertEquals(20, state.construction.componentCount());
            assertEquals(54, state.construction.connectionCount());
            assertEquals(forces[9], state.construction.getComponent(new ID(forces[9].getID().getValue())));
        }
        assertThrows(IllegalArgumentException.class, new Executable() {
            @Override public void execute() { new ComponentControlPacket(1, Double.NaN); }
        });
    }
}
