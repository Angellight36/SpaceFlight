package com.angellight.spacegame.network;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import java.awt.Color;
import java.awt.EventQueue;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.Window;
import java.awt.event.WindowEvent;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.Arrays;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;
import javax.swing.JFrame;
import org.junit.jupiter.api.Test;

import com.angellight.engine.Engine;
import com.angellight.engine.geometry.Bounds;
import com.angellight.engine.input.KeyboardKey;
import com.angellight.engine.input.KeyboardState;
import com.angellight.engine.input.MouseButton;
import com.angellight.engine.input.MouseInput;
import com.angellight.engine.render.transform.WorldScale;
import com.angellight.spacegame.client.ClientLoop;
import com.angellight.spacegame.client.ClientMain;
import com.angellight.spacegame.server.ServerLoop;
import com.angellight.spacegame.GameInitializer;
import com.angellight.spacegame.client.camera.Camera;
import com.angellight.spacegame.client.inspection.InspectionPanel;
import com.angellight.spacegame.network.transport.TcpTransport;
import com.angellight.spacegame.network.transport.Transport;
import com.angellight.spacegame.network.transport.TransportOptions;
import com.angellight.spacegame.client.render.Frame;
import com.angellight.spacegame.client.render.RenderableRegistry;
import com.angellight.spacegame.client.render.GeometryRenderable;
import com.angellight.spacegame.snapshot.CelestialSnapshot;
import com.angellight.spacegame.snapshot.EntitySnapshot;
import com.angellight.spacegame.snapshot.ForceSampleSnapshot;
import com.angellight.spacegame.snapshot.ShipSnapshot;
import com.angellight.spacegame.snapshot.SnapshotVector;
import com.angellight.spacegame.client.ui.UIRegistry;
import com.angellight.spacegame.world.CelestialBody;
import com.angellight.spacegame.world.SimulationEnvironment;

class MultiplayerIntegrationTest {
    private static final MouseInput IDLE = new MouseInput(false, 0, 0, Set.of());

