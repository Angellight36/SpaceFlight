package com.angellight.spacegame.app.ui;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeFalse;
import static java.awt.event.KeyEvent.*;

import java.awt.GraphicsEnvironment;
import java.awt.Window;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.KeyListener;
import java.awt.event.MouseEvent;
import java.awt.event.MouseListener;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import javax.swing.JFrame;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.angellight.engine.Engine;
import com.angellight.engine.EngineConfig;
import com.angellight.engine.render.transform.WorldScale;
import com.angellight.spacegame.GameInitializer;
import com.angellight.spacegame.app.LocalSaves;
import com.angellight.spacegame.client.ClientLoop;
import com.angellight.spacegame.client.camera.Camera;
import com.angellight.spacegame.client.render.Frame;
import com.angellight.spacegame.client.render.RenderableRegistry;
import com.angellight.spacegame.client.ui.UIRegistry;
import com.angellight.spacegame.network.transport.InProcessTransport;
import com.angellight.spacegame.network.transport.Transport;
import com.angellight.spacegame.network.transport.TransportOptions;
import com.angellight.spacegame.serialization.SaveStorage;
import com.angellight.spacegame.server.ServerLoop;
import com.angellight.spacegame.snapshot.ConstructionSnapshot;
import com.angellight.spacegame.snapshot.EntitySnapshot;
import com.angellight.spacegame.snapshot.FrameSnapshot;
import com.angellight.spacegame.world.SimulationEnvironment;

