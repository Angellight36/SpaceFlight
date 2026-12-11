package com.angellight.spacegame.client.render;

import com.angellight.spacegame.client.ui.UIRegistry;
import com.angellight.spacegame.IDGenerator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;

import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;

import com.angellight.engine.render.transform.WorldScale;
import com.angellight.engine.window.backend.swing.WorldView;
import com.angellight.spacegame.client.camera.Camera;
import com.angellight.spacegame.physics.PhysicsRegistry;
import com.angellight.spacegame.ship.SpaceShip;
import com.angellight.spacegame.world.BodyFactory;
import com.angellight.spacegame.world.CelestialBody;

/** Reproduces the former visible surface gap through Frame and the selected Engine binary, without advancing physics. */
class SurfaceRenderingTest {
    private static final IDGenerator TEST_IDS = new IDGenerator();

    @Test
    void closeZoomMatchesTrueCircleAcrossAnglesAndAstronomicalCoordinates() throws Exception {
        SwingUtilities.invokeAndWait(new SurfaceCases());
    }

    @Test
    void nonFloatRadiusReachesTheRendererWithoutTruncation() throws Exception {
        SwingUtilities.invokeAndWait(new FractionalRadiusCase());
    }

    private static final class SurfaceCases implements Runnable {
        @Override
        public void run() {
            for (double origin : new double[] {0, 1e8, 1e12}) {
                for (double scale : new double[] {32, 276, 1000}) {
                    for (double angle : new double[] {0, 0.0001, 0.001, 0.003, 0.01, 0.25, Math.PI / 4, 1.8, 3.4, 5.9}) {
                        Scene scene = new Scene(origin, 500000, scale, angle);
                        scene.assertCircleCoverage();
                        if (scale == 276 && angle <= 0.01) {
                            scene.assertNoVisibleContactGap();
                        }
                    }
                }
            }
        }
    }

    private static final class FractionalRadiusCase implements Runnable {
        @Override
        public void run() {
            // float(500000.013) is 500000, which used to lose 13 screen pixels at this zoom.
            Scene scene = new Scene(1e12, 500000.013, 1000, 0.001);
            assertEquals(500000.013, scene.planet.renderable.getRadius());
            scene.assertCircleCoverage();
        }
    }

    private static final class Scene {
        private final CelestialBody planet;
        private final SpaceShip ship;
        private final RenderableRegistry visuals = new RenderableRegistry();
        private final Camera camera;
        private final WorldView view;
        private final double scale;

        private Scene(double origin, double radius, double scale, double angle) {
            this.scale = scale;
            planet = BodyFactory.planet(TEST_IDS).radius(radius).position(origin, -origin).build();
            visuals.add(planet.renderable);
            ship = new SpaceShip(TEST_IDS, new PhysicsRegistry(TEST_IDS), visuals).spawn();
            ship.physicalBody.setPosition(origin + (radius + 0.5) * Math.cos(angle), -origin + (radius + 0.5) * Math.sin(angle));
            camera = new Camera(visuals, new WorldScale(scale));
            view = new WorldView(new Frame(visuals, new UIRegistry(), camera));
            view.setSize(1200, 1200);
        }

        private void assertCircleCoverage() {
            // Keep the same camera but expose the body's surface without ship occlusion.
            camera.pan(0, 0);
            visuals.remove(ship.renderable);
            view.refresh();
            BufferedImage image = paint();
            double centerX = planet.physicalBody.getPositionRef().x - camera.getX();
            double centerY = planet.physicalBody.getPositionRef().y - camera.getY();
            for (int y = 0; y < 1200; y += 13) {
                for (int x = 0; x < 1200; x += 13) {
                    double worldX = (x + 0.5 - 600) / scale;
                    double worldY = (600 - y - 0.5) / scale;
                    double distancePixels = (Math.hypot(worldX - centerX, worldY - centerY) - planet.getRadius()) * scale;
                    if (Math.abs(distancePixels) > 1) {
                        if (distancePixels < 0) {
                            assertTrue(image.getRGB(x, y) != Color.BLACK.getRGB(), "Planet surface is missing at zoom " + scale + ", pixel " + x + "," + y);
                        }
                        else {
                            assertEquals(Color.BLACK.getRGB(), image.getRGB(x, y), "Circle leaked outside its boundary at zoom " + scale + ", pixel " + x + "," + y);
                        }
                    }
                }
            }
            visuals.add(ship.renderable);
        }

        private void assertNoVisibleContactGap() {
            BufferedImage image = paint();
            int lastBlue = -1;
            int firstShip = 1200;
            for (int x = 0; x < 1200; x++) {
                if (image.getRGB(x, 600) == Color.BLUE.getRGB()) {
                    lastBlue = x;
                }
                if (image.getRGB(x, 600) == Color.ORANGE.getRGB()) {
                    firstShip = Math.min(firstShip, x);
                }
            }
            assertTrue(lastBlue >= 0 && firstShip < 1200);
            assertTrue(firstShip - lastBlue - 1 <= 1, "Contact acquired a visible gap of " + (firstShip - lastBlue - 1) + " pixels");
        }

        private BufferedImage paint() {
            BufferedImage image = new BufferedImage(1200, 1200, BufferedImage.TYPE_INT_RGB);
            Graphics2D graphics = image.createGraphics();
            try {
                view.paint(graphics);
            } finally {
                graphics.dispose();
            }
            return image;
        }
    }
}
