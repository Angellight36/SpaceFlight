package com.angellight.spacegame.render;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.angellight.engine.render.Renderable;
import com.angellight.engine.render.transform.WorldScale;
import com.angellight.spacegame.GameInitializer;
import com.angellight.spacegame.camera.Camera;
import com.angellight.spacegame.math.Angle2D;
import com.angellight.spacegame.snapshot.CelestialSnapshot;
import com.angellight.spacegame.snapshot.EntitySnapshot;
import com.angellight.spacegame.snapshot.SnapshotContext;
import com.angellight.spacegame.snapshot.SnapshotGenerator;
import com.angellight.spacegame.snapshot.VisualSnapshot;
import com.angellight.spacegame.ui.UIRegistry;
import com.angellight.spacegame.world.CelestialBody;
import com.angellight.spacegame.world.SimulationEnvironment;

/** Verifies published celestial appearance reaches the gameplay frame's textured-body renderer. */
class SnapshotPlanetRenderingIntegrationTest {
    private static final int IMAGE_SIZE = 240;
    private static final double SCREEN_RADIUS_PIXELS = 90;

    @Test
    void generatedCelestialSnapshotRendersHeadingLockedBandsThroughTheGameplayFrame() {
        var state = GameInitializer.createWorld(SimulationEnvironment.SINGLE_PLANET);
        CelestialBody planet = firstPlanet(state);
        planet.physicalBody.setHeading(new Angle2D(0));

        SnapshotGenerator generator = new SnapshotGenerator();
        SnapshotContext initialContext = new SnapshotContext(1, 0, 1, "single-planet");
        generator.publish(state, Map.of(), initialContext);
        EntitySnapshot initialSnapshot = snapshotFor(generator.snapshots(), planet.getID());
        assertTrue(initialSnapshot.component(CelestialSnapshot.class).isPresent());
        assertTrue(initialSnapshot.component(VisualSnapshot.class).isPresent());

        RenderableRegistry registry = new RenderableRegistry();
        SnapshotPresentation presentation = new SnapshotPresentation(registry);
        presentation.apply(List.of(initialSnapshot));
        Renderable planetVisual = presentation.find(planet.getID());
        BodyRenderable body = assertInstanceOf(BodyRenderable.class, planetVisual,
                "Celestial classification must select the textured body renderer even when visual geometry is also present");
        assertEquals(planet.getID(), body.getAppearanceSeed(), "Procedural surface appearance stays keyed to entity identity");

        WorldScale scale = new WorldScale(SCREEN_RADIUS_PIXELS / planet.getRadius());
        Camera camera = new Camera(registry, scale);
        camera.follow(body);
        Frame frame = new Frame(registry, new UIRegistry(), camera);
        var worldPosition = initialSnapshot.physics().position();
        double pixelsPerWorldUnit = scale.getPixelsPerWorldUnit();
        BufferedImage initialImage = draw(frame, worldPosition.x(), worldPosition.y(), pixelsPerWorldUnit);
        assertTrue(countSurfaceBands(initialImage, body.getColor()) > 1_000,
                "The complete snapshot-to-frame pipeline must paint broad bands over the base blue fill");

        planet.physicalBody.setHeading(new Angle2D(Math.PI / 2));
        SnapshotContext rotatedContext = new SnapshotContext(2, 1d / 240, 1, "single-planet");
        generator.publish(state, Map.of(), rotatedContext);
        EntitySnapshot rotatedSnapshot = snapshotFor(generator.snapshots(), planet.getID());
        presentation.apply(List.of(rotatedSnapshot));

        assertSame(planetVisual, presentation.find(planet.getID()), "A heading update must preserve the renderable and camera target identity");
        assertSame(body, camera.getFollowTarget());
        assertEquals(rotatedSnapshot.physics().heading(), body.getOrientation(), 1e-12,
                "The renderable orientation must follow the authoritative physics heading");
        var rotatedPosition = rotatedSnapshot.physics().position();
        BufferedImage rotatedImage = draw(frame, rotatedPosition.x(), rotatedPosition.y(), pixelsPerWorldUnit);
        assertTrue(countSurfaceBands(rotatedImage, body.getColor()) > 1_000,
                "Surface bands must remain visible after the body rotates");

        int[] clockwise = rotateQuarterTurn(pixels(initialImage), false);
        int[] counterclockwise = rotateQuarterTurn(pixels(initialImage), true);
        int[] actual = pixels(rotatedImage);
        int closestRotation = Math.min(differentPixels(clockwise, actual), differentPixels(counterclockwise, actual));
        assertTrue(closestRotation < IMAGE_SIZE * IMAGE_SIZE * 2 / 100,
                "Rendered surface markings must rotate with physics heading; differing pixels=" + closestRotation);
    }

    /** Finds the generated planet without depending on system body insertion order. */
    private static CelestialBody firstPlanet(com.angellight.spacegame.GameState state) {
        for (var system : state.universe.starSystems) {
            for (CelestialBody body : system.bodies) {
                if (body.getKind() == CelestialBody.Kind.PLANET) {
                    return body;
                }
            }
        }
        throw new AssertionError("The single-planet scenario must publish a planet");
    }

    /** Selects the requested celestial entity from an immutable publication. */
    private static EntitySnapshot snapshotFor(List<EntitySnapshot> snapshots, long id) {
        for (EntitySnapshot snapshot : snapshots) {
            if (snapshot.identity().id() == id) {
                return snapshot;
            }
        }
        throw new AssertionError("No published entity for celestial identity " + id);
    }

    /** Draws the same Frame used by gameplay with the planet centered in the viewport. */
    private static BufferedImage draw(Frame frame, double cameraX, double cameraY, double pixelsPerWorldUnit) {
        BufferedImage image = new BufferedImage(IMAGE_SIZE, IMAGE_SIZE, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        try {
            graphics.setClip(0, 0, IMAGE_SIZE, IMAGE_SIZE);
            graphics.translate(IMAGE_SIZE / 2d, IMAGE_SIZE / 2d);
            graphics.scale(pixelsPerWorldUnit, -pixelsPerWorldUnit);
            frame.draw(graphics, cameraX, cameraY);
        } finally {
            graphics.dispose();
        }
        return image;
    }

    /** Counts changed blue-surface pixels, excluding the black background and base fill. */
    private static int countSurfaceBands(BufferedImage image, Color base) {
        int count = 0;
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                int pixel = image.getRGB(x, y);
                if (pixel != Color.BLACK.getRGB() && pixel != base.getRGB()) {
                    count++;
                }
            }
        }
        return count;
    }

    private static int[] pixels(BufferedImage image) {
        return image.getRGB(0, 0, IMAGE_SIZE, IMAGE_SIZE, null, 0, IMAGE_SIZE);
    }

    /** Rotates the whole rendered frame by one quarter turn for heading-lock comparison. */
    private static int[] rotateQuarterTurn(int[] source, boolean counterclockwise) {
        int[] rotated = new int[source.length];
        for (int y = 0; y < IMAGE_SIZE; y++) {
            for (int x = 0; x < IMAGE_SIZE; x++) {
                int targetX = counterclockwise ? IMAGE_SIZE - 1 - y : y;
                int targetY = counterclockwise ? x : IMAGE_SIZE - 1 - x;
                rotated[targetY * IMAGE_SIZE + targetX] = source[y * IMAGE_SIZE + x];
            }
        }
        return rotated;
    }

    private static int differentPixels(int[] first, int[] second) {
        int different = 0;
        for (int index = 0; index < first.length; index++) {
            if (first[index] != second[index]) {
                different++;
            }
        }
        return different;
    }
}
