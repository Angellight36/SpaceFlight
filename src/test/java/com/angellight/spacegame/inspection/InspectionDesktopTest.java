package com.angellight.spacegame.inspection;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeFalse;
import java.awt.GraphicsEnvironment;
import java.awt.Window;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import javax.swing.JComboBox;
import javax.swing.JFrame;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import com.angellight.engine.RunCondition;
import com.angellight.engine.input.KeyboardState;
import com.angellight.engine.input.MouseInput;
import com.angellight.engine.render.Renderable;
import com.angellight.engine.render.transform.WorldScale;
import com.angellight.engine.window.backend.swing.SwingWorldHost;
import com.angellight.spacegame.GameLoop;
import com.angellight.spacegame.camera.Camera;
import com.angellight.spacegame.camera.CameraControls;
import com.angellight.spacegame.physics.PhysicsRegistry;
import com.angellight.spacegame.render.Frame;
import com.angellight.spacegame.render.OrbitOverlay;
import com.angellight.spacegame.render.PhysicsHud;
import com.angellight.spacegame.render.RenderableRegistry;
import com.angellight.spacegame.render.WorldGrid;
import com.angellight.spacegame.ship.PlayerControls;
import com.angellight.spacegame.snapshot.ShipSnapshot;
import com.angellight.spacegame.snapshot.SnapshotVector;

class InspectionDesktopTest {
    @Test
    void nativePopupSelectionKeepsHostInputCameraAndPlayerIndependent() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless(), "requires a desktop graphics environment");
        Scene scene = new Scene();
        try {
            SwingUtilities.invokeAndWait(scene);
            SwingUtilities.invokeAndWait(new SelectAndScroll(scene));
            assertTrue(scene.finished.await(5, TimeUnit.SECONDS), "host did not publish inspection updates");
            SwingUtilities.invokeAndWait(new Verify(scene));
        } finally {
            SwingUtilities.invokeAndWait(new Close(scene));
        }
        assertFalse(scene.window.isDisplayable());
    }

    private static final class Scene implements Runnable, SwingWorldHost.Step, RunCondition {
        private final CountDownLatch finished = new CountDownLatch(1);
        private SwingWorldHost host;
        private InspectionView view;
        private EntityInspection inspection;
        private GameLoop loop;
        private Camera camera;
        private CameraControls controls;
        private Renderable followed;
        private JFrame window;
        private boolean armed;
        private int updates;
        private int mouseLeaks;

        @Override public void run() {
            RenderableRegistry visuals = new RenderableRegistry();
            loop = new GameLoop(new PhysicsRegistry(), visuals, new PlayerControls());
            inspection = new EntityInspection(loop);
            camera = new Camera(visuals, new WorldScale(4e-6));
            followed = camera.getFollowTarget();
            controls = new CameraControls(camera, loop);
            view = new InspectionView(new Frame(visuals, camera, new WorldGrid(), new PhysicsHud(inspection), new OrbitOverlay()), inspection);
            host = new SwingWorldHost("SpaceFlight inspection smoke test", view, true, this, this);
            host.open();
            for (Window candidate : Window.getWindows()) {
                if (candidate instanceof JFrame frame && frame.isDisplayable() && frame.getContentPane() == view) window = frame;
            }
            assertNotNull(window);
        }

        @Override public void update(double seconds, KeyboardState keyboard, MouseInput mouse) {
            controls.step(seconds, keyboard, mouse);
            if (armed) {
                if (mouse.getWheelRotation() != 0 || !mouse.getHeldButtons().isEmpty()) mouseLeaks++;
                if (++updates >= 8) finished.countDown();
            }
        }

        @Override public boolean shouldRun() { return updates < 8; }
    }

    private static final class SelectAndScroll implements Runnable {
        private final Scene scene;
        private SelectAndScroll(Scene scene) { this.scene = scene; }
        @Override public void run() {
            JComboBox<?> observed = scene.view.getObservedSelector();
            observed.setPopupVisible(true);
            assertTrue(observed.isPopupVisible());
            observed.setSelectedIndex(1);
            observed.setPopupVisible(false);
            JComboBox<?> reference = scene.view.getReferenceSelector();
            reference.setPopupVisible(true);
            reference.setSelectedIndex(2);
            reference.setPopupVisible(false);
            reference.dispatchEvent(new MouseWheelEvent(reference, MouseEvent.MOUSE_WHEEL, 0, 0, 10, 10, 0, false, MouseWheelEvent.WHEEL_UNIT_SCROLL, 3, -2));
            var panel = reference.getParent();
            panel.dispatchEvent(new MouseEvent(panel, MouseEvent.MOUSE_PRESSED, 0, MouseEvent.BUTTON1_DOWN_MASK, 2, 2, 1, false, MouseEvent.BUTTON1));
            panel.dispatchEvent(new MouseWheelEvent(panel, MouseEvent.MOUSE_WHEEL, 0, 0, 2, 2, 0, false, MouseWheelEvent.WHEEL_UNIT_SCROLL, 3, 2));
            scene.view.getForceBreakdownToggle().doClick();
            assertTrue(scene.inspection.isDetailedForcesEnabled());
            scene.view.getForceBreakdownText().dispatchEvent(new MouseEvent(scene.view.getForceBreakdownText(), MouseEvent.MOUSE_PRESSED, 0, MouseEvent.BUTTON1_DOWN_MASK, 5, 5, 1, false, MouseEvent.BUTTON1));
            scene.view.getForceBreakdownText().dispatchEvent(new MouseEvent(scene.view.getForceBreakdownText(), MouseEvent.MOUSE_RELEASED, 0, 0, 5, 5, 1, false, MouseEvent.BUTTON1));
            var scroll = scene.view.getForceBreakdownText().getParent().getParent();
            scroll.dispatchEvent(new MouseWheelEvent(scroll, MouseEvent.MOUSE_WHEEL, 0, 0, 5, 5, 0, false, MouseWheelEvent.WHEEL_UNIT_SCROLL, 3, 2));
            scene.view.getForceBreakdownToggle().doClick();
            assertFalse(scene.inspection.isDetailedForcesEnabled());
            scene.armed = true;
        }
    }

    private static final class Verify implements Runnable {
        private final Scene scene;
        private Verify(Scene scene) { this.scene = scene; }
        @Override public void run() {
            assertEquals(0, scene.mouseLeaks);
            assertEquals(4e-6, scene.camera.getWorldScale().getPixelsPerWorldUnit());
            assertSame(scene.followed, scene.camera.getFollowTarget());
            assertTrue(scene.inspection.get().identity().name().startsWith("PLANET"));
            assertTrue(scene.inspection.get().inspectedOrbit().orElseThrow().reference().identity().name().startsWith("STAR"));
            assertEquals(SnapshotVector.ZERO, scene.loop.getPlayerSnapshot().component(ShipSnapshot.class).orElseThrow().appliedThrust());
            assertSame(scene.view, scene.window.getFocusOwner(), "Closing native popups returns keyboard control to the world");
        }
    }

    private static final class Close implements Runnable {
        private final Scene scene;
        private Close(Scene scene) { this.scene = scene; }
        @Override public void run() { if (scene.host != null) scene.host.close(); }
    }
}
