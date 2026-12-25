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
import com.angellight.spacegame.GameState;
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
                ServerLoop server = ServerLoop.training(state, listener, 1, 100)) {
            ClientLoop firstLoop = client(first);
            ClientLoop secondLoop = client(second);
            KeyboardState firstKeys = new KeyboardState();
            KeyboardState secondKeys = new KeyboardState();
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while ((!firstLoop.isReady() || !secondLoop.isReady()) && System.nanoTime() < deadline) {
                pump(server, firstLoop, secondLoop, firstKeys, secondKeys);
            }
            assertTrue(firstLoop.isReady() && secondLoop.isReady());
            long firstShip = firstLoop.getInspection().getObservedId();
            long secondShip = secondLoop.getInspection().getObservedId();
            assertTrue(firstShip != secondShip);
            ForceComponent firstThruster = forwardThruster(state, firstShip);
            ForceComponent secondThruster = forwardThruster(state, secondShip);
            firstKeys.setDown(KeyboardKey.W, true);
            deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (firstThruster.getThrottle() != 1 && System.nanoTime() < deadline) {
                pump(server, firstLoop, secondLoop, firstKeys, secondKeys);
            }
            assertEquals(1, firstThruster.getThrottle());
            assertEquals(0, secondThruster.getThrottle());
            firstKeys.setDown(KeyboardKey.W, false);
            secondKeys.setDown(KeyboardKey.W, true);
            deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while ((firstThruster.getThrottle() != 0 || secondThruster.getThrottle() != 1) && System.nanoTime() < deadline) {
                pump(server, firstLoop, secondLoop, firstKeys, secondKeys);
            }
            assertEquals(0, firstThruster.getThrottle());
            assertEquals(1, secondThruster.getThrottle());
        }
    }

    private static ForceComponent forwardThruster(GameState state, long ship) {
        for (var component : state.construction.getComponents()) {
            if (component instanceof ForceComponent force && force.getParentID().getValue() == ship && force.getDirection().y == 1) return force;
        }
        throw new AssertionError("No forward thruster for ship " + ship);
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
