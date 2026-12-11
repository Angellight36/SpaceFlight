package com.angellight.spacegame.client.render;

import com.angellight.spacegame.client.ui.UIRegistry;
import com.angellight.spacegame.IDGenerator;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;

import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;

import com.angellight.engine.geometry.Position;
import com.angellight.engine.render.transform.WorldScale;
import com.angellight.engine.window.backend.swing.WorldView;
import com.angellight.spacegame.client.camera.Camera;
import com.angellight.spacegame.physics.PhysicsRegistry;
import com.angellight.spacegame.ship.SpaceShip;
import com.angellight.spacegame.world.BodyFactory;
import com.angellight.spacegame.world.CelestialBody;

/** Checks astronomical-coordinate circles, ship markers, camera following, and inverse mouse coordinates. */
class RenderingPrecisionTest {
    private static final IDGenerator TEST_IDS = new IDGenerator();

    @Test
    void translatedSceneKeepsItsPixelsThroughPanZoomAndTargetChanges() throws Exception {
        SwingUtilities.invokeAndWait(new PrecisionCase());
    }

    private static final class PrecisionCase implements Runnable {
        @Override
        public void run() {
            Scene near = new Scene(0, 0);
            Scene far = new Scene(1e12, -1e12);
            BufferedImage initial = assertSamePaintingAndCoordinates(near, far);
            assertEquals(Color.WHITE.getRGB(), initial.getRGB(400, 301));
            assertEquals(Color.BLUE.getRGB(), initial.getRGB(656, 171));
            near.camera.pan(0.375, -0.625);
            far.camera.pan(0.375, -0.625);
            near.view.refresh();
            far.view.refresh();
            assertSamePaintingAndCoordinates(near, far);
            near.camera.zoom(-1);
            far.camera.zoom(-1);
            assertSamePaintingAndCoordinates(near, far);
            near.camera.nextTarget();
            far.camera.nextTarget();
            near.view.refresh();
            far.view.refresh();
            assertSamePaintingAndCoordinates(near, far);
        }
    }

    private static BufferedImage assertSamePaintingAndCoordinates(Scene near, Scene far) {
        BufferedImage expected = paint(near.view);
        BufferedImage actual = paint(far.view);
        assertArrayEquals(expected.getRGB(0, 0, 801, 603, null, 0, 801), actual.getRGB(0, 0, 801, 603, null, 0, 801));
        for (Scene scene : new Scene[] { near, far }) {
            assertEquals(scene.camera.getX(), scene.camera.getFollowBounds().getCenterXDouble());
            assertEquals(scene.camera.getY(), scene.camera.getFollowBounds().getCenterYDouble());
            Position mouse = scene.view.screenToWorld(423.5f, 281.5f);
            double scale = scene.camera.getWorldScale().getPixelsPerWorldUnit();
            assertEquals(scene.camera.getX() + 23 / scale, mouse.getXDouble());
            assertEquals(scene.camera.getY() + 20 / scale, mouse.getYDouble());
        }
        return actual;
    }

    private static BufferedImage paint(WorldView view) {
        BufferedImage image = new BufferedImage(801, 603, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        try {
            view.paint(graphics);
        } finally {
            graphics.dispose();
        }
        return image;
    }

    private static final class Scene {
        private final Camera camera;
        private final WorldView view;

        private Scene(double originX, double originY) {
            RenderableRegistry visuals = new RenderableRegistry();
            CelestialBody body = BodyFactory.planet(TEST_IDS).radius(1.5).position(originX + 32.25, originY + 16.75).build();
            visuals.add(body.renderable);
            SpaceShip ship = new SpaceShip(TEST_IDS, new PhysicsRegistry(TEST_IDS), visuals).spawn();
            ship.physicalBody.setPosition(originX + 0.25, originY + 0.5);
            camera = new Camera(visuals, new WorldScale(8));
            view = new WorldView(new Frame(visuals, new UIRegistry(), camera));
            view.setSize(801, 603);
        }
    }
}
