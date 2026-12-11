package com.angellight.spacegame.client.render;

import com.angellight.spacegame.client.ui.UIRegistry;
import com.angellight.spacegame.IDGenerator;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;

import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;

import com.angellight.engine.render.transform.WorldScale;
import com.angellight.engine.window.backend.swing.WorldView;
import com.angellight.spacegame.client.camera.Camera;
import com.angellight.spacegame.math.Angle2D;
import com.angellight.spacegame.physics.PhysicalBody;
import com.angellight.spacegame.physics.PhysicsRegistry;
import com.angellight.spacegame.ship.SpaceShip;

/** Checks stable heading references and visible, camera-relative direction lines without angular simulation. */
class ShipHeadingRenderingTest {
    private static final IDGenerator TEST_IDS = new IDGenerator();

    @Test
    void settingHeadingPreservesLiveReferencesAndCopiesTheSuppliedDirection() {
        PhysicalBody body = new PhysicalBody(TEST_IDS, 1);
        Angle2D reference = body.getHeadingRef();
        Angle2D requested = new Angle2D(Math.PI / 2);
        body.setHeading(requested);
        assertSame(reference, body.getHeadingRef());
        assertEquals(0, reference.getCos(), 1e-12);
        assertEquals(1, reference.getSin(), 1e-12);
        requested.setAngle(Math.PI);
        body.getHeading().setAngle(0);
        assertEquals(0, reference.getCos(), 1e-12);
        assertEquals(1, reference.getSin(), 1e-12);
    }

    @Test
    void headingLineFollowsBothHeadingApisAtOrbitalZoomAndAstronomicalCoordinates() throws Exception {
        SwingUtilities.invokeAndWait(new HeadingCase());
    }

    private static final class HeadingCase implements Runnable {
        @Override
        public void run() {
            int[][] directions = { { 1, 0 }, { 0, -1 }, { -1, 0 }, { 0, 1 } };
            for (double scale : new double[] { 4e-6, 32 }) {
                Scene near = new Scene(scale, 0, 0);
                Scene far = new Scene(scale, 1e12 + 0.25, -1e12 + 0.5);
                Angle2D nearReference = near.ship.physicalBody.getHeadingRef();
                Angle2D farReference = far.ship.physicalBody.getHeadingRef();
                int sampleDistance = (int) Math.round(Math.max(8, scale) * 0.375);
                for (int direction = 0; direction < directions.length; direction++) {
                    if (direction % 2 == 0) {
                        near.ship.physicalBody.setHeading(new Angle2D(direction * Math.PI / 2));
                        far.ship.physicalBody.setHeading(new Angle2D(direction * Math.PI / 2));
                    } else {
                        nearReference.setAngle(direction * Math.PI / 2);
                        farReference.setAngle(direction * Math.PI / 2);
                    }
                    BufferedImage expected = paint(near.view);
                    BufferedImage actual = paint(far.view);
                    assertArrayEquals(expected.getRGB(0, 0, 801, 603, null, 0, 801), actual.getRGB(0, 0, 801, 603, null, 0, 801));
                    for (int sample = 0; sample < directions.length; sample++) {
                        int x = 400 + sampleDistance * directions[sample][0];
                        int y = 301 + sampleDistance * directions[sample][1];
                        int color = sample == direction ? Color.WHITE.getRGB() : Color.ORANGE.getRGB();
                        assertEquals(color, actual.getRGB(x, y));
                    }
                    assertEquals(Color.WHITE.getRGB(), actual.getRGB(400, 301));
                }
            }
        }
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
        private final SpaceShip ship;
        private final WorldView view;

        private Scene(double scale, double x, double y) {
            RenderableRegistry visuals = new RenderableRegistry();
            ship = new SpaceShip(TEST_IDS, new PhysicsRegistry(TEST_IDS), visuals).spawn();
            ship.physicalBody.setPosition(x, y);
            Camera camera = new Camera(visuals, new WorldScale(scale));
            view = new WorldView(new Frame(visuals, new UIRegistry(), camera));
            view.setSize(801, 603);
        }
    }
}
