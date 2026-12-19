package com.angellight.spacegame.network;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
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
import com.angellight.spacegame.network.transport.InProcessTransport;
import com.angellight.spacegame.network.transport.Transport;
import com.angellight.spacegame.network.transport.TransportOptions;
import com.angellight.spacegame.server.ServerLoop;
import com.angellight.spacegame.snapshot.CelestialSnapshot;
import com.angellight.spacegame.snapshot.VisualSnapshot;
import com.angellight.spacegame.world.SimulationEnvironment;

class MultiplayerIntegrationTest {
    private static final MouseInput IDLE = new MouseInput(false, 0, 0, Set.of());

    @Test
    void twoAuthenticatedPlayersShareWorldPublicationsAndControlIndependentCameras() throws Exception {
        try (InProcessTransport listener = InProcessTransport.listen(TransportOptions.DEFAULT); Transport firstSocket = listener.connect(); Transport secondSocket = listener.connect()) {
            var state = GameInitializer.createWorld(SimulationEnvironment.SOLAR_SYSTEM);
            int worldBodyCount = state.physics.size();
            ServerLoop server = new ServerLoop(state, listener, 2, 30);
            ClientScene first = new ClientScene(firstSocket);
            ClientScene second = new ClientScene(secondSocket);
            first.loop.step(0.01, new KeyboardState(), IDLE);
            second.loop.step(0.01, new KeyboardState(), IDLE);
            server.update(0.01);
            first.loop.step(0.01, new KeyboardState(), IDLE);
            second.loop.step(0.01, new KeyboardState(), IDLE);
            server.update(0.01);
            first.loop.step(0.01, new KeyboardState(), IDLE);
            second.loop.step(0.01, new KeyboardState(), IDLE);

            assertTrue(first.loop.isReady());
            assertTrue(second.loop.isReady());
            assertEquals(worldBodyCount + 6, first.loop.getEntitySnapshots().size());
            assertEquals(first.loop.getLatestSnapshot().orElseThrow().context(), second.loop.getLatestSnapshot().orElseThrow().context());
            for (var entity : first.loop.getEntitySnapshots()) {
                assertTrue(entity.component(CelestialSnapshot.class).isPresent() || entity.component(VisualSnapshot.class).isPresent());
            }
            assertFalse(first.loop.getEntitySnapshots().get(0).identity().name().startsWith("SHIP"));

            ForceComponent[] thrusters = new ForceComponent[4];
            int count = 0;
            for (var component : state.construction.getComponents()) {
                if (component instanceof ForceComponent force) thrusters[count++] = force;
            }
            assertEquals(4, count);
            KeyboardState firstThrust = new KeyboardState();
            firstThrust.setDown(KeyboardKey.W, true);
            KeyboardState secondThrust = new KeyboardState();
            secondThrust.setDown(KeyboardKey.A, true);
            first.loop.step(0.01, firstThrust, IDLE);
            second.loop.step(0.01, secondThrust, IDLE);
            server.update(0.01);
            assertEquals(1, thrusters[0].getThrottle());
            assertEquals(1, thrusters[1].getThrottle());
            assertEquals(0, thrusters[2].getThrottle());
            assertEquals(1, thrusters[3].getThrottle());

            double secondX = second.camera.getX();
            double secondY = second.camera.getY();
            KeyboardState moveFirst = new KeyboardState();
            moveFirst.setDown(KeyboardKey.SPACE, true);
            moveFirst.setDown(KeyboardKey.RIGHT, true);
            first.loop.step(0.1, moveFirst, IDLE);
            assertNotEquals(secondX, first.camera.getX());
            assertNotEquals(secondY, first.camera.getY());
            assertEquals(secondX, second.camera.getX());
            assertEquals(secondY, second.camera.getY());

            firstSocket.close();
            server.update(0.01);
            assertEquals(0, thrusters[0].getThrottle());
            assertEquals(0, thrusters[1].getThrottle());
            assertEquals(1, thrusters[3].getThrottle());
            assertEquals(6, state.construction.componentCount());
        }
    }

    private static final class ClientScene {
        private final RenderableRegistry renderables = new RenderableRegistry();
        private final Camera camera = new Camera(renderables, new WorldScale(1));
        private final ClientLoop loop;

        private ClientScene(Transport transport) {
            loop = new ClientLoop(transport, renderables, camera, new UIRegistry());
        }
    }
}
