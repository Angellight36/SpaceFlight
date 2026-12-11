package com.angellight.spacegame.client.render;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.Arrays;
import org.junit.jupiter.api.Test;

import com.angellight.engine.geometry.PositionView;

/** Checks deterministic heading-locked planet bands at orbital and surface zooms. */
class PlanetTextureRendererTest {
    @Test
    void textureIsStableAtLargeCoordinatesAndRotatesWithTheBody() {
        double origin = 0x1.0p40;
        BufferedImage first = draw(0.125, -0.25, 0, 0, 0, 20, 90210);
        BufferedImage repeated = draw(0.125, -0.25, 0, 0, 0, 20, 90210);
        BufferedImage distant = draw(origin + 0.125, -origin - 0.25, origin, -origin, 0, 20, 90210);
        BufferedImage rotationBase = draw(0, 0, 0, 0, 0, 8, 90210);
        BufferedImage rotated = draw(0, 0, 0, 0, Math.PI / 2, 8, 90210);

        assertArrayEquals(pixels(first), pixels(repeated));
        assertArrayEquals(pixels(first), pixels(distant));
        int rotationDifferences = differentPixels(rotateQuarterTurnCounterclockwise(pixels(rotationBase), rotationBase.getWidth()), pixels(rotated));
        assertTrue(rotationDifferences < rotationBase.getWidth() * rotationBase.getWidth() / 100,
                "Surface bands must rotate with the planet's body-local heading; differing pixels=" + rotationDifferences);
        assertTrue(countSurfaceMarks(first) > 0);
        assertTrue(countStrongBandPixels(rotationBase) > 1_000,
                "Planet bands must be broad and high-contrast enough to read as surface texture");
    }

    @Test
    void visibleSurfaceFeaturesRemainAvailableAtOrbitalAndCloseZoom() {
        BufferedImage orbital = draw(0, 0, 0, 0, 0, 4, 17);
        BufferedImage close = draw(0, 0, 0, 0, 0, 30, 17);

        assertTrue(countSurfaceMarks(orbital) > 0);
        assertTrue(countSurfaceMarks(close) > 0);
        assertTrue(countSurfaceMarks(close) > 500, "Close view must show broad high-contrast landmarks for small surface motion");
        assertFalse(Arrays.equals(pixels(orbital), pixels(close)));
    }

    private static BufferedImage draw(double x, double y, double cameraX, double cameraY, double orientation, double scale, long seed) {
        BufferedImage image = new BufferedImage(240, 240, BufferedImage.TYPE_INT_RGB);
        BodyRenderable body = new BodyRenderable(new FixedPosition(x, y), 10, Color.BLUE, seed);
        body.setOrientation(orientation);
        Graphics2D graphics = image.createGraphics();
        try {
            graphics.setClip(0, 0, image.getWidth(), image.getHeight());
            graphics.translate(120, 120);
            graphics.scale(scale, -scale);
            new BodyRenderer().tryRender(graphics, body, cameraX, cameraY);
        } finally {
            graphics.dispose();
        }
        return image;
    }

    private static int countSurfaceMarks(BufferedImage image) {
        int count = 0;
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                int pixel = image.getRGB(x, y);
                if (pixel != Color.BLACK.getRGB() && pixel != Color.BLUE.getRGB()) {
                    count++;
                }
            }
        }
        return count;
    }

    private static int countStrongBandPixels(BufferedImage image) {
        int count = 0;
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                Color pixel = new Color(image.getRGB(x, y));
                if (pixel.getRed() > 100 || pixel.getGreen() > 100 || pixel.getBlue() < 160) {
                    count++;
                }
            }
        }
        return count;
    }

    private static int[] pixels(BufferedImage image) {
        return image.getRGB(0, 0, image.getWidth(), image.getHeight(), null, 0, image.getWidth());
    }

    private static int[] rotateQuarterTurnCounterclockwise(int[] pixels, int width) {
        int[] rotated = new int[pixels.length];
        for (int y = 0; y < width; y++) {
            for (int x = 0; x < width; x++) {
                int targetX = y;
                int targetY = width - 1 - x;
                rotated[targetY * width + targetX] = pixels[y * width + x];
            }
        }
        return rotated;
    }

    private static int differentPixels(int[] first, int[] second) {
        int different = 0;
        for (int i = 0; i < first.length; i++) {
            if (first[i] != second[i]) {
                different++;
            }
        }
        return different;
    }

    private record FixedPosition(double x, double y) implements PositionView {
        @Override public float getX() { return (float) x; }
        @Override public float getY() { return (float) y; }
        @Override public double getXDouble() { return x; }
        @Override public double getYDouble() { return y; }
    }
}
