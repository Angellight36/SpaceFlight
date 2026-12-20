package com.angellight.spacegame.network;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.InetSocketAddress;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;

import com.angellight.engine.input.KeyboardKey;
import com.angellight.engine.input.KeyboardState;
import com.angellight.engine.input.MouseInput;
import com.angellight.engine.render.transform.WorldScale;
import com.angellight.spacegame.GameInitializer;
import com.angellight.spacegame.client.ClientLoop;
import com.angellight.spacegame.client.camera.Camera;
import com.angellight.spacegame.client.render.RenderableRegistry;
import com.angellight.spacegame.client.ui.UIRegistry;
import com.angellight.spacegame.construction.ForceComponent;
import com.angellight.spacegame.network.transport.TcpTransport;
import com.angellight.spacegame.network.transport.Transport;
import com.angellight.spacegame.network.transport.TransportOptions;
import com.angellight.spacegame.server.ServerLoop;
import com.angellight.spacegame.world.SimulationEnvironment;

class TcpComponentControlTest {
    private static final MouseInput IDLE = new MouseInput(false, 0, 0, Set.of());

    @Test
    void twoTcpClientsControlSeparateConstructions() throws Exception {
        var state = GameInitializer.createWorld(SimulationEnvironment.SINGLE_PLANET);
        try (TcpTransport listener = TcpTransport.listen(new InetSocketAddress("127.0.0.1", 0), TransportOptions.DEFAULT);
                Transport first = TcpTransport.connect(listener.localAddress(), TransportOptions.DEFAULT);
                Transport second = TcpTransport.connect(listener.localAddress(), TransportOptions.DEFAULT);
                ServerLoop server = new ServerLoop(state, listener, 1, 100)) {
            ClientLoop firstLoop = client(first);
            ClientLoop secondLoop = client(second);
            KeyboardState firstKeys = new KeyboardState();
            KeyboardState secondKeys = new KeyboardState();
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while ((!firstLoop.isReady() || !secondLoop.isReady()) && System.nanoTime() < deadline) {
                pump(server, firstLoop, secondLoop, firstKeys, secondKeys);
            }
            assertTrue(firstLoop.isReady() && secondLoop.isReady());
            ForceComponent[] forces = new ForceComponent[4];
            int count = 0;
            for (var component : state.construction.getComponents()) {
                if (component instanceof ForceComponent force) forces[count++] = force;
            }
            assertEquals(4, count);
            firstKeys.setDown(KeyboardKey.W, true);
            deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (active(forces) != 2 && System.nanoTime() < deadline) {
                pump(server, firstLoop, secondLoop, firstKeys, secondKeys);
            }
            assertEquals(2, active(forces));
            boolean[] firstAssignment = new boolean[4];
            for (int index = 0; index < forces.length; index++) firstAssignment[index] = forces[index].getThrottle() > 0;
            firstKeys.setDown(KeyboardKey.W, false);
            secondKeys.setDown(KeyboardKey.W, true);
            deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (!reversed(forces, firstAssignment) && System.nanoTime() < deadline) {
                pump(server, firstLoop, secondLoop, firstKeys, secondKeys);
            }
            assertTrue(reversed(forces, firstAssignment));
        }
    }

    private static boolean reversed(ForceComponent[] forces, boolean[] first) {
        for (int index = 0; index < forces.length; index++) {
            if ((forces[index].getThrottle() > 0) == first[index]) return false;
        }
        return true;
    }

    private static int active(ForceComponent[] forces) {
        int count = 0;
        for (ForceComponent force : forces) if (force.getThrottle() > 0) count++;
        return count;
    }

    private static ClientLoop client(Transport transport) {
        RenderableRegistry visuals = new RenderableRegistry();
        return new ClientLoop(transport, visuals, new Camera(visuals, new WorldScale(1)), new UIRegistry());
    }

    private static void pump(ServerLoop server, ClientLoop first, ClientLoop second, KeyboardState firstKeys, KeyboardState secondKeys) throws InterruptedException {
        server.update(0.001);
        first.step(0.001, firstKeys, IDLE);
        second.step(0.001, secondKeys, IDLE);
        Thread.sleep(2);
    }
}
