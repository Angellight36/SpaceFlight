package com.angellight.spacegame.client.render;

import com.angellight.spacegame.client.ui.UIRegistry;
import com.angellight.spacegame.IDGenerator;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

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

/** Checks real frame layering and that entity movement cannot drag the grid along. */
class WorldGridFrameTest {
    private static final IDGenerator TEST_IDS = new IDGenerator();

    @Test
    void gridCoversPlanetsWhileShipMarkersRemainAboveItAndEntitiesCannotMoveIt() throws Exception {
        SwingUtilities.invokeAndWait(new LayerCase());
    }

    private static final class LayerCase implements Runnable {
        @Override
        public void run() {
            PhysicsRegistry physics = new PhysicsRegistry(TEST_IDS);
            RenderableRegistry visuals = new RenderableRegistry();
            // Reverse registration order deliberately: the ship must still render last.
            SpaceShip ship = new SpaceShip(physics.getIdentification(), physics, visuals).spawn();
            CelestialBody planet = BodyFactory.planet(TEST_IDS).radius(2000).build();
            visuals.add(planet.renderable);
            Camera camera = new Camera(visuals, new WorldScale(30));
            camera.pan(0, 0);
            WorldGrid grid = new WorldGrid();
            UIRegistry ui = new UIRegistry();
            ui.register(grid);
            WorldView view = new WorldView(new Frame(visuals, ui, camera));
            view.setSize(801, 603);
            BufferedImage initial = paint(view);
            assertNotEquals(Color.BLACK.getRGB(), initial.getRGB(420, 37));
            assertNotEquals(Color.BLUE.getRGB(), initial.getRGB(430, 37));
            assertEquals(Color.WHITE.getRGB(), initial.getRGB(400, 301));

            visuals.remove(planet.renderable);
            BufferedImage gridBeforeMove = paint(view);
            planet.physicalBody.setPosition(13, -7);
            ship.physicalBody.setPosition(17, 0);
            BufferedImage gridAfterMove = paint(view);
            assertArrayEquals(gridBeforeMove.getRGB(0, 37, 801, 1, null, 0, 801), gridAfterMove.getRGB(0, 37, 801, 1, null, 0, 801));
            visuals.add(planet.renderable);
            assertEquals(0, camera.getX());
            assertEquals(0, camera.getY());
            assertSame(ship.renderable, visuals.getFollowTarget());
            assertEquals(1, physics.bodies.size());
            int count = 0;
            for (@SuppressWarnings("unused") var visual : visuals) count++;
            assertEquals(2, count);

            grid.setVisible(false);
            BufferedImage hidden = paint(view);
            assertNotEquals(initial.getRGB(430, 37), hidden.getRGB(430, 37));

            grid.setVisible(true);
            camera.zoom(1);
            BufferedImage zoomed = paint(view);
            // At 25 px/m, spacing changes from 1 m to 10 m while world zero stays fixed.
            assertNotEquals(Color.BLACK.getRGB(), zoomed.getRGB(425, 37));
            assertNotEquals(Color.BLUE.getRGB(), zoomed.getRGB(650, 37));
            assertNotEquals(Color.BLUE.getRGB(), zoomed.getRGB(400, 37));

            camera.follow(ship.renderable);
            view.refresh();
            BufferedImage followingShip = paint(view);
            assertNotEquals(Color.BLACK.getRGB(), followingShip.getRGB(400, 37));
            assertNotEquals(Color.BLUE.getRGB(), followingShip.getRGB(475, 37));

            camera.follow(planet.renderable);
            view.refresh();
            BufferedImage followingPlanet = paint(view);
            assertNotEquals(Color.BLACK.getRGB(), followingPlanet.getRGB(400, 37));
            assertNotEquals(Color.BLUE.getRGB(), followingPlanet.getRGB(325, 37));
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
}
