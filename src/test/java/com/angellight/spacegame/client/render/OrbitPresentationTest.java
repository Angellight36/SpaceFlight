package com.angellight.spacegame.client.render;

import com.angellight.spacegame.GameStateProvider;
import com.angellight.spacegame.client.ui.UIRegistry;
import com.angellight.spacegame.IDGenerator;

import com.angellight.spacegame.GameInitializer;

import static org.junit.jupiter.api.Assertions.*;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.Set;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import com.angellight.engine.input.KeyboardKey;
import com.angellight.engine.input.KeyboardState;
import com.angellight.engine.input.MouseInput;
import com.angellight.engine.render.transform.WorldScale;
import com.angellight.spacegame.GameLoop;
import com.angellight.spacegame.client.camera.Camera;
import com.angellight.spacegame.client.inspection.InspectionObservation;
import com.angellight.spacegame.physics.PhysicsRegistry;
import com.angellight.spacegame.physics.Constants;
import com.angellight.spacegame.client.input.PlayerControls;
import com.angellight.spacegame.snapshot.EntitySnapshot;
import com.angellight.spacegame.snapshot.SnapshotContext;
import com.angellight.spacegame.snapshot.SnapshotGenerator;
import com.angellight.spacegame.snapshot.SnapshotVector;
import com.angellight.spacegame.world.BodyFactory;
import com.angellight.spacegame.world.SimulationEnvironment;
import com.angellight.spacegame.world.StarSystem;
import com.angellight.spacegame.world.Universe;

class OrbitPresentationTest {
    private static final IDGenerator TEST_IDS = new IDGenerator();

    @Test
    void overlayAndHudShareExactlyOneObservationThroughoutAPaint() {
        PhysicsRegistry registry = new PhysicsRegistry(new IDGenerator());
        RenderableRegistry visuals = new RenderableRegistry();
        GameLoop loop = new GameLoop(new GameStateProvider(GameInitializer.create(registry.getIdentification(), registry, SimulationEnvironment.SINGLE_PLANET)), 1, visuals, new UIRegistry(), new PlayerControls(), GameLoop.PHYSICS_SUBSTEPS);
        CountingSource source = new CountingSource(loop.getPlayerSnapshot());
        Camera camera = new Camera(visuals, new WorldScale(0.001));
        UIRegistry ui = new UIRegistry();
        InspectionObservation observation = new InspectionObservation(source);
        ui.register(observation);
        ui.register(new OrbitOverlay(observation));
        ui.register(new PhysicsHud(observation));
        Frame frame = new Frame(visuals, ui, camera);
        frame.getFrame();

        source.value = null;
        BufferedImage world = new BufferedImage(800, 600, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = worldGraphics(world, 0.001);
        try {
            frame.draw(graphics, 500000.5, 0);
        } finally { graphics.dispose(); }

        BufferedImage hud = new BufferedImage(800, 600, BufferedImage.TYPE_INT_RGB);
        Graphics2D overlayGraphics = hud.createGraphics();
        try {
            frame.drawOverlay(overlayGraphics, 800, 600);
        } finally { overlayGraphics.dispose(); }
        assertEquals(1, source.reads);
        assertSame(source.initial, observation.get());
        assertTrue(nonBlack(hud, 442, 210, 346, 378) > 100);

        frame.getFrame();
        assertEquals(2, source.reads);
        assertNull(observation.get());
        BufferedImage unannotated = new BufferedImage(800, 600, BufferedImage.TYPE_INT_RGB);
        Graphics2D nextGraphics = worldGraphics(unannotated, 0.001);
        try {
            frame.draw(nextGraphics, 500000.5, 0);
        } finally { nextGraphics.dispose(); }
        assertFalse(java.util.Arrays.equals(world.getRGB(0, 0, 800, 600, null, 0, 800), unannotated.getRGB(0, 0, 800, 600, null, 0, 800)),
                "The orbit must still use the captured observation during the first paint");
    }

    @Test
    void apsisLabelsStayUprightAndPixelBoundedAtDifferentZooms() {
        PhysicsRegistry registry = new PhysicsRegistry(TEST_IDS);
        RenderableRegistry visuals = new RenderableRegistry();
        Universe universe = new Universe(TEST_IDS);
        StarSystem system = new StarSystem(registry.getIdentification(), registry, visuals);
        universe.starSystems.add(system);
        var primary = BodyFactory.forSystem(system.getIdentification(), system).planet().mass(100 / Constants.GravitationalConstant).radius(1).position(1e12, -1e12).spawn();
        var inspected = BodyFactory.forSystem(system.getIdentification(), system).asteroid().mass(1e-12).radius(0.1).position(1e12 + 10, -1e12).velocity(0, Math.sqrt(15)).spawn();
        SnapshotGenerator generator = new SnapshotGenerator();
        generator.publish(registry, universe, null, SnapshotVector.ZERO, new SnapshotContext(1, 1, 1, "test"));
        EntitySnapshot snapshot = generator.snapshotOf(inspected.physicalBody).orElseThrow();
        primary.physicalBody.setPosition(0, 0);
        OrbitOverlay orbit = new OrbitOverlay(new CountingSource(snapshot));
        BufferedImage image = paintOrbit(orbit, 1e12, -1e12, 10);
        assertNotEquals(Color.BLACK.getRGB(), image.getRGB(494, 300));
        assertNotEquals(Color.BLACK.getRGB(), image.getRGB(94, 300));
        assertTrue(nonBlack(image, 106, 278, 100, 14) > 10, "Apoapsis altitude label above its marker");
        assertTrue(nonBlack(image, 508, 278, 100, 14) > 10, "Periapsis altitude label above its marker");

        // The periapsis is at the same screen position in both views.
        BufferedImage zoomed = paintOrbit(orbit, 1e12 + 5, -1e12, 20);
        assertArrayEquals(image.getRGB(508, 278, 100, 14, null, 0, 100), zoomed.getRGB(508, 278, 100, 14, null, 0, 100));
    }

    private static BufferedImage paintOrbit(OrbitOverlay orbit, double cameraX, double cameraY, double scale) {
        BufferedImage image = new BufferedImage(800, 600, BufferedImage.TYPE_INT_RGB);
        Graphics2D drawing = worldGraphics(image, scale);
        try {
            orbit.drawWorld(drawing, cameraX, cameraY, new WorldScale(scale));
            orbit.drawWorldAnnotations(drawing, cameraX, cameraY, new WorldScale(scale));
        } finally { drawing.dispose(); }
        return image;
    }

    private static Graphics2D worldGraphics(BufferedImage image, double scale) {
        Graphics2D drawing = image.createGraphics();
        drawing.setClip(0, 0, image.getWidth(), image.getHeight());
        drawing.translate(image.getWidth() / 2d, image.getHeight() / 2d);
        drawing.scale(scale, -scale);
        return drawing;
    }

    @Test
    void boundAndSurfaceIntersectingPathsAreVisuallyDistinct() {
        for (double speedSquaredFactor : new double[] {0.6, 1}) {
            GameLoop loop = new GameLoop(new GameStateProvider(GameInitializer.create(SimulationEnvironment.SINGLE_PLANET)), 1, new RenderableRegistry(), new UIRegistry(), new PlayerControls(), GameLoop.PHYSICS_SUBSTEPS);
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
                new OrbitOverlay(new CountingSource(loop.getPlayerSnapshot())).drawWorld(drawing, 0, 0, new WorldScale(0.00025));
            } finally { drawing.dispose(); }
            int colored = 0;
            for (int rgb : image.getRGB(0, 0, 800, 600, null, 0, 800)) {
                Color color = new Color(rgb);
                if (speedSquaredFactor < 1 ? color.getRed() > 1.5 * color.getGreen() : color.getGreen() > 1.5 * color.getRed()) {
                    colored++;
                }
            }
            assertTrue(colored > 200, "Orbit path must distinguish collision prediction from bound clearance");
        }
    }

