package com.angellight.spacegame.camera;

import com.angellight.spacegame.ui.UIRegistry;
import com.angellight.spacegame.IDGenerator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;

import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;

import com.angellight.engine.geometry.Bounds;
import com.angellight.engine.geometry.Position;
import com.angellight.engine.render.transform.WorldScale;
import com.angellight.engine.window.backend.swing.WorldView;

import com.angellight.spacegame.render.Frame;
import com.angellight.spacegame.render.RenderableRegistry;
import com.angellight.spacegame.world.BodyFactory;
import com.angellight.spacegame.world.CelestialBody;

/** Protects camera modes, target lifecycle, immutable zoom, and the real engine render/input transform. */
class CameraTest {
    private static final IDGenerator TEST_IDS = new IDGenerator();

    @Test
    void trackingAndFreePanningShareStableBoundsWithoutMovingTheBody() {
        RenderableRegistry visuals = new RenderableRegistry();
        CelestialBody body = bodyAt(1000, -2000);
        visuals.add(body.renderable, true);
        Camera camera = new Camera(visuals, new WorldScale(0.025));
        Bounds bounds = camera.getFollowBounds();
        assertSame(body.renderable, camera.getFollowTarget());
        body.physicalBody.setPosition(1500, -1000);
        assertEquals(1500, camera.getX());
        assertEquals(-1000, camera.getY());

        camera.toggleFollow();
        body.physicalBody.setPosition(2000, -500);
        assertFalse(camera.isFollowing());
        assertEquals(1500, camera.getX());
        camera.pan(25, -50);
        assertEquals(1525, camera.getX());
        assertEquals(-1050, camera.getY());
        assertEquals(2000, body.physicalBody.getPosition().x);
        assertEquals(-500, body.physicalBody.getPosition().y);

        camera.toggleFollow();
        assertTrue(camera.isFollowing());
        assertSame(bounds, camera.getFollowBounds());
        assertEquals(2000f, bounds.getCenterX());
        assertEquals(-500f, bounds.getCenterY());
    }

    @Test
    void targetCyclingWrapsAndRemovalFreezesTheLastObservedPosition() {
        RenderableRegistry visuals = new RenderableRegistry();
        CelestialBody first = bodyAt(10, 0);
        CelestialBody second = bodyAt(20, 0);
        CelestialBody third = bodyAt(30, 0);
        visuals.add(first.renderable);
        visuals.add(second.renderable, true);
        visuals.add(third.renderable);
        Camera camera = new Camera(visuals, new WorldScale(1));
        assertSame(second.renderable, camera.getFollowTarget());
        camera.nextTarget();
        assertSame(third.renderable, camera.getFollowTarget());
        camera.nextTarget();
        assertSame(first.renderable, camera.getFollowTarget());
        camera.previousTarget();
        assertSame(third.renderable, camera.getFollowTarget());
        visuals.remove(third.renderable);
        assertNull(camera.getFollowTarget());
        assertEquals(30, camera.getX());
        camera.nextTarget();
        assertSame(first.renderable, camera.getFollowTarget());

        Camera empty = new Camera(new RenderableRegistry(), new WorldScale(1));
        empty.nextTarget();
        empty.previousTarget();
        empty.toggleFollow();
        empty.pan(4, 5);
        assertFalse(empty.isFollowing());
        assertEquals(4, empty.getX());
        assertEquals(5, empty.getY());
    }

    @Test
    void fractionalWheelZoomReplacesImmutableScaleAndClampsExtremes() {
        WorldScale original = new WorldScale(0.025);
        Camera camera = new Camera(new RenderableRegistry(), original);
        camera.pan(100, -200);
        camera.zoom(-2.5);
        assertNotSame(original, camera.getWorldScale());
        assertEquals(0.025, original.getPixelsPerWorldUnit());
        assertEquals(0.025 * Math.pow(1.2, 2.5), camera.getWorldScale().getPixelsPerWorldUnit(), 1e-12);
        camera.zoom(2.5);
        assertEquals(0.025, camera.getWorldScale().getPixelsPerWorldUnit(), 1e-12);
        assertEquals(100, camera.getX());
        assertEquals(-200, camera.getY());
        camera.zoom(Double.MAX_VALUE);
        assertEquals(1e-12, camera.getWorldScale().getPixelsPerWorldUnit());
        camera.zoom(-Double.MAX_VALUE);
        assertEquals(1000, camera.getWorldScale().getPixelsPerWorldUnit());
    }

    @Test
    void framePaintingAndMouseCoordinatesFollowPanZoomAndTargetChanges() throws Exception {
        SwingUtilities.invokeAndWait(new RenderingCase());
    }

    private static CelestialBody bodyAt(double x, double y) {
        return BodyFactory.planet(TEST_IDS).radius(2).position(x, y).build();
    }

    private static final class RenderingCase implements Runnable {
        @Override
        public void run() {
            RenderableRegistry visuals = new RenderableRegistry();
            CelestialBody first = bodyAt(100, 200);
            CelestialBody second = bodyAt(-200, 300);
            visuals.add(first.renderable, true);
            visuals.add(second.renderable);
            Camera camera = new Camera(visuals, new WorldScale(2));
            Frame frame = new Frame(visuals, new UIRegistry(), camera);
            Bounds stable = frame.getFollowTarget();
            WorldView view = new WorldView(frame);
            view.setSize(801, 603);
            camera.pan(10, -20);
            view.refresh();
            camera.zoom(-1);
            assertSame(camera.getWorldScale(), frame.getWorldScale());
            Position body = view.screenToWorld(376.5f, 253.5f);
            assertEquals(100f, body.getX(), 1e-4);
            assertEquals(200f, body.getY(), 1e-4);

            BufferedImage image = new BufferedImage(801, 603, BufferedImage.TYPE_INT_RGB);
            Graphics2D graphics = image.createGraphics();
            try {
                view.paint(graphics);
            } finally {
                graphics.dispose();
            }
            assertEquals(Color.BLUE.getRGB(), image.getRGB(377, 254));
            camera.nextTarget();
            view.refresh();
            assertSame(stable, frame.getFollowTarget());
            Position center = view.screenToWorld(400.5f, 301.5f);
            assertEquals(-200f, center.getX());
            assertEquals(300f, center.getY());
            assertEquals(100, first.physicalBody.getPosition().x);
            assertEquals(200, first.physicalBody.getPosition().y);
        }
    }
}
