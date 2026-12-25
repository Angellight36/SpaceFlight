package com.angellight.spacegame.network;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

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
import com.angellight.spacegame.serialization.SaveStorage;
import com.angellight.spacegame.app.LocalSaves;
import com.angellight.spacegame.server.ServerLoop;
import com.angellight.spacegame.world.SimulationEnvironment;

class LocalSavesTest {
    @Test
    void savesConstructionAndLoadsCelestialWorldAtTickBoundary(@TempDir Path directory) throws IOException {
        SaveStorage storage = new SaveStorage(directory);
        var original = GameInitializer.createWorld(SimulationEnvironment.SINGLE_PLANET);
        storage.saveNew("world.save", original);
        double savedAt = original.getSimulationSeconds();
        try (InProcessTransport listener = InProcessTransport.listen(TransportOptions.DEFAULT); Transport connection = listener.connect()) {
            ServerLoop server = new ServerLoop(original, listener, 2);
            RenderableRegistry visuals = new RenderableRegistry();
            Camera camera = new Camera(visuals, new WorldScale(64));
            ClientLoop client = new ClientLoop(connection, visuals, camera, new UIRegistry());
            HandshakeTestSupport.authenticate(server, client, 0.125);
            assertTrue(client.isReady());
            assertEquals(original.physics.size(), client.getEntitySnapshots().size());
            LocalSaves saves = new LocalSaves(server, client, storage);

            var block = com.angellight.spacegame.construction.ComponentPreset.BLOCK.create(original.construction, original.universe.getID());
            block.setPosition(new com.angellight.spacegame.math.Vec3(1e6, 100, 0));
            original.construction.registerForPhysics(block);
            original.construction.registerForCollision(block);
            var saved = saves.save("construction.save", false);
            assertFalse(saved.isDone());
            server.update(0.125);
            saved.join();
            assertEquals(1, storage.load("construction.save").construction.componentCount());
            assertEquals(savedAt, storage.load("world.save").getSimulationSeconds());

            server.update(0.125);
            var beforeLoad = server.getState();
            var loaded = saves.load("world.save");
            assertFalse(loaded.isDone());
            server.update(0.125);
            loaded.join();
            assertNotSame(beforeLoad, server.getState());
            assertEquals(savedAt, server.getState().getSimulationSeconds());
            assertEquals(SimulationEnvironment.SINGLE_PLANET, server.getState().getEnvironment());

            server.update(0.01);
            client.step(0.01, new KeyboardState(), new MouseInput(false, 0, 0, Set.of()));
            assertTrue(client.isReady());
            assertEquals(server.getState().physics.size(), client.getEntitySnapshots().size());

            var pending = saves.save("pending.save", false);
            saves.close();
            assertTrue(pending.isCompletedExceptionally());
            assertTrue(saves.save("late.save", false).isCompletedExceptionally());
        }
    }
}
