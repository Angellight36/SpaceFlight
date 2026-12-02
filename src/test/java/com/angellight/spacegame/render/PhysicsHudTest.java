package com.angellight.spacegame.render;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.Set;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import com.angellight.engine.input.KeyboardState;
import com.angellight.engine.input.MouseInput;
import com.angellight.engine.render.transform.WorldScale;
import com.angellight.engine.window.backend.swing.WorldView;
import com.angellight.spacegame.GameLoop;
import com.angellight.spacegame.camera.Camera;
import com.angellight.spacegame.math.Vec2;
import com.angellight.spacegame.physics.PhysicsRegistry;
import com.angellight.spacegame.physics.PhysicalBody;
import com.angellight.spacegame.ship.SpaceShipControls;
import com.angellight.spacegame.ship.SpaceShipIntent;
import com.angellight.spacegame.ship.SpaceShipView;
import com.angellight.spacegame.world.SimulationEnvironment;
import com.angellight.spacegame.world.CelestialBody;

/** Protects a fixed pixel-space display consuming shared immutable observations without advancing simulation. */
class PhysicsHudTest {
    @Test
    void generatedPlanetEnvironmentsStartWithZeroRelativeMotionAndSurfaceSeparation() {
        for (SimulationEnvironment environment : new SimulationEnvironment[] {SimulationEnvironment.SOLAR_SYSTEM, SimulationEnvironment.SINGLE_PLANET}) {
            GameLoop loop = new GameLoop(new PhysicsRegistry(), new RenderableRegistry(), new FixedControls(), environment);
            CelestialBody nearest = loop.getNearestCelestialBody();
            assertEquals(CelestialBody.Kind.PLANET, nearest.getKind());
            var orbit = loop.getPlayerSnapshot().nearestOrbit().orElseThrow();
            assertEquals(0, orbit.prediction().relativeVelocity().x());
            assertEquals(0, orbit.prediction().relativeVelocity().y());
            assertEquals(0, orbit.surfaceSeparation().orElseThrow());
        }
    }

    @Test
    void forceDisplayStaysBottomRightThroughCameraChangesWithoutAdvancingPhysics() throws Exception {
        SwingUtilities.invokeAndWait(new HudCase());
    }
    private static final class HudCase implements Runnable {
        @Override
        public void run() {
            RenderableRegistry visuals = new RenderableRegistry();
            GameLoop loop = new GameLoop(new PhysicsRegistry(), visuals, new FixedControls(), SimulationEnvironment.EMPTY_SPACE);
            loop.step(0.1, new KeyboardState(), new MouseInput(false, 0, 0, Set.of()));
            Camera camera = new Camera(visuals, new WorldScale(64));
            WorldGrid grid = new WorldGrid();
            grid.setVisible(false);
            WorldView view = new WorldView(new Frame(visuals, camera, grid, new PhysicsHud(loop)));
            view.setSize(800, 600);
            Vec2 position = loop.getPlayer().physicalBody.getPosition();
            double omega = loop.getPlayer().physicalBody.getAngularVelocity();
            BufferedImage first = paint(view);
            assertEquals(Color.ORANGE.getRGB(), first.getRGB(518, 256));
            camera.pan(1000000, -1000000);
            camera.zoom(-4);
            view.refresh();
            BufferedImage second = paint(view);
            assertArrayEquals(first.getRGB(442, 210, 346, 378, null, 0, 346), second.getRGB(442, 210, 346, 378, null, 0, 346));
            assertEquals(position.x, loop.getPlayer().physicalBody.getPosition().x);
            assertEquals(position.y, loop.getPlayer().physicalBody.getPosition().y);
            assertEquals(omega, loop.getPlayer().physicalBody.getAngularVelocity());
            assertEquals(0.5, loop.getPlayerForce().y);
            loop.getPlayerForce().y = 999;
            assertEquals(0.5, loop.getPlayerForce().y);
        }
    }
    private static final class FixedControls implements SpaceShipControls {
        @Override
        public SpaceShipIntent collectIntent(KeyboardState keyboard, MouseInput mouse, SpaceShipView ship) {
            return new SpaceShipIntent(new Vec2(0, 0.5), new Vec2(1, 0));
        }
    }
    private static BufferedImage paint(WorldView view) {
        BufferedImage image = new BufferedImage(view.getWidth(), view.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        try {
            view.paint(graphics);
        } finally {
            graphics.dispose();
        }
        return image;
    }
}
