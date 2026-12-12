package com.angellight.spacegame.client.camera;

import com.angellight.spacegame.client.ui.UIRegistry;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import java.awt.GraphicsEnvironment;
import java.awt.Color;
import java.awt.Window;
import java.awt.event.KeyEvent;
import java.awt.event.KeyListener;
import java.awt.event.MouseWheelEvent;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import javax.swing.JFrame;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;

import com.angellight.engine.Engine;
import com.angellight.engine.EngineConfig;
import com.angellight.engine.RunCondition;
import com.angellight.engine.SimulationLoop;
import com.angellight.engine.input.KeyboardState;
import com.angellight.engine.input.MouseInput;
import com.angellight.engine.geometry.Position;
import com.angellight.engine.render.transform.WorldScale;
import com.angellight.engine.window.backend.swing.WorldView;

import com.angellight.spacegame.client.render.Frame;
import com.angellight.spacegame.client.render.BodyRenderable;
import com.angellight.spacegame.client.render.GridControls;
import com.angellight.spacegame.client.render.RenderableRegistry;
import com.angellight.spacegame.client.render.WorldGrid;

/** Verifies actual host input, one-shot wheel delivery, held target/grid keys, and cleanup. */
class CameraDesktopTest {
    private static BodyRenderable visual(double x, double y, double radius, Color color) {
        return new BodyRenderable(new Position(x, y), radius, color);
    }

    @Test
    void desktopHostDeliversWheelAndTogglesGridOnceWhileKeysAreHeldAcrossSeveralSteps() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless(), "requires a desktop graphics environment");
        DesktopCase scene = new DesktopCase();
        try {
            SwingUtilities.invokeAndWait(scene);
            SwingUtilities.invokeAndWait(new SendInput(scene));
            assertTrue(scene.finished.await(3, TimeUnit.SECONDS), "desktop camera input did not settle");
            SwingUtilities.invokeAndWait(new VerifyInput(scene));
        } finally {
            scene.engine.stop();
            SwingUtilities.invokeAndWait(new CloseScene(scene));
        }
        assertFalse(scene.window.isDisplayable());
    }

    private static final class DesktopCase implements Runnable, SimulationLoop, RunCondition {
        private final Engine engine = new Engine();
        private final CountDownLatch finished = new CountDownLatch(1);
        private Camera camera;
        private WorldGrid grid;
        private CameraControls cameraControls;
        private GridControls gridControls;
        private BodyRenderable secondVisual;
        private WorldView view;
        private JFrame window;
        private boolean armed;
        private int observations;
        private int mismatches;

        @Override
        public void run() {
            RenderableRegistry visuals = new RenderableRegistry();
            visuals.add(visual(0, 0, 1, Color.BLUE), true);
            secondVisual = visual(1000, 2000, 0.25, Color.LIGHT_GRAY);
            visuals.add(secondVisual);
            camera = new Camera(visuals, new WorldScale(0.025));
            grid = new WorldGrid();
            engine.setConfig(new EngineConfig("SpaceFlight camera smoke test", 240, true));
            cameraControls = new CameraControls(camera);
            gridControls = new GridControls(grid);
            engine.setSimulationLoop(this);
            UIRegistry ui = new UIRegistry();
            ui.register(grid);
            engine.setRenderFrameSupplier(new Frame(visuals, ui, camera));
            engine.start();
            for (Window candidate : Window.getWindows()) {
                if (candidate instanceof JFrame frame && frame.isDisplayable() && frame.getTitle().equals("SpaceFlight camera smoke test")) {
                    window = frame;
                    view = (WorldView) frame.getContentPane();
                }
            }
            assertTrue(view != null, "engine did not open its view");
        }

        @Override
        public void step(double secondsPerStep, KeyboardState keyboard, MouseInput mouse) {
            gridControls.update(keyboard);
            cameraControls.update(secondsPerStep, keyboard, mouse.getWheelRotation());
            if (armed) {
                if (Math.abs(camera.getWorldScale().getPixelsPerWorldUnit() - 0.03) > 1e-12 || camera.getFollowTarget() != secondVisual || grid.isVisible()) {
                    mismatches++;
                }
                if (++observations >= 8) {
                    finished.countDown();
                }
            }
        }

        @Override
        public RunCondition getRunCondition() { return this; }

        @Override
        public boolean shouldRun() { return observations < 8; }
    }

    private static final class SendInput implements Runnable {
        private final DesktopCase scene;
        private SendInput(DesktopCase scene) { this.scene = scene; }

        @Override
        public void run() {
            scene.view.dispatchEvent(new MouseWheelEvent(scene.view, MouseWheelEvent.MOUSE_WHEEL, 0, 0, 40, 50, 0, false, MouseWheelEvent.WHEEL_UNIT_SCROLL, 3, -1));
            KeyEvent next = new KeyEvent(scene.view, KeyEvent.KEY_PRESSED, 0, 0, KeyEvent.VK_D, 'd');
            KeyEvent gridToggle = new KeyEvent(scene.view, KeyEvent.KEY_PRESSED, 0, 0, KeyEvent.VK_W, 'w');
            for (KeyListener listener : scene.view.getKeyListeners()) {
                listener.keyPressed(next);
                listener.keyPressed(gridToggle);
            }
            scene.armed = true;
        }
    }

    private static final class VerifyInput implements Runnable {
        private final DesktopCase scene;
        private VerifyInput(DesktopCase scene) { this.scene = scene; }

        @Override
        public void run() {
            assertEquals(0, scene.mismatches, "input was lost or replayed across catch-up steps");
            assertFalse(scene.grid.isVisible());
            assertEquals(1000f, scene.view.screenToWorld(scene.view.getWidth() / 2f, scene.view.getHeight() / 2f).getX());
            assertEquals(2000f, scene.view.screenToWorld(scene.view.getWidth() / 2f, scene.view.getHeight() / 2f).getY());
        }
    }

    private static final class CloseScene implements Runnable {
        private final DesktopCase scene;
        private CloseScene(DesktopCase scene) { this.scene = scene; }
        @Override
        public void run() { scene.engine.stop(); }
    }
}