    @Test
    void twoNativeTcpWindowsRenderTheSharedWorldAndCanCloseIndependently() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless(), "requires a desktop graphics environment");
        try (TcpTransport listener = TcpTransport.listen(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), TransportOptions.DEFAULT)) {
            Engine engine = new Engine();
            CountDownLatch stopped = new CountDownLatch(1);
            ServerLoop server = new ServerLoop(GameInitializer.createWorld(SimulationEnvironment.SINGLE_PLANET), listener, 8);
            server.configure(engine, 30);
            engine.setOnStopped(stopped::countDown);
            Windows windows = new Windows(listener.localAddress());
            engine.start();
            try {
                EventQueue.invokeAndWait(windows::open);
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                do {
                    EventQueue.invokeAndWait(windows::sample);
                    if (windows.ready) {
                        break;
                    }
                    Thread.sleep(20);
                } while (System.nanoTime() < deadline);
                assertTrue(windows.ready, "Both native TCP clients should paint their HUD and tracked ship");
                EventQueue.invokeAndWait(windows::closeFirst);
            } finally {
                EventQueue.invokeAndWait(windows::closeAll);
                engine.stop();
                assertTrue(stopped.await(5, TimeUnit.SECONDS), "Server scheduler did not stop");
            }
        }
    }

    @Test
    void twoTcpClientsShareOneScheduledWorldWithIndependentInputAndPresentation() throws Exception {
        var address = new InetSocketAddress(InetAddress.getLoopbackAddress(), 0);
        try (TcpTransport listener = TcpTransport.listen(address, TransportOptions.DEFAULT);
                Transport firstSocket = TcpTransport.connect(listener.localAddress(), TransportOptions.DEFAULT);
                Transport secondSocket = TcpTransport.connect(listener.localAddress(), TransportOptions.DEFAULT)) {
            Desktop first = new Desktop(firstSocket);
            Desktop second = new Desktop(secondSocket);
            var state = GameInitializer.createWorld(SimulationEnvironment.SOLAR_SYSTEM);
            var server = new ServerLoop(state, listener, 8);
            Engine engine = new Engine();
            CountDownLatch stopped = new CountDownLatch(1);
            server.configure(engine, 30);
            engine.setOnStopped(stopped::countDown);
            engine.start();
            try {
                WorldSnapshotPacket initial = await(first, second, new EntityCount(5));
                PlayerAssignmentPacket a = first.loop.getAssignment().orElseThrow();
                PlayerAssignmentPacket b = second.loop.getAssignment().orElseThrow();
                assertNotEquals(a.playerId(), b.playerId());
                assertNotEquals(a.spacecraftId(), b.spacecraftId());
                assertCameraAndInspection(first, initial, a.spacecraftId());
                assertCameraAndInspection(second, initial, b.spacecraftId());

                first.thrustForward();
                second.thrustForward();
                var propelling = await(first, second, new AppliedThrust(a.spacecraftId(), 5, b.spacecraftId(), 5));
                assertTrue(propelling.context().simulationSeconds() > initial.context().simulationSeconds());
                assertPreparedForce(propelling, a.spacecraftId(), thrust(propelling, a.spacecraftId()));
                assertPreparedForce(propelling, b.spacecraftId(), thrust(propelling, b.spacecraftId()));

                first.release();
                await(first, second, new AppliedThrust(a.spacecraftId(), 0, b.spacecraftId(), 5));
                first.tap(KeyboardKey.OPEN_BRACKET);
                second.tap(KeyboardKey.CLOSE_BRACKET);
                var paused = await(first, second, new Rate(0, 0));
                assertEquals(2, first.loop.getRequestedAcceleration());
                assertEquals(0, second.loop.getRequestedAcceleration());
                var stillPaused = await(first, second, new Rate(0, paused.context().update() + 2));
                assertEquals(paused.context().simulationSeconds(), stillPaused.context().simulationSeconds());
                EventQueue.invokeAndWait(first::verifyHudAndOrbit);

                second.tap(KeyboardKey.OPEN_BRACKET);
                var resumed = await(first, second, new Rate(1, stillPaused.context().update() + 1));
                assertTrue(resumed.context().simulationSeconds() > stillPaused.context().simulationSeconds());
                assertEquals(5, thrust(resumed, b.spacecraftId()).length(), 1e-3);

                // Recoil changes the second ship's steering allocation after its final thrust check.
                second.tap(KeyboardKey.F);
                WorldSnapshotPacket armed = await(first, second, new ProjectileCount(1));
                assertEquals(1, countProjectiles(armed));
                first.thrustForward();
                secondSocket.close();
                var remaining = await(first, null, new Rate(2, resumed.context().update() + 1));
                assertEquals(SnapshotVector.ZERO, thrust(remaining, b.spacecraftId()));
                assertPreparedForce(remaining, b.spacecraftId(), SnapshotVector.ZERO);
                assertEquals(6, remaining.entities().size());
                var continuing = await(first, null, new AppliedThrust(a.spacecraftId(), 5, b.spacecraftId(), 0));
                assertCameraAndInspection(first, continuing, a.spacecraftId());
                assertTrue(continuing.context().simulationSeconds() > resumed.context().simulationSeconds());
            } finally {
                engine.stop();
                assertTrue(stopped.await(5, TimeUnit.SECONDS), "Server scheduler did not stop");
            }
        }
    }

    private static WorldSnapshotPacket await(Desktop first, Desktop second, Predicate<WorldSnapshotPacket> matches) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (System.nanoTime() < deadline) {
            EventQueue.invokeAndWait(first::tick);
            if (second != null) {
                EventQueue.invokeAndWait(second::tick);
            }
            WorldSnapshotPacket snapshot = first.loop.getLatestSnapshot().orElse(null);
            if (snapshot != null && matches.test(snapshot) && (second == null || snapshot.equals(second.loop.getLatestSnapshot().orElse(null)))) {
                return snapshot;
            }
            Thread.sleep(5);
        }
        return fail("Timed out waiting for matching TCP publication for " + matches);
    }

    private static void assertCameraAndInspection(Desktop desktop, WorldSnapshotPacket snapshot, long shipId) {
        assertInstanceOf(GeometryRenderable.class, desktop.camera.getFollowTarget());
        assertSame(desktop.followBounds, desktop.frame.getFollowTarget());
        var position = entity(snapshot, shipId).physics().position();
        assertEquals(position.x(), desktop.followBounds.getCenterXDouble());
        assertEquals(position.y(), desktop.followBounds.getCenterYDouble());
        assertEquals(shipId, desktop.loop.getInspection().get().identity().id());
        assertTrue(desktop.loop.getInspection().get().inspectedOrbit().isPresent());
    }

    private static EntitySnapshot entity(WorldSnapshotPacket snapshot, long id) {
        for (var entity : snapshot.entities()) if (entity.identity().id() == id) {
            return entity;
        }
        throw new AssertionError("Missing entity " + id);
    }

    private static SnapshotVector thrust(WorldSnapshotPacket snapshot, long id) {
        return entity(snapshot, id).component(ShipSnapshot.class).orElseThrow().appliedThrust();
    }

    private static int countProjectiles(WorldSnapshotPacket snapshot) {
        int count = 0;
        for (EntitySnapshot entity : snapshot.entities()) if (entity.identity().name().startsWith("PROJECTILE #")) {
            count++;
        }
        return count;
    }

    private static void assertPreparedForce(WorldSnapshotPacket snapshot, long id, SnapshotVector expected) {
        assertEquals(expected, entity(snapshot, id).component(ForceSampleSnapshot.class).orElseThrow().propulsion());
    }

    private static boolean containsColorNear(BufferedImage image, Color color, int centerX, int centerY, int radius) {
        for (int y = Math.max(0, centerY - radius); y <= Math.min(image.getHeight() - 1, centerY + radius); y++) {
            for (int x = Math.max(0, centerX - radius); x <= Math.min(image.getWidth() - 1, centerX + radius); x++) {
                if (image.getRGB(x, y) == color.getRGB()) {
                    return true;
                }
            }
        }
        return false;
    }

    private record EntityCount(int count) implements Predicate<WorldSnapshotPacket> {
        @Override public boolean test(WorldSnapshotPacket snapshot) { return snapshot.entities().size() == count; }
    }

    private record ProjectileCount(int count) implements Predicate<WorldSnapshotPacket> {
        @Override public boolean test(WorldSnapshotPacket snapshot) { return countProjectiles(snapshot) == count; }
    }

    private record AppliedThrust(long first, double firstForce, long second, double secondForce) implements Predicate<WorldSnapshotPacket> {
        @Override
        public boolean test(WorldSnapshotPacket snapshot) {
            return Math.abs(firstForce - thrust(snapshot, first).length()) < 1e-3 && Math.abs(secondForce - thrust(snapshot, second).length()) < 1e-3;
        }
    }

    private record Rate(float rate, long update) implements Predicate<WorldSnapshotPacket> {
        @Override
        public boolean test(WorldSnapshotPacket snapshot) {
            return snapshot.context().timeAcceleration() == rate && snapshot.context().update() >= update;
        }
    }

    private static final class Desktop {
        private final KeyboardState keyboard = new KeyboardState();
        private final RenderableRegistry visuals = new RenderableRegistry();
        private final Camera camera = new Camera(visuals, new WorldScale(1));
        private final ClientLoop loop;
        private final Frame frame;
        private final Bounds followBounds = camera.getFollowBounds();
        private MouseInput mouse = IDLE;

        private Desktop(Transport transport) {
            UIRegistry ui = new UIRegistry();
            loop = new ClientLoop(transport, visuals, camera, ui);
            new InspectionPanel(ui, loop.getInspection());
            frame = new Frame(visuals, ui, camera);
        }

        private void tick() { loop.step(1d / 30, keyboard, mouse); }

        private void thrustForward() throws Exception {
            var snapshot = loop.getLatestSnapshot().orElseThrow();
            double heading = entity(snapshot, loop.getAssignment().orElseThrow().spacecraftId()).physics().heading();
            double x = 480 + 220 * Math.cos(heading);
            double y = 350 - 220 * Math.sin(heading);
            mouse = new MouseInput(true, 0, 0, 480, 350, Set.of(MouseButton.PRIMARY));
            EventQueue.invokeAndWait(this::tick);
            mouse = new MouseInput(true, 0, 0, x, y, Set.of(MouseButton.PRIMARY));
            EventQueue.invokeAndWait(this::tick);
        }

        private void release() throws Exception {
            mouse = IDLE;
            EventQueue.invokeAndWait(this::tick);
        }

        private void tap(KeyboardKey key) throws Exception {
            keyboard.setDown(key, true);
            EventQueue.invokeAndWait(this::tick);
            keyboard.setDown(key, false);
            EventQueue.invokeAndWait(this::tick);
        }

        private void verifyHudAndOrbit() {
            var image = new BufferedImage(800, 600, BufferedImage.TYPE_INT_RGB);
            Graphics2D graphics = image.createGraphics();
            try {
                frame.getFrame().drawOverlay(graphics, 800, 600);
            } finally {
                graphics.dispose();
            }
            assertTrue(containsColorNear(image, Color.ORANGE, 518, 249, 55));
            long previous = loop.getInspection().getObservedId();
            var inspection = loop.getInspection();
            long planet = findCelestial(CelestialBody.Kind.PLANET);
            inspection.observe(planet);
            inspection.relativeTo(findCelestial(CelestialBody.Kind.STAR));
            assertTrue(inspection.get().inspectedOrbit().orElseThrow().prediction().elements().isPresent());
            int[] visible = drawWorld();
            keyboard.setDown(KeyboardKey.O, true);
            tick();
            keyboard.setDown(KeyboardKey.O, false);
            assertFalse(Arrays.equals(visible, drawWorld()), "Orbit toggle should change the paused world image");
            inspection.observe(previous);
            inspection.relativeToNearest();
        }

        private long findCelestial(CelestialBody.Kind kind) {
            for (var entity : loop.getEntitySnapshots()) {
                var celestial = entity.component(CelestialSnapshot.class);
                if (celestial.isPresent() && celestial.orElseThrow().kind() == kind) {
                    return entity.identity().id();
                }
            }
            throw new AssertionError("Missing " + kind);
        }

        private int[] drawWorld() {
            var image = new BufferedImage(800, 600, BufferedImage.TYPE_INT_RGB);
            Graphics2D graphics = image.createGraphics();
            try {
                graphics.setClip(0, 0, 800, 600);
                graphics.translate(400, 300);
                double scale = camera.getWorldScale().getPixelsPerWorldUnit();
                graphics.scale(scale, -scale);
                frame.getFrame().draw(graphics, camera.getX(), camera.getY());
            } finally {
                graphics.dispose();
            }
            return image.getRGB(0, 0, 800, 600, null, 0, 800);
        }
    }

    private static final class Windows {
        private final InetSocketAddress address;
        private final List<JFrame> windows = new ArrayList<>();
        private boolean ready;

        private Windows(InetSocketAddress address) { this.address = address; }

        private void open() {
            try {
                String[] arguments = {address.getAddress().getHostAddress(), Integer.toString(address.getPort())};
                ClientMain.main(arguments);
                ClientMain.main(arguments);
            } catch (IOException failure) {
                throw new AssertionError(failure);
            } finally {
                for (Window window : Window.getWindows()) {
                    if (window instanceof JFrame frame && frame.isShowing() && frame.getTitle().equals("SpaceFlight Client")) {
                        windows.add(frame);
                    }
                }
            }
            assertEquals(2, windows.size());
        }

        private void sample() {
            ready = paints(windows.get(0)) && paints(windows.get(1));
        }

        private void closeFirst() {
            close(windows.get(0));
            assertFalse(windows.get(0).isDisplayable());
            assertTrue(windows.get(1).isDisplayable());
        }

        private void closeAll() {
            for (JFrame window : windows) if (window.isDisplayable()) {
                close(window);
            }
        }

        private static void close(JFrame window) {
            window.dispatchEvent(new WindowEvent(window, WindowEvent.WINDOW_CLOSING));
        }

        private static boolean paints(JFrame window) {
            var view = window.getContentPane();
            int width = view.getWidth();
            int height = view.getHeight();
            var image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
            Graphics2D graphics = image.createGraphics();
            try {
                view.paint(graphics);
            } finally {
                graphics.dispose();
            }
            double scale = Math.min(1, Math.min((width - 24d) / 346, (height - 24d) / 414));
            int hudX = (int) Math.round(width - 12 - 346 * scale + 76 * scale);
            int hudY = (int) Math.round(height - 12 - 414 * scale + 75 * scale);
            return containsColorNear(image, Color.ORANGE, hudX, hudY, (int) Math.ceil(55 * scale)) && containsColorNear(image, Color.ORANGE, width / 2, height / 2, 16);
        }
    }
}
