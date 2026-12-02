package com.angellight.spacegame.render;

import static org.junit.jupiter.api.Assertions.*;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.Set;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import com.angellight.engine.AlwaysRun;
import com.angellight.engine.RunCondition;
import com.angellight.engine.SimulationLoop;
import com.angellight.engine.input.KeyboardKey;
import com.angellight.engine.input.KeyboardState;
import com.angellight.engine.input.MouseInput;
import com.angellight.engine.render.transform.WorldScale;
import com.angellight.spacegame.GameLoop;
import com.angellight.spacegame.camera.Camera;
import com.angellight.spacegame.physics.PhysicsRegistry;
import com.angellight.spacegame.physics.Constants;
import com.angellight.spacegame.ship.PlayerControls;
import com.angellight.spacegame.snapshot.EntitySnapshot;
import com.angellight.spacegame.snapshot.SnapshotContext;
import com.angellight.spacegame.snapshot.SnapshotGenerator;
import com.angellight.spacegame.snapshot.SnapshotVector;
import com.angellight.spacegame.world.BodyFactory;
import com.angellight.spacegame.world.SimulationEnvironment;
import com.angellight.spacegame.world.StarSystem;
import com.angellight.spacegame.world.Universe;

class OrbitPresentationTest {
    @Test
    void overlayAndHudShareExactlyOneObservationThroughoutAPaint() {
        PhysicsRegistry registry = new PhysicsRegistry();
        RenderableRegistry visuals = new RenderableRegistry();
        GameLoop loop = new GameLoop(registry, visuals, new PlayerControls(), SimulationEnvironment.SINGLE_PLANET);
        CountingSource source = new CountingSource(loop.getPlayerSnapshot());
        Camera camera = new Camera(visuals, new WorldScale(0.001));
        WorldGrid grid = new WorldGrid();
        grid.setVisible(false);
        Frame frame = new Frame(visuals, camera, grid, new PhysicsHud(source), new OrbitOverlay());
        frame.getFrame();
        BufferedImage image = new BufferedImage(800, 600, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        try {
            graphics.setClip(0, 0, 800, 600);
            graphics.translate(400, 300);
            graphics.scale(0.001, -0.001);
            frame.draw(graphics, 500000.5, 0);
        } finally { graphics.dispose(); }
        loop.step(0.01, new KeyboardState(), new MouseInput(false, 0, 0, Set.of()));
        source.value = loop.getPlayerSnapshot();
        BufferedImage overlay = new BufferedImage(800, 600, BufferedImage.TYPE_INT_RGB);
        Graphics2D overlayGraphics = overlay.createGraphics();
        try {
            frame.drawOverlay(overlayGraphics, 800, 600);
            assertEquals(1, source.reads);
            BufferedImage expected = new BufferedImage(800, 600, BufferedImage.TYPE_INT_RGB);
            Graphics2D expectedGraphics = expected.createGraphics();
            try {
                new OrbitOverlay().drawAnnotations(expectedGraphics, 800, 600, 500000.5, 0, camera.getWorldScale(), source.initial);
                new PhysicsHud(source).draw(expectedGraphics, 800, 600, source.initial);
            }
            finally { expectedGraphics.dispose(); }
            assertArrayEquals(expected.getRGB(442, 210, 346, 378, null, 0, 346), overlay.getRGB(442, 210, 346, 378, null, 0, 346));
            frame.getFrame();
            assertEquals(2, source.reads);
        } finally { overlayGraphics.dispose(); }
    }

    @Test
    void apsisMarkersUseFrozenReferenceCoordinatesAndLabelsInPixels() {
        PhysicsRegistry registry = new PhysicsRegistry();
        RenderableRegistry visuals = new RenderableRegistry();
        Universe universe = new Universe();
        StarSystem system = new StarSystem(registry, visuals);
        universe.starSystems.add(system);
        var primary = BodyFactory.forSystem(system).planet().mass(100 / Constants.GravitationalConstant).radius(1).position(1e12, -1e12).spawn();
        var inspected = BodyFactory.forSystem(system).asteroid().mass(1e-12).radius(0.1).position(1e12 + 10, -1e12).velocity(0, Math.sqrt(15)).spawn();
        SnapshotGenerator generator = new SnapshotGenerator();
        generator.publish(registry, universe, null, SnapshotVector.ZERO, new SnapshotContext(1, 1, 1, "test"));
        EntitySnapshot snapshot = generator.snapshotOf(inspected.physicalBody).orElseThrow();
        primary.physicalBody.setPosition(0, 0);
        OrbitOverlay orbit = new OrbitOverlay();
        BufferedImage image = new BufferedImage(800, 600, BufferedImage.TYPE_INT_RGB);
        Graphics2D drawing = image.createGraphics();
        try { orbit.drawAnnotations(drawing, 800, 600, 1e12, -1e12, new WorldScale(10), snapshot); }
        finally { drawing.dispose(); }
        assertNotEquals(Color.BLACK.getRGB(), image.getRGB(494, 300));
        assertNotEquals(Color.BLACK.getRGB(), image.getRGB(94, 300));
        assertTrue(nonBlack(image, 90, 270, 120, 25) > 10, "Apoapsis altitude label");
        assertTrue(nonBlack(image, 490, 270, 120, 25) > 10, "Periapsis altitude label");
    }

    @Test
    void boundAndSurfaceIntersectingPathsAreVisuallyDistinct() {
        for (double speedSquaredFactor : new double[] {0.6, 1}) {
            GameLoop loop = new GameLoop(new PhysicsRegistry(), new RenderableRegistry(), new PlayerControls(), SimulationEnvironment.SINGLE_PLANET);
            double mu = Constants.GravitationalConstant * (loop.getNearestCelestialBody().physicalBody.getMass() + loop.getPlayer().physicalBody.getMass());
            loop.getPlayer().physicalBody.setPosition(1e6, 0);
            loop.getPlayer().physicalBody.setVelocity(0, Math.sqrt(mu / 1e6 * speedSquaredFactor));
            loop.step(0.001, new KeyboardState(), new MouseInput(false, 0, 0, Set.of()));
            BufferedImage image = new BufferedImage(800, 600, BufferedImage.TYPE_INT_RGB);
            Graphics2D drawing = image.createGraphics();
            try {
                drawing.setClip(0, 0, 800, 600);
                drawing.translate(400, 300);
                drawing.scale(0.00025, -0.00025);
                new OrbitOverlay().draw(drawing, 0, 0, new WorldScale(0.00025), loop.getPlayerSnapshot());
            } finally { drawing.dispose(); }
            int colored = 0;
            for (int rgb : image.getRGB(0, 0, 800, 600, null, 0, 800)) {
                Color color = new Color(rgb);
                if (speedSquaredFactor < 1 ? color.getRed() > 1.5 * color.getGreen() : color.getGreen() > 1.5 * color.getRed()) colored++;
            }
            assertTrue(colored > 200, "Orbit path must distinguish collision prediction from bound clearance");
        }
    }

    @Test
    void emptySpaceHasNoInventedOrbitOrMarkers() {
        GameLoop loop = new GameLoop(new PhysicsRegistry(), new RenderableRegistry(), new PlayerControls(), SimulationEnvironment.EMPTY_SPACE);
        OrbitOverlay orbit = new OrbitOverlay();
        BufferedImage image = new BufferedImage(800, 600, BufferedImage.TYPE_INT_RGB);
        Graphics2D drawing = image.createGraphics();
        try {
            drawing.setClip(0, 0, 800, 600);
            orbit.draw(drawing, 0, 0, new WorldScale(64), loop.getPlayerSnapshot());
            orbit.drawAnnotations(drawing, 800, 600, 0, 0, new WorldScale(64), loop.getPlayerSnapshot());
        } finally { drawing.dispose(); }
        assertEquals(0, nonBlack(image, 0, 0, 800, 600));
    }

    @Test
    void heldOTogglesOnceAndForwardsOriginalInputDurationAndRunCondition() {
        OrbitOverlay orbit = new OrbitOverlay();
        RecordingSimulation simulation = new RecordingSimulation();
        OrbitControls controls = new OrbitControls(orbit, simulation);
        KeyboardState keyboard = new KeyboardState();
        MouseInput mouse = new MouseInput(false, 0, 0, Set.of());
        keyboard.setDown(KeyboardKey.O, true);
        controls.step(0.25, keyboard, mouse);
        controls.step(0.25, keyboard, mouse);
        assertFalse(orbit.isVisible());
        keyboard.setDown(KeyboardKey.O, false);
        controls.step(0.25, keyboard, mouse);
        keyboard.setDown(KeyboardKey.O, true);
        controls.step(0.25, keyboard, mouse);
        assertTrue(orbit.isVisible());
        assertEquals(4, simulation.steps);
        assertEquals(0.25, simulation.seconds);
        assertSame(keyboard, simulation.keyboard);
        assertSame(mouse, simulation.mouse);
        assertSame(simulation.condition, controls.getRunCondition());
    }

    private static int nonBlack(BufferedImage image, int x, int y, int width, int height) {
        int count = 0;
        for (int color : image.getRGB(x, y, width, height, null, 0, width)) if (color != Color.BLACK.getRGB()) count++;
        return count;
    }

    private static final class CountingSource implements Supplier<EntitySnapshot> {
        private final EntitySnapshot initial;
        private EntitySnapshot value;
        private int reads;
        private CountingSource(EntitySnapshot initial) { this.initial = initial; value = initial; }
        @Override public EntitySnapshot get() { reads++; return value; }
    }

    private static final class RecordingSimulation implements SimulationLoop {
        private final RunCondition condition = new AlwaysRun();
        private int steps;
        private double seconds;
        private KeyboardState keyboard;
        private MouseInput mouse;
        @Override public void step(double seconds, KeyboardState keyboard, MouseInput mouse) { steps++; this.seconds = seconds; this.keyboard = keyboard; this.mouse = mouse; }
        @Override public RunCondition getRunCondition() { return condition; }
    }
}
