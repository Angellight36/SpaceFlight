package com.angellight.spacegame.inspection;

import static org.junit.jupiter.api.Assertions.*;
import java.awt.Component;
import java.awt.Container;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.Set;
import java.util.function.LongSupplier;
import java.util.function.Supplier;
import javax.imageio.ImageIO;
import javax.swing.JComboBox;
import javax.swing.JViewport;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import com.angellight.engine.input.KeyboardState;
import com.angellight.engine.input.MouseInput;
import com.angellight.engine.render.transform.WorldScale;
import com.angellight.spacegame.GameLoop;
import com.angellight.spacegame.camera.Camera;
import com.angellight.spacegame.physics.PhysicsRegistry;
import com.angellight.spacegame.render.Frame;
import com.angellight.spacegame.render.OrbitOverlay;
import com.angellight.spacegame.render.PhysicsHud;
import com.angellight.spacegame.render.RenderableRegistry;
import com.angellight.spacegame.render.WorldGrid;
import com.angellight.spacegame.ship.PlayerControls;
import com.angellight.spacegame.snapshot.EntitySnapshot;
import com.angellight.spacegame.snapshot.ForceBreakdownSnapshot;

class ForceBreakdownViewTest {
    @Test
    void optionalPanelUsesCachedScientificReadoutsAndPreservesSelectionCameraAndScroll() throws Exception {
        SwingUtilities.invokeAndWait(new PanelCase());
    }

    private static final class PanelCase implements Runnable {
        @Override public void run() {
            RenderableRegistry visuals = new RenderableRegistry();
            GameLoop loop = new GameLoop(new PhysicsRegistry(), visuals, new PlayerControls());
            Clock clock = new Clock();
            EntityInspection inspection = new EntityInspection(new Source(loop), loop.getPlayerSnapshot().identity(), clock);
            Camera camera = new Camera(visuals, new WorldScale(4e-6));
            var followed = camera.getFollowTarget();
            InspectionView view = new InspectionView(new Frame(visuals, camera, new WorldGrid(), new PhysicsHud(inspection), new OrbitOverlay()), inspection);
            view.setSize(1400, 900);
            layout(view);
            assertFalse(view.getForceBreakdownToggle().isSelected());
            assertEquals(0, inspection.getDiagnosticCalculationCount());
            var observedModel = view.getObservedSelector().getModel();
            select(view.getReferenceSelector(), "MOON");
            step(loop);
            view.refresh();
            view.getForceBreakdownToggle().doClick();
            layout(view);
            assertTrue(inspection.isDetailedForcesEnabled());
            assertEquals(1, inspection.getDiagnosticCalculationCount());
            String text = view.getForceBreakdownText().getText();
            assertTrue(text.contains("SHIP #4 relative to MOON #3"));
            assertTrue(text.contains("REFERENCE_GRAVITY"));
            assertTrue(text.contains("EXTERNAL_GRAVITY"));
            assertTrue(text.contains("PROPULSION"));
            assertTrue(text.contains("RECONSTRUCTED"));
            assertTrue(text.contains("not recorded"));
            assertTrue(text.contains("e-"));
            assertFalse(view.getForceBreakdownText().isEditable());
            paint(view);
            JViewport viewport = (JViewport) view.getForceBreakdownText().getParent();
            assertTrue(viewport.getWidth() > 600);
            assertTrue(viewport.getHeight() > 200);
            viewport.setViewPosition(new Point(0, 200));
            view.refresh();
            assertEquals(200, viewport.getViewPosition().y);
            assertEquals(1, inspection.getDiagnosticCalculationCount());
            clock.nanos += 200_000_000;
            step(loop);
            view.refresh();
            layout(view);
            assertEquals(200, viewport.getViewPosition().y, "cached text refresh must not jump back to the top");
            assertEquals(2, inspection.getDiagnosticCalculationCount());
            view.getDiagnosticRefreshControl().setValue(20d);
            assertEquals(20, inspection.getDiagnosticRefreshHz());
            assertEquals(3, inspection.getDiagnosticCalculationCount());
            select(view.getObservedSelector(), "PLANET");
            select(view.getReferenceSelector(), "STAR");
            assertTrue(view.getForceBreakdownText().getText().startsWith("PLANET #2 relative to STAR #1"));
            assertSame(observedModel, view.getObservedSelector().getModel());
            assertSame(followed, camera.getFollowTarget());
            select(view.getReferenceSelector(), "Universe");
            ForceBreakdownSnapshot universe = inspection.getForceBreakdown().orElseThrow();
            assertTrue(universe.reference().isEmpty());
            assertEquals(0, universe.totalGravity().referenceAcceleration().length());
            view.setSize(800, 600);
            layout(view);
            assertTrue(view.getForceBreakdownText().getParent().getWidth() > 0);
            view.getForceBreakdownToggle().doClick();
            long count = inspection.getDiagnosticCalculationCount();
            for (int frame = 0; frame < 3; frame++) {
                step(loop);
                clock.nanos += 200_000_000;
                view.refresh();
            }
            assertEquals(count, inspection.getDiagnosticCalculationCount());
            assertFalse(inspection.isDetailedForcesEnabled());
        }
    }

    private static void step(GameLoop loop) { loop.step(1d / 240, new KeyboardState(), new MouseInput(false, 0, 0, Set.of())); }

    private static void select(JComboBox<?> selector, String prefix) {
        for (int index = 0; index < selector.getItemCount(); index++) {
            if (selector.getItemAt(index).toString().startsWith(prefix)) { selector.setSelectedIndex(index); return; }
        }
        throw new AssertionError(prefix);
    }

    private static void layout(Container parent) {
        parent.doLayout();
        for (Component child : parent.getComponents()) if (child instanceof Container container) layout(container);
    }

    private static void paint(InspectionView view) {
        BufferedImage image = new BufferedImage(view.getWidth(), view.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        try { view.paint(graphics); }
        finally { graphics.dispose(); }
        try {
            File output = new File("build/reports/inspection-force-breakdown.png");
            output.getParentFile().mkdirs();
            ImageIO.write(image, "png", output);
        } catch (IOException error) { throw new UncheckedIOException(error); }
    }

    private static final class Clock implements LongSupplier {
        private long nanos;
        @Override public long getAsLong() { return nanos; }
    }
    private record Source(GameLoop loop) implements Supplier<List<EntitySnapshot>> {
        @Override public List<EntitySnapshot> get() { return loop.getEntitySnapshots(); }
    }
}
