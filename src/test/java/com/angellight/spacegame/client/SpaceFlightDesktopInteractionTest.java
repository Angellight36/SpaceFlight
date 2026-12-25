package com.angellight.spacegame.client;

import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.event.MouseEvent;
import java.awt.event.KeyListener;
import java.awt.event.MouseListener;
import java.awt.event.MouseMotionListener;
import java.awt.Window;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.util.concurrent.TimeUnit;

import javax.swing.JFrame;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;

import com.angellight.engine.Engine;
import com.angellight.engine.EngineConfig;
import com.angellight.engine.render.transform.WorldScale;
import com.angellight.spacegame.GameInitializer;
import com.angellight.spacegame.client.camera.Camera;
import com.angellight.spacegame.client.render.Frame;
import com.angellight.spacegame.client.render.RenderableRegistry;
import com.angellight.spacegame.client.ui.UIRegistry;
import com.angellight.spacegame.math.Quaternion;
import com.angellight.spacegame.math.Vec3;
import com.angellight.spacegame.network.transport.InProcessTransport;
import com.angellight.spacegame.network.transport.Transport;
import com.angellight.spacegame.network.transport.TransportOptions;
import com.angellight.spacegame.server.ServerLoop;
import com.angellight.spacegame.snapshot.SnapshotVector;
import com.angellight.spacegame.world.SimulationEnvironment;

