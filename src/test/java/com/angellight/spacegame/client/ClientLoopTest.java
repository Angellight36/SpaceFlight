package com.angellight.spacegame.client;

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
import com.angellight.spacegame.client.camera.Camera;
import com.angellight.spacegame.client.render.BodyRenderable;
import com.angellight.spacegame.client.render.GeometryRenderable;
import com.angellight.spacegame.client.render.RenderableRegistry;
import com.angellight.spacegame.client.ui.UIRegistry;
import com.angellight.spacegame.network.transport.InProcessTransport;
import com.angellight.spacegame.network.transport.Transport;
import com.angellight.spacegame.network.transport.TransportOptions;
import com.angellight.spacegame.server.ServerLoop;
import com.angellight.spacegame.snapshot.CelestialSnapshot;
import com.angellight.spacegame.snapshot.VisualSnapshot;
import com.angellight.spacegame.world.SimulationEnvironment;

class ClientLoopTest {
    private static final MouseInput IDLE = new MouseInput(false, 0, 0, Set.of());

    @Test
    void authenticatedObserverBecomesReadyOnWorldSnapshotAndCanPanAndRequestTime() throws Exception {
        try (InProcessTransport listener = InProcessTransport.listen(TransportOptions.DEFAULT); Transport client = listener.connect()) {
            var state = GameInitializer.createWorld(SimulationEnvironment.SINGLE_PLANET);
            int celestialBodyCount = state.physics.size();
            ServerLoop server = new ServerLoop(state, listener, 2, 30);
            RenderableRegistry renderables = new RenderableRegistry();
            Camera camera = new Camera(renderables, new WorldScale(1));
            ClientLoop loop = new ClientLoop(client, renderables, camera, new UIRegistry());

            server.update(0.01);
            loop.step(0.01, new KeyboardState(), IDLE);
            assertFalse(loop.isReady());
            assertTrue(loop.getConnectionStatus().contains("Waiting for authoritative world"));

            server.update(0.01);
            loop.step(0.01, new KeyboardState(), IDLE);
            assertTrue(loop.isReady());
            assertEquals(celestialBodyCount + 3, loop.getLatestSnapshot().orElseThrow().entities().size());
            assertEquals(celestialBodyCount + 3, state.physics.size());
            for (var entity : loop.getEntitySnapshots()) {
                assertTrue(entity.component(CelestialSnapshot.class).isPresent() || entity.component(VisualSnapshot.class).isPresent());
            }
            var visual = renderables.iterator();
            int visualCount = 0;
            while (visual.hasNext()) {
                var next = visual.next();
                assertTrue(next instanceof BodyRenderable || next instanceof GeometryRenderable);
                visualCount++;
            }
            assertEquals(celestialBodyCount + 3, visualCount);
            assertTrue(camera.getFollowTarget() instanceof GeometryRenderable);

            double initialX = camera.getX();
            double initialY = camera.getY();
            KeyboardState movement = new KeyboardState();
            movement.setDown(KeyboardKey.SPACE, true);
            movement.setDown(KeyboardKey.RIGHT, true);
            movement.setDown(KeyboardKey.UP, true);
            loop.step(0.1, movement, IDLE);
            assertNotEquals(initialX, camera.getX());
            assertNotEquals(initialY, camera.getY());

            KeyboardState accelerate = new KeyboardState();
            accelerate.setDown(KeyboardKey.OPEN_BRACKET, true);
            loop.step(0.01, accelerate, IDLE);
            assertEquals(2, loop.getRequestedAcceleration());
            double beforeAcceleration = state.getSimulationSeconds();
            server.update(0.05);
            assertEquals(beforeAcceleration + 0.1, state.getSimulationSeconds(), 1e-12);
        }
    }
}
