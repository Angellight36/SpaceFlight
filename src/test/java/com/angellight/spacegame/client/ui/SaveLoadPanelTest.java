package com.angellight.spacegame.client.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.angellight.engine.input.KeyboardState;
import com.angellight.engine.input.MouseButton;
import com.angellight.engine.input.MouseInput;
import com.angellight.spacegame.GameInitializer;
import com.angellight.spacegame.GameSimulation;
import com.angellight.spacegame.GameState;
import com.angellight.engine.render.transform.WorldScale;
import com.angellight.spacegame.client.camera.Camera;
import com.angellight.spacegame.client.ClientLoop;
import com.angellight.spacegame.network.HandshakeTestSupport;
import com.angellight.spacegame.server.LocalSaves;
import com.angellight.spacegame.server.ServerLoop;
import com.angellight.spacegame.network.transport.InProcessTransport;
import com.angellight.spacegame.network.transport.TransportOptions;
import com.angellight.spacegame.client.render.Frame;
import com.angellight.spacegame.client.render.RenderableRegistry;
import com.angellight.spacegame.serialization.SaveStorage;
import com.angellight.spacegame.serialization.SerializationBuffer;
import com.angellight.spacegame.world.SimulationEnvironment;

class SaveLoadPanelTest {
    private static final double TICK_SECONDS = 0.125;
    private static final int SUBSTEPS = 8;

    @Test
    void capturesAtTheTickBoundaryAndReportsLoadAfterCommit(@TempDir Path directory) throws IOException {
        SaveStorage storage = new SaveStorage(directory);
        Desktop desktop = new Desktop(storage);
        String initial = serialized(desktop.server.getState());
        desktop.click(470, 110);
        String filename = storage.listSaves().get(0);
        assertTrue(filename.matches("flight-[0-9]{8}-[0-9]{6}-[0-9]{3}Z-[0-9a-f]{8}\\.save"));
        assertEquals(initial, serialized(storage.load(filename)));
        assertEquals("Saved " + filename, desktop.panel.getStatus());

        for (int i = 0; i < 2; i++) {
            GameState before = desktop.server.getState();
            desktop.step(550, 110, 0, MouseButton.PRIMARY);
            desktop.paint();
            assertSame(before, desktop.server.getState());
            assertEquals("Loading " + filename, desktop.panel.getStatus());

            desktop.advanceServer();
            desktop.step(550, 110, 0);
            desktop.paint();
            assertNotSame(before, desktop.server.getState());
            assertEquals("Loaded " + filename, desktop.panel.getStatus());
            assertEquals(initial, serialized(desktop.server.getState()));
            assertEquals(1, desktop.loop.getEntitySnapshots().size());
            assertEquals(desktop.loop.getAssignment().orElseThrow().spacecraftId(), desktop.loop.getInspection().get().identity().id());

            GameState expected = storage.load(filename);
            new GameSimulation(expected).advance(TICK_SECONDS, SUBSTEPS, Map.of());
            desktop.advanceServer();
            assertEquals(serialized(expected), serialized(desktop.server.getState()));
        }
    }

    @Test
    void overwritesOnlyAfterExplicitConfirmation(@TempDir Path directory) throws IOException {
        SaveStorage storage = new SaveStorage(directory);
        Desktop desktop = new Desktop(storage);
        desktop.click(470, 110);
        String filename = storage.listSaves().get(0);
        String initial = serialized(storage.load(filename));

        desktop.click(630, 110);
        assertEquals("Click Confirm to overwrite " + filename, desktop.panel.getStatus());
        assertEquals(initial, serialized(storage.load(filename)));
        desktop.click(710, 110);
        desktop.click(630, 110);
        assertEquals(initial, serialized(storage.load(filename)));

        String expected = serialized(desktop.server.getState());
        desktop.click(630, 110);
        assertEquals("Saved " + filename, desktop.panel.getStatus());
        assertEquals(expected, serialized(storage.load(filename)));
        assertEquals(1, storage.listSaves().size());
    }