    @Test
    void emptySpaceHasNoInventedOrbitOrMarkers() {
        GameLoop loop = new GameLoop(new GameStateProvider(GameInitializer.create(SimulationEnvironment.EMPTY_SPACE)), 1, new RenderableRegistry(), new UIRegistry(), new PlayerControls(), GameLoop.PHYSICS_SUBSTEPS);
        OrbitOverlay orbit = new OrbitOverlay(new CountingSource(loop.getPlayerSnapshot()));
        BufferedImage image = new BufferedImage(800, 600, BufferedImage.TYPE_INT_RGB);
        Graphics2D drawing = image.createGraphics();
        try {
            drawing.setClip(0, 0, 800, 600);
            orbit.drawWorld(drawing, 0, 0, new WorldScale(64));
            orbit.drawWorldAnnotations(drawing, 0, 0, new WorldScale(64));
            orbit.drawScreen(drawing, 800, 600);
        } finally { drawing.dispose(); }
        assertEquals(0, nonBlack(image, 0, 0, 800, 600));
    }

    @Test
    void landedOverlayLabelsItsBallisticProjectionAndCurrentSurfaceGap() {
        GameLoop loop = new GameLoop(new GameStateProvider(GameInitializer.create(SimulationEnvironment.SINGLE_PLANET)), 1, new RenderableRegistry(), new UIRegistry(), new PlayerControls(), GameLoop.PHYSICS_SUBSTEPS);
        OrbitOverlay orbit = new OrbitOverlay(new CountingSource(loop.getPlayerSnapshot()));
        var messages = orbit.screenMessages();
        assertTrue(messages.get(0).contains("BALLISTIC TWO-BODY"));
        assertTrue(messages.size() >= 3);
        assertTrue(messages.get(1).startsWith("Current signed collider gap:"));
        assertTrue(messages.get(2).startsWith("Near surface:"));
    }

    @Test
    void heldOTogglesOncePerPress() {
        OrbitOverlay orbit = new OrbitOverlay(new CountingSource(null));
        OrbitControls controls = new OrbitControls(orbit);
        KeyboardState keyboard = new KeyboardState();
        keyboard.setDown(KeyboardKey.O, true);
        controls.update(keyboard);
        controls.update(keyboard);
        assertFalse(orbit.isVisible());
        keyboard.setDown(KeyboardKey.O, false);
        controls.update(keyboard);
        keyboard.setDown(KeyboardKey.O, true);
        controls.update(keyboard);
        assertTrue(orbit.isVisible());
    }

    private static int nonBlack(BufferedImage image, int x, int y, int width, int height) {
        int count = 0;
        for (int color : image.getRGB(x, y, width, height, null, 0, width)) if (color != Color.BLACK.getRGB()) {
            count++;
        }
        return count;
    }

    private static final class CountingSource implements Supplier<EntitySnapshot> {
        private final EntitySnapshot initial;
        private EntitySnapshot value;
        private int reads;
        private CountingSource(EntitySnapshot initial) { this.initial = initial; value = initial; }
        @Override public EntitySnapshot get() { reads++; return value; }
    }

}
