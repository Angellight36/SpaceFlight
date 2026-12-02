package com.angellight.spacegame.inspection;

import static org.junit.jupiter.api.Assertions.*;
import java.awt.Component;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.Set;
import javax.swing.JComboBox;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import com.angellight.engine.input.KeyboardState;
import com.angellight.engine.input.MouseInput;
import com.angellight.engine.render.transform.WorldScale;
import com.angellight.spacegame.GameLoop;
import com.angellight.spacegame.camera.Camera;
import com.angellight.spacegame.physics.PhysicalBody;
import com.angellight.spacegame.physics.PhysicsRegistry;
import com.angellight.spacegame.render.Frame;
import com.angellight.spacegame.render.OrbitOverlay;
import com.angellight.spacegame.render.PhysicsHud;
import com.angellight.spacegame.render.RenderableRegistry;
import com.angellight.spacegame.render.WorldGrid;
import com.angellight.spacegame.ship.PlayerControls;
import com.angellight.spacegame.snapshot.EntitySnapshot;
import com.angellight.spacegame.snapshot.InspectionSnapshot;
import com.angellight.spacegame.world.SimulationEnvironment;

class InspectionViewTest {
    @Test
    void dropdownsSelectAnyBodyWithoutChangingControlOrCameraAndStayStableAcrossUpdates() throws Exception {
        SwingUtilities.invokeAndWait(new SelectorCase());
    }

    @Test
    void selectorsAndRelativeHudRenderInUniverseAndEmptySpaceWithoutAnOrbit() throws Exception {
        SwingUtilities.invokeAndWait(new EmptyCase());
    }

    private static final class SelectorCase implements Runnable {
        @Override
        public void run() {
            PhysicsRegistry registry = new PhysicsRegistry();
            RenderableRegistry visuals = new RenderableRegistry();
            GameLoop loop = new GameLoop(registry, visuals, new PlayerControls());
            EntityInspection inspection = new EntityInspection(loop);
            Camera camera = new Camera(visuals, new WorldScale(0.0003));
            var followed = camera.getFollowTarget();
            InspectionView view = new InspectionView(new Frame(visuals, camera, new WorldGrid(), new PhysicsHud(inspection), new OrbitOverlay()), inspection);
            view.setSize(1000, 700);
            layout(view);
            JComboBox<?> observed = view.getObservedSelector();
            JComboBox<?> reference = view.getReferenceSelector();
            assertEquals(4, observed.getItemCount());
            assertEquals(6, reference.getItemCount());
            assertEquals(loop.getPlayerSnapshot().identity().name(), observed.getSelectedItem().toString());
            assertEquals("Automatic nearest celestial", reference.getSelectedItem().toString());
            assertTrue(SwingUtilities.convertPoint(observed, 0, 0, view).x < 40);
            select(observed, "PLANET");
            select(reference, "STAR");
            assertTrue(inspection.get().identity().name().startsWith("PLANET"));
            assertTrue(inspection.get().inspectedOrbit().orElseThrow().reference().identity().name().startsWith("STAR"));
            assertSame(followed, camera.getFollowTarget());
            var observedModel = observed.getModel();
            var referenceModel = reference.getModel();
            for (int i = 0; i < 3; i++) {
                loop.step(1d / 240, new KeyboardState(), new MouseInput(false, 0, 0, Set.of()));
                view.refresh();
            }
            assertSame(observedModel, observed.getModel(), "Stepping must not rebuild or close native menus");
            assertSame(referenceModel, reference.getModel());
            assertTrue(observed.getSelectedItem().toString().startsWith("PLANET"));
            assertTrue(reference.getSelectedItem().toString().startsWith("STAR"));
            assertSame(followed, camera.getFollowTarget());
            select(reference, "SHIP");
            assertTrue(inspection.get().inspectedOrbit().orElseThrow().reference().identity().name().startsWith("SHIP"));
            select(observed, "MOON");
            select(reference, "PLANET");
            assertTrue(inspection.get().identity().name().startsWith("MOON"));
            assertTrue(inspection.get().inspectedOrbit().orElseThrow().reference().identity().name().startsWith("PLANET"));
            PhysicalBody added = new PhysicalBody(2);
            added.setPosition(1e9, 1e9);
            registry.bodies.add(added);
            loop.step(1d / 240, new KeyboardState(), new MouseInput(false, 0, 0, Set.of()));
            view.refresh();
            assertEquals(5, observed.getItemCount());
            select(observed, "BODY");
            assertEquals(loop.getEntitySnapshot(added).orElseThrow().identity(), inspection.get().identity());
            assertSame(followed, camera.getFollowTarget());
            paint(view);
        }
    }

    private static final class EmptyCase implements Runnable {
        @Override
        public void run() {
            RenderableRegistry visuals = new RenderableRegistry();
            GameLoop loop = new GameLoop(new PhysicsRegistry(), visuals, new PlayerControls(), SimulationEnvironment.EMPTY_SPACE);
            EntityInspection inspection = new EntityInspection(loop);
            Camera camera = new Camera(visuals, new WorldScale(64));
            InspectionView view = new InspectionView(new Frame(visuals, camera, new WorldGrid(), new PhysicsHud(inspection), new OrbitOverlay()), inspection);
            view.setSize(800, 600);
            layout(view);
            assertEquals(1, view.getObservedSelector().getItemCount());
            select(view.getReferenceSelector(), "Universe");
            EntitySnapshot frozen = inspection.get();
            assertTrue(frozen.inspectedOrbit().isEmpty());
            assertEquals(frozen.physics().velocity(), frozen.component(InspectionSnapshot.class).orElseThrow().velocity());
            BufferedImage image = paint(view);
            assertNotEquals(0, image.getRGB(20, 20) & 0xffffff, "Left inspection panel is visible");
            assertNotEquals(0, image.getRGB(450, 230) & 0xffffff, "Bottom-right readout is visible");
            select(view.getReferenceSelector(), "SHIP");
            assertTrue(inspection.get().inspectedOrbit().isEmpty());
            paint(view);
        }
    }

    private static void select(JComboBox<?> selector, String prefix) {
        for (int index = 0; index < selector.getItemCount(); index++) {
            if (selector.getItemAt(index).toString().startsWith(prefix)) {
                selector.setSelectedIndex(index);
                return;
            }
        }
        throw new AssertionError("Missing selector choice " + prefix);
    }

    private static void layout(java.awt.Container component) {
        component.doLayout();
        for (Component child : component.getComponents()) if (child instanceof java.awt.Container container) layout(container);
    }

    private static BufferedImage paint(InspectionView view) {
        BufferedImage image = new BufferedImage(view.getWidth(), view.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        try { view.paint(graphics); }
        finally { graphics.dispose(); }
        return image;
    }
}
