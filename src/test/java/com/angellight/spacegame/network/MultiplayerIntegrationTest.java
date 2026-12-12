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
import com.angellight.spacegame.network.transport.InProcessTransport;
import com.angellight.spacegame.network.transport.Transport;
import com.angellight.spacegame.network.transport.TransportOptions;
import com.angellight.spacegame.server.ServerLoop;
import com.angellight.spacegame.snapshot.CelestialSnapshot;
import com.angellight.spacegame.world.SimulationEnvironment;

class MultiplayerIntegrationTest {
    private static final MouseInput IDLE = new MouseInput(false, 0, 0, Set.of());

    @Test
    void twoAuthenticatedObserversShareCelestialPublicationsAndControlIndependentCameras() throws Exception {
        try (InProcessTransport listener = InProcessTransport.listen(TransportOptions.DEFAULT); Transport firstSocket = listener.connect(); Transport secondSocket = listener.connect()) {
            var state = GameInitializer.createWorld(SimulationEnvironment.SOLAR_SYSTEM);
            int worldBodyCount = state.physics.bodies.size();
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
            assertEquals(worldBodyCount, first.loop.getEntitySnapshots().size());
            assertEquals(first.loop.getLatestSnapshot().orElseThrow().context(), second.loop.getLatestSnapshot().orElseThrow().context());
            for (var entity : first.loop.getEntitySnapshots()) {
                assertTrue(entity.component(CelestialSnapshot.class).isPresent());
            }
            assertFalse(first.loop.getEntitySnapshots().get(0).identity().name().startsWith("SHIP"));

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
