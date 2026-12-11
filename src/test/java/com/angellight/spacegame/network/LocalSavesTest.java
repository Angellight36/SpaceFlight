package com.angellight.spacegame.network;

import com.angellight.spacegame.server.LocalSaves;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.angellight.engine.input.KeyboardState;
import com.angellight.engine.input.MouseButton;
import com.angellight.engine.input.MouseInput;
import com.angellight.engine.render.transform.WorldScale;
import com.angellight.spacegame.client.ClientLoop;
import com.angellight.spacegame.server.ServerLoop;
import com.angellight.spacegame.GameInitializer;
import com.angellight.spacegame.client.camera.Camera;
import com.angellight.spacegame.physics.PhysicalBody;
import com.angellight.spacegame.network.transport.InProcessTransport;
import com.angellight.spacegame.network.transport.Transport;
import com.angellight.spacegame.network.transport.TransportOptions;
import com.angellight.spacegame.client.render.RenderableRegistry;
import com.angellight.spacegame.serialization.SaveStorage;
import com.angellight.spacegame.client.ui.UIRegistry;
import com.angellight.spacegame.world.SimulationEnvironment;

class LocalSavesTest {
    @Test
    void anUnsendableReplacementLeavesTheLocalWorldAndAssignmentIntact(@TempDir Path directory) throws IOException {
        SaveStorage storage = new SaveStorage(directory);
        var oversized = GameInitializer.create(SimulationEnvironment.EMPTY_SPACE);
        for (int index = 0; index < 16; index++) oversized.physics.bodies.add(new PhysicalBody(oversized.identification, 1));
        storage.saveNew("large.save", oversized);
        try (InProcessTransport listener = InProcessTransport.listen(new TransportOptions(8192, false));
                Transport connection = listener.connect()) {
            var original = GameInitializer.createWorld(SimulationEnvironment.EMPTY_SPACE);
            ServerLoop server = new ServerLoop(original, listener, 2);
            RenderableRegistry visuals = new RenderableRegistry();
            Camera camera = new Camera(visuals, new WorldScale(64));
            ClientLoop client = new ClientLoop(connection, visuals, camera, new UIRegistry());
            try (LocalSaves saves = new LocalSaves(server, client, storage)) {
                HandshakeTestSupport.authenticate(server, client, 0.125);
                var followed = camera.getFollowTarget();
                var load = saves.load("large.save");
                server.update(0.125);
                assertTrue(load.isCompletedExceptionally());
                step(client, 300);
                assertSame(original, server.getState());
                assertSame(followed, camera.getFollowTarget());
                assertEquals(1, client.getEntitySnapshots().size());
            }
        }
    }

    @Test
    void reloadDropsQueuedThrustAndHeldDragEvenWhenAssignmentIdsMatch(@TempDir Path directory) throws IOException {
        SaveStorage storage = new SaveStorage(directory);
        try (InProcessTransport listener = InProcessTransport.listen(TransportOptions.DEFAULT);
                Transport connection = listener.connect()) {
            ServerLoop server = new ServerLoop(GameInitializer.createWorld(SimulationEnvironment.EMPTY_SPACE), listener, 2);
            RenderableRegistry visuals = new RenderableRegistry();
            Camera camera = new Camera(visuals, new WorldScale(64));
            ClientLoop client = new ClientLoop(connection, visuals, camera, new UIRegistry());
            try (LocalSaves saves = new LocalSaves(server, client, storage)) {
                HandshakeTestSupport.authenticate(server, client, 0.125);
                PlayerAssignmentPacket original = client.getAssignment().orElseThrow();
                var saved = saves.save("initial.save", false);
                assertFalse(saved.isDone());
                server.update(0.125);
                saved.join();

                step(client, 300, MouseButton.PRIMARY);
                step(client, 500, MouseButton.PRIMARY);
                server.update(0.125);
                assertTrue(server.getState().getFirstPlayer().spacecraft().physicalBody.getVelocity().x > 0);
                step(client, 400, MouseButton.PRIMARY);
                var load = saves.load("initial.save");
                assertFalse(load.isDone());
                step(client, 450, MouseButton.PRIMARY);
                server.update(0.125);
                load.join();
                assertEquals(0.125, server.getState().getSimulationSeconds());
                assertEquals(0, server.getState().getFirstPlayer().spacecraft().physicalBody.getVelocity().x);

                step(client, 500, MouseButton.PRIMARY);
                assertEquals(original, client.getAssignment().orElseThrow());
                assertEquals(original.spacecraftId(), client.getInspection().get().identity().id());
                server.update(0.125);
                assertEquals(0, server.getState().getFirstPlayer().spacecraft().physicalBody.getVelocity().x);
                step(client, 500);
                step(client, 300, MouseButton.PRIMARY);
                step(client, 500, MouseButton.PRIMARY);
                server.update(0.125);
                assertTrue(server.getState().getFirstPlayer().spacecraft().physicalBody.getVelocity().x > 0);
            }
        }
    }

    @Test
    void playerlessSaveGetsOneLocalPlayerAndShutdownRejectsOutstandingRequests(@TempDir Path directory) throws IOException {
        SaveStorage storage = new SaveStorage(directory);
        storage.saveNew("world.save", GameInitializer.createWorld(SimulationEnvironment.EMPTY_SPACE));
        try (InProcessTransport listener = InProcessTransport.listen(TransportOptions.DEFAULT);
                Transport connection = listener.connect()) {
            ServerLoop server = new ServerLoop(GameInitializer.createWorld(SimulationEnvironment.EMPTY_SPACE), listener, 2);
            RenderableRegistry visuals = new RenderableRegistry();
            Camera camera = new Camera(visuals, new WorldScale(64));
            ClientLoop client = new ClientLoop(connection, visuals, camera, new UIRegistry());
            LocalSaves saves = new LocalSaves(server, client, storage);
            try (saves) {
                HandshakeTestSupport.authenticate(server, client, 0.125);
                for (int i = 0; i < 2; i++) {
                    var load = saves.load("world.save");
                    server.update(0.125);
                    load.join();
                    step(client, 300);
                    assertEquals(1, server.getState().physics.bodies.size());
                    assertEquals(1, client.getEntitySnapshots().size());
                }
                var pending = saves.save("pending.save", false);
                saves.close();
                assertTrue(pending.isCompletedExceptionally());
                assertTrue(saves.save("late.save", false).isCompletedExceptionally());
            }
        }
    }

    private static void step(ClientLoop client, int screenX, MouseButton... buttons) {
        client.step(0.125, new KeyboardState(), new MouseInput(true, 0, 0, screenX, 300, Set.of(buttons)));
    }
}