class ConstructionDesktopTest {
    @Test
    void desktopBuildsFliesEditsSavesLoadsAndFliesAgain(@TempDir Path saveDirectory) throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless(), "requires a desktop graphics environment");
        Session game = new Session(saveDirectory);
        SwingUtilities.invokeAndWait(game::open);
        try {
            await("initial solar system", game::ready);
            assertEquals(0, game.parts().size());
            game.tap(VK_F2);
            assertEquals(0, game.parts().size(), "Preview must never register a component");
            game.tap(VK_ENTER);
            await("beam placement", new Count(game, 1));
            long beam = game.parts().get(0).identity().id();
            await("beam selection", new Selection(game, beam));

            game.tap(VK_F);
            game.tap(VK_3);
            game.repeat(VK_W, 7);
            game.repeat(VK_L, 6);
            game.tap(VK_ENTER);
            await("rotated block placement", new Count(game, 2));
            long block = game.parts().get(1).identity().id();
            var frame = game.parts().get(1).component(FrameSnapshot.class).orElseThrow();
            assertEquals(beam, frame.parent());
            assertTrue(Math.abs(frame.rotation().y()) > 0.5);
            game.connect(beam, block);
            await("rigid beam/block points", new Links(game, block, 3));

            long first = game.thruster(beam, 0, 3);
            game.connect(beam, first);
            await("first thruster connection", new Links(game, first, 3));
            game.repeat(VK_C, 2);
            await("translation channel", new Bound(game, first, "WS"));

            long second = game.thruster(beam, 6, 4);
            game.connect(beam, second);
            await("second thruster connection", new Links(game, second, 3));
            game.repeat(VK_C, 4);
            await("rotation channel", new Bound(game, second, "IK"));

            game.tap(VK_F2);
            game.key(VK_W, true);
            try { await("authoritative translation thrust", new Throttle(game, first)); }
            finally { game.key(VK_W, false); }
            var before = game.entity(beam).physics().angularVelocity();
            game.key(VK_I, true);
            try {
                await("off-center physical thrust", new Throttle(game, second));
                assertTrue(game.entity(beam).physics().angularVelocity().subtract(before).length() > 1e-5);
            } finally { game.key(VK_I, false); }

            game.tap(VK_F2);
            game.pick(beam);
            game.tap(VK_T);
            game.pick(second);
            game.tap(VK_Y);
            await("detach during orbital flight", new Links(game, second, 0));
            game.tap(VK_DELETE);
            await("remove detached thruster", new Count(game, 3));

            game.saveButton(0);
            await("save file", game::saved);
            game.pick(block);
            game.tap(VK_DELETE);
            await("modify after save", new Count(game, 2));
            game.saveButton(1);
            await("load world", game::loaded);
            await("restored construction", new Count(game, 3));
            assertEquals(3, game.entity(block).component(ConstructionSnapshot.class).orElseThrow().links().size());
            assertEquals(0, game.throttle(first));
            game.key(VK_W, true);
            try { await("flight after reload", new Throttle(game, first)); }
            finally { game.key(VK_W, false); }
        } finally {
            SwingUtilities.invokeAndWait(game::close);
        }
    }

    private static void await(String action, BooleanSupplier state) throws Exception {
        long timeout = System.nanoTime() + TimeUnit.SECONDS.toNanos(7);
        while (System.nanoTime() < timeout) {
            Reading reading = new Reading(state);
            SwingUtilities.invokeAndWait(reading);
            if (reading.value)
                return;
            Thread.sleep(30);
        }
        fail("Timed out waiting for " + action);
    }

    private record Selection(Session game, long id) implements BooleanSupplier {
        @Override public boolean getAsBoolean() { return game.client.getInspection().getObservedId() == id; }
    }

    private record Count(Session game, int count) implements BooleanSupplier {
        @Override public boolean getAsBoolean() { return game.parts().size() == count; }
    }

    private record Links(Session game, long id, int count) implements BooleanSupplier {
        @Override public boolean getAsBoolean() { return game.entity(id).component(ConstructionSnapshot.class).orElseThrow().links().size() == count; }
    }

    private record Throttle(Session game, long id) implements BooleanSupplier {
        @Override public boolean getAsBoolean() { return game.throttle(id) == 1; }
    }

    private record Bound(Session game, long id, String channel) implements BooleanSupplier {
        @Override public boolean getAsBoolean() {
            var binding = game.entity(id).component(ConstructionSnapshot.class).orElseThrow().thruster().binding();
            return binding != null && binding.channel().name().equals(channel);
        }
    }

    private static final class Reading implements Runnable {
        private final BooleanSupplier source;
        private boolean value;
        private Reading(BooleanSupplier source) { this.source = source; }
        @Override public void run() { value = source.getAsBoolean(); }
    }

    private static final class Session {
        private final SaveStorage storage;
        private final RenderableRegistry renderables = new RenderableRegistry();
        private final UIRegistry ui = new UIRegistry();
        private final Engine engine = new Engine(), scheduler = new Engine();
        private JFrame window;
        private InProcessTransport listener;
        private Transport connection;
        private ServerLoop server;
        private ClientLoop client;
        private LocalSaves saves;
        private SaveLoadPanel panel;

        private Session(Path savePath) { storage = new SaveStorage(savePath); }

        private void open() {
            listener = InProcessTransport.listen(TransportOptions.DEFAULT);
            connection = listener.connect();
            server = new ServerLoop(GameInitializer.createWorld(SimulationEnvironment.SOLAR_SYSTEM), listener, 1);
            server.configure(scheduler, 240);
            Camera camera = new Camera(renderables, new WorldScale(1));
            client = new ClientLoop(connection, renderables, camera, ui);
            saves = new LocalSaves(server, client, storage);
            panel = new SaveLoadPanel(ui, saves);
            engine.setConfig(new EngineConfig("Construction smoke test", true));
            engine.setSimulationLoop(client);
            engine.setRenderFrameSupplier(new Frame(renderables, ui, camera));
            scheduler.start();
            engine.start();
            for (Window candidate : Window.getWindows()) {
                if (candidate instanceof JFrame open && open.getTitle().equals("Construction smoke test"))
                    window = open;
            }
            assertNotNull(window);
        }

        private void close() {
            engine.stop();
            scheduler.stop();
            if (saves != null)
                saves.close();
            if (server != null)
                server.close();
            if (connection != null)
                connection.close();
            if (listener != null)
                listener.close();
        }

        private boolean ready() { return client.isReady(); }
        private boolean saved() { return panel.getStatus().startsWith("Saved "); }
        private boolean loaded() { return panel.getStatus().startsWith("Loaded "); }

        private List<EntitySnapshot> parts() {
            var result = new java.util.ArrayList<EntitySnapshot>();
            for (EntitySnapshot entity : client.getEntitySnapshots()) {
                if (entity.component(ConstructionSnapshot.class).isPresent())
                    result.add(entity);
            }
            return result;
        }

        private EntitySnapshot entity(long id) {
            for (EntitySnapshot entity : client.getEntitySnapshots())
                if (entity.identity().id() == id)
                    return entity;
            throw new AssertionError("Missing published component " + id);
        }

        private double throttle(long id) { return entity(id).component(ConstructionSnapshot.class).orElseThrow().thruster().throttle(); }

        private void connect(long first, long second) throws Exception {
            pick(first);
            tap(VK_T);
            pick(second);
            tap(VK_R);
        }

        private long thruster(long beam, int x, int count) throws Exception {
            pick(beam);
            tap(VK_F);
            tap(VK_5);
            repeat(VK_D, x);
            repeat(VK_S, 5);
            tap(VK_ENTER);
            await("thruster placement", new Count(this, count));
            return parts().get(count - 1).identity().id();
        }

        private void repeat(int code, int count) throws Exception {
            for (int index = 0; index < count; index++)
                tap(code);
        }

        private void tap(int code) throws Exception {
            key(code, true);
            Thread.sleep(55);
            key(code, false);
            Thread.sleep(70);
        }

        private void key(int code, boolean down) throws Exception {
            SwingUtilities.invokeAndWait(new Runnable() {
                @Override public void run() {
                    var view = window.getContentPane();
                    var event = new KeyEvent(view, down ? KEY_PRESSED : KEY_RELEASED, System.currentTimeMillis(), 0, code, CHAR_UNDEFINED);
                    for (KeyListener listener : view.getKeyListeners()) {
                        if (down)
                            listener.keyPressed(event);
                        else
                            listener.keyReleased(event);
                    }
                }
            });
        }

        private void pick(long id) throws Exception {
            SwingUtilities.invokeAndWait(new Runnable() {
                @Override public void run() {
                    int width = window.getContentPane().getWidth(), height = window.getContentPane().getHeight();
                    for (int y = height / 3; y < 2 * height / 3; y++) for (int x = width / 3; x < 2 * width / 3; x++) {
                        if (renderables.renderer().pick(x, y) == id) {
                            sendMouse(x, y, true);
                            return;
                        }
                    }
                    throw new AssertionError("No visible pixel for component " + id);
                }
            });
            releaseMouse();
            await("component selection #" + id, new Selection(this, id));
        }

        private void saveButton(int index) throws Exception {
            SwingUtilities.invokeAndWait(new Runnable() {
                @Override public void run() {
                    int width = window.getContentPane().getWidth();
                    int panelWidth = Math.min(346, (width - 36) / 2);
                    int buttonWidth = (panelWidth - 28) / 4;
                    sendMouse(width - panelWidth - 4 + buttonWidth / 2 + index * (buttonWidth + 4), 110, true);
                }
            });
            releaseMouse();
        }

        private int mouseX, mouseY;

        private void releaseMouse() throws Exception {
            Thread.sleep(75);
            SwingUtilities.invokeAndWait(new Runnable() {
                @Override public void run() { sendMouse(mouseX, mouseY, false); }
            });
            Thread.sleep(90);
        }

        private void sendMouse(int x, int y, boolean down) {
            mouseX = x;
            mouseY = y;
            var view = window.getContentPane();
            var event = new MouseEvent(view, down ? MouseEvent.MOUSE_PRESSED : MouseEvent.MOUSE_RELEASED, System.currentTimeMillis(), down ? InputEvent.BUTTON1_DOWN_MASK : 0, x, y, 1, false, MouseEvent.BUTTON1);
            for (MouseListener listener : view.getMouseListeners()) {
                if (down)
                    listener.mousePressed(event);
                else
                    listener.mouseReleased(event);
            }
        }
    }
}