    @Test
    void invalidAndIncompatibleSavesLeaveTheGameRunningAndAllowRetry(@TempDir Path directory) throws IOException {
        SaveStorage storage = new SaveStorage(directory);
        Files.writeString(directory.resolve("bad.save"), "invalid");
        GameState incompatible = GameInitializer.create(SimulationEnvironment.EMPTY_SPACE);
        incompatible.physics.bodies.remove(incompatible.getFirstPlayer().spacecraft().physicalBody);
        storage.save("empty.save", incompatible);
        storage.save("valid.save", GameInitializer.create(SimulationEnvironment.SINGLE_PLANET));
        Desktop desktop = new Desktop(storage);
        GameState original = desktop.server.getState();

        desktop.selectRow(0);
        desktop.click(550, 110);
        assertTrue(desktop.panel.getStatus().startsWith("Could not load bad.save."));
        assertSame(original, desktop.server.getState());
        desktop.selectRow(1);
        desktop.click(550, 110);
        assertTrue(desktop.panel.getStatus().contains("missing from the physics registry"));
        assertSame(original, desktop.server.getState());
        assertTrue(original.getSimulationSeconds() > 0);

        desktop.selectRow(2);
        desktop.click(550, 110);
        assertEquals("Loaded valid.save", desktop.panel.getStatus());
        assertEquals(SimulationEnvironment.SINGLE_PLANET, desktop.server.getState().getEnvironment());
    }

    @Test
    void recoversWhenTheSaveDirectoryBecomesAvailable(@TempDir Path root) throws IOException {
        Path directory = Files.writeString(root.resolve("saves"), "blocked");
        SaveStorage storage = new SaveStorage(directory);
        Desktop desktop = new Desktop(storage);
        GameState original = desktop.server.getState();
        desktop.click(470, 110);
        assertTrue(desktop.panel.getStatus().startsWith("Could not save"));
        assertSame(original, desktop.server.getState());
        assertEquals("blocked", Files.readString(directory));

        Files.delete(directory);
        desktop.click(470, 110);
        assertEquals(1, storage.listSaves().size());
        assertEquals("Saved " + storage.listSaves().get(0), desktop.panel.getStatus());
    }

    @Test
    void scrollableListConsumesWheelAndPanelOwnsDrag(@TempDir Path directory) throws IOException {
        SaveStorage storage = new SaveStorage(directory);
        GameState state = GameInitializer.create(SimulationEnvironment.EMPTY_SPACE);
        for (int i = 10; i < 24; i++) storage.save("flight-" + i + ".save", state);
        Desktop desktop = new Desktop(storage);
        double originalScale = desktop.camera.getWorldScale().getPixelsPerWorldUnit();

        desktop.click(470, 82);
        desktop.step(470, 109, 3);
        desktop.click(470, 109);
        assertEquals("Selected flight-13.save", desktop.panel.getStatus());
        assertEquals(originalScale, desktop.camera.getWorldScale().getPixelsPerWorldUnit());
        desktop.step(470, 24, 0, MouseButton.SECONDARY);
        desktop.step(100, 300, 0, MouseButton.SECONDARY);
        desktop.advanceServer();
        assertEquals(0, desktop.server.getState().getFirstPlayer().spacecraft().physicalBody.getVelocity().x);
        assertEquals(0, desktop.server.getState().getFirstPlayer().spacecraft().physicalBody.getVelocity().y);
    }

    private static String serialized(GameState state) {
        SerializationBuffer data = new SerializationBuffer();
        data.put("GameState", state);
        return data.toString();
    }

    private static final class Desktop {
        private final KeyboardState keyboard = new KeyboardState();
        private final ServerLoop server;
        private final ClientLoop loop;
        private final Camera camera;
        private final Frame frame;
        private final SaveLoadPanel panel;

        private Desktop(SaveStorage storage) {
            UIRegistry registry = new UIRegistry();
            RenderableRegistry visuals = new RenderableRegistry();
            InProcessTransport transport = InProcessTransport.listen(TransportOptions.DEFAULT);
            server = new ServerLoop(GameInitializer.createWorld(SimulationEnvironment.EMPTY_SPACE), transport, SUBSTEPS);
            camera = new Camera(visuals, new WorldScale(64));
            loop = new ClientLoop(transport.connect(), visuals, camera, registry);
            panel = new SaveLoadPanel(registry, new LocalSaves(server, loop, storage));
            frame = new Frame(visuals, registry, camera);
            HandshakeTestSupport.authenticate(server, loop, TICK_SECONDS);
            paint();
        }

        private void click(int x, int y) {
            step(x, y, 0, MouseButton.PRIMARY);
            advanceServer();
            step(x, y, 0);
            paint();
        }

        private void advanceServer() {
            server.update(TICK_SECONDS);
        }

        private void selectRow(int row) {
            click(470, 82);
            click(470, 109 + 22 * row);
        }

        private void step(int x, int y, double wheel, MouseButton... buttons) {
            loop.step(TICK_SECONDS, keyboard, new MouseInput(true, 0, 0, x, y, Set.of(buttons), wheel));
        }

        private void paint() {
            Graphics2D graphics = new BufferedImage(800, 600, BufferedImage.TYPE_INT_ARGB).createGraphics();
            try {
                frame.getFrame().drawOverlay(graphics, 800, 600);
            } finally {
                graphics.dispose();
            }
        }
    }
}