/** Exercises the actual desktop renderer and input path when a display is available. */
class SpaceFlightDesktopInteractionTest {
    @Test
    void desktopCanMoveInspectAndCommandTheShip() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless(), "requires a desktop graphics environment");
        Session session = new Session();
        SwingUtilities.invokeAndWait(session::open);
        try {
            awaitPublication(session);
            SwingUtilities.invokeAndWait(session::sample);
            assertTrue(session.visiblePixel, "The scene must contain a rendered component");
            long initialSelection = session.selected;
            session.ship = initialSelection;
            Vec3 initialFocus = new Vec3(session.focus);
            Quaternion initialRotation = new Quaternion(session.rotation);
            key(session, KeyEvent.VK_RIGHT, true);
            Thread.sleep(300);
            key(session, KeyEvent.VK_RIGHT, false);
            SwingUtilities.invokeAndWait(session::sample);
            assertTrue(!session.following, "Moving the camera must release tracking");
            assertTrue(Math.abs(session.focus.x - initialFocus.x) + Math.abs(session.focus.y - initialFocus.y) + Math.abs(session.focus.z - initialFocus.z) > 0, "Free camera must move");
            key(session, KeyEvent.VK_CONTROL, true);
            Thread.sleep(100);
            mouse(session, MouseEvent.MOUSE_PRESSED, session.width / 2, session.height / 2);
            Thread.sleep(100);
            mouse(session, MouseEvent.MOUSE_DRAGGED, session.width / 2 + 70, session.height / 2 + 30);
            Thread.sleep(100);
            mouse(session, MouseEvent.MOUSE_RELEASED, session.width / 2 + 70, session.height / 2 + 30);
            key(session, KeyEvent.VK_CONTROL, false);
            Thread.sleep(150);
            SwingUtilities.invokeAndWait(session::sample);
            assertTrue(Math.abs(session.rotation.x() - initialRotation.x()) + Math.abs(session.rotation.y() - initialRotation.y()) + Math.abs(session.rotation.z() - initialRotation.z()) > 0.001, "Camera drag must rotate the view");
            // Restore the follow target so the ship remains in view for picking.
            key(session, KeyEvent.VK_SPACE, true);
            Thread.sleep(80);
            key(session, KeyEvent.VK_SPACE, false);
            Thread.sleep(250);
            SwingUtilities.invokeAndWait(session::sample);
            assertTrue(session.pickX >= 0, "A second component must be visible for selection");
            mouse(session, MouseEvent.MOUSE_PRESSED, session.pickX, session.pickY);
            Thread.sleep(80);
            mouse(session, MouseEvent.MOUSE_RELEASED, session.pickX, session.pickY);
            Thread.sleep(200);
            SwingUtilities.invokeAndWait(session::sample);
            assertNotEquals(initialSelection, session.selected, "Clicking a component must change inspection");
            for (int key : new int[] {KeyEvent.VK_D, KeyEvent.VK_W, KeyEvent.VK_E, KeyEvent.VK_I, KeyEvent.VK_J, KeyEvent.VK_U}) {
                SwingUtilities.invokeAndWait(session::sample);
                SnapshotVector initialVelocity = session.shipVelocity;
                SnapshotVector initialOmega = session.shipOmega;
                key(session, key, true);
                try {
                    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
                    do {
                        Thread.sleep(80);
                        SwingUtilities.invokeAndWait(session::sample);
                    } while ((!session.forceVisible || (key == KeyEvent.VK_D || key == KeyEvent.VK_W || key == KeyEvent.VK_E
                            ? session.shipVelocity.subtract(initialVelocity).length() < 1e-4
                            : session.shipOmega.subtract(initialOmega).length() < 1e-5)) && System.nanoTime() < deadline);
                    assertTrue(session.forceVisible, "Server must publish thrust for key " + KeyEvent.getKeyText(key));
                    if (key == KeyEvent.VK_D || key == KeyEvent.VK_W || key == KeyEvent.VK_E) {
                        assertTrue(session.shipVelocity.subtract(initialVelocity).length() >= 1e-4, "Translation must reach the ship");
                    } else {
                        assertTrue(session.shipOmega.subtract(initialOmega).length() >= 1e-5, "Rotation must reach the ship");
                    }
                } finally {
                    key(session, key, false);
                }
                Thread.sleep(150);
            }
        } finally {
            SwingUtilities.invokeAndWait(session::close);
        }
    }

    private static void key(Session session, int code, boolean down) throws Exception {
        SwingUtilities.invokeAndWait(new Runnable() {
            @Override public void run() {
                var view = session.window.getContentPane();
                KeyEvent event = new KeyEvent(view, down ? KeyEvent.KEY_PRESSED : KeyEvent.KEY_RELEASED, System.currentTimeMillis(), 0, code, KeyEvent.CHAR_UNDEFINED);
                for (KeyListener listener : view.getKeyListeners()) {
                    if (down) listener.keyPressed(event);
                    else listener.keyReleased(event);
                }
            }
        });
    }

    private static void mouse(Session session, int type, int x, int y) throws Exception {
        SwingUtilities.invokeAndWait(new Runnable() {
            @Override public void run() {
                var view = session.window.getContentPane();
                boolean dragging = type == MouseEvent.MOUSE_DRAGGED;
                MouseEvent event = new MouseEvent(view, type, System.currentTimeMillis(), type == MouseEvent.MOUSE_RELEASED ? 0 : InputEvent.BUTTON1_DOWN_MASK, x, y, 1, false, dragging ? MouseEvent.NOBUTTON : MouseEvent.BUTTON1);
                if (dragging) {
                    for (MouseMotionListener listener : view.getMouseMotionListeners()) listener.mouseDragged(event);
                } else {
                    for (MouseListener listener : view.getMouseListeners()) {
                        if (type == MouseEvent.MOUSE_PRESSED) listener.mousePressed(event);
                        else listener.mouseReleased(event);
                    }
                }
            }
        });
    }

    private static void awaitPublication(Session session) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
        do {
            Thread.sleep(50);
            SwingUtilities.invokeAndWait(session::sample);
        } while (!session.ready && System.nanoTime() < deadline);
        assertTrue(session.ready, "Desktop must receive a server publication");
    }

    private static final class Session {
        private final RenderableRegistry objects = new RenderableRegistry();
        private final UIRegistry ui = new UIRegistry();
        private final Camera camera = new Camera(objects, new WorldScale(12));
        private final Vec3 focus = new Vec3(0, 0, 0);
        private final Quaternion rotation = new Quaternion();
        private final Engine serverEngine = new Engine();
        private final Engine desktop = new Engine();
        private InProcessTransport listener;
        private Transport connection;
        private ServerLoop server;
        private ClientLoop client;
        private JFrame window;
        private Point screen;
        private int width, height, pickX = -1, pickY;
        private long selected, ship;
        private SnapshotVector shipVelocity = SnapshotVector.ZERO, shipOmega = SnapshotVector.ZERO;
        private boolean ready, visiblePixel, forceVisible, following;

        private void open() {
            listener = InProcessTransport.listen(TransportOptions.DEFAULT);
            connection = listener.connect();
            server = ServerLoop.training(GameInitializer.createWorld(SimulationEnvironment.SINGLE_PLANET), listener, 1, 30);
            server.configure(serverEngine, 240);
            client = new ClientLoop(connection, objects, camera, ui);
            Frame frame = new Frame(objects, ui, camera);
            desktop.setConfig(new EngineConfig("SpaceFlight", true));
            desktop.setSimulationLoop(client);
            desktop.setRenderFrameSupplier(frame);
            serverEngine.start();
            desktop.start();
            for (Window candidate : Window.getWindows()) {
                if (candidate instanceof JFrame frameWindow && frameWindow.isShowing() && frameWindow.getTitle().equals("SpaceFlight")) window = frameWindow;
            }
            if (window == null) throw new IllegalStateException("Desktop window did not open");
            window.toFront();
            window.requestFocus();
        }

        private void sample() {
            ready = client.isReady();
            selected = client.getInspection().getObservedId();
            following = camera.isFollowing();
            camera.getFocus(focus);
            camera.getOrientation(rotation);
            screen = window.getContentPane().getLocationOnScreen();
            width = window.getContentPane().getWidth();
            height = window.getContentPane().getHeight();
            visiblePixel = false;
            pickX = -1;
            if (objects.renderer() != null) {
                for (int y = height / 3; y < height * 2 / 3; y++) {
                    for (int x = width / 3; x < width * 2 / 3; x++) {
                        long id = objects.renderer().pick(x, y);
                        if (id >= 0) visiblePixel = true;
                        if (id >= 0 && id != selected && pickX < 0) { pickX = x; pickY = y; }
                    }
                }
            }
            forceVisible = false;
            for (var entity : client.getEntitySnapshots()) {
                if (entity.physics().appliedForce().length() > 0) forceVisible = true;
                if (entity.identity().id() == ship) {
                    shipVelocity = entity.physics().velocity();
                    shipOmega = entity.physics().angularVelocity();
                }
            }
        }

        private void close() {
            desktop.stop();
            serverEngine.stop();
            if (connection != null) connection.close();
            if (listener != null) listener.close();
            if (server != null) server.close();
        }
    }
}
