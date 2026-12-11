package com.angellight.spacegame.client.render;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.time.Duration;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

import com.angellight.engine.render.transform.WorldScale;

/** Protects world anchoring, decimal spacing, major lines, and bounded rendering at distant origins. */
class WorldGridTest {
    @Test
    void decimalSpacingStaysReadableThroughoutTheCameraZoomRange() {
        for (double scale : new double[] { 1e-12, 4e-6, 0.025, 0.125, 1, 3, 8, 30, 300, 1000 }) {
            double spacing = WorldGrid.spacingFor(new WorldScale(scale));
            double exponent = Math.log10(spacing);
            assertEquals(Math.rint(exponent), exponent, 1e-12);
            assertTrue(spacing * scale >= 30 - 1e-10);
            assertTrue(spacing * scale <= 300 + 1e-10);
        }
        assertEquals(1, WorldGrid.spacingFor(new WorldScale(30)));
        assertEquals(10, WorldGrid.spacingFor(new WorldScale(3)));
        assertEquals(1e14, WorldGrid.spacingFor(new WorldScale(1e-12)));
    }

    @Test
    void everyTenthLineIsBrighterOnBothSidesOfWorldZero() {
        BufferedImage image = paint(new WorldGrid(), 0, 0, 30);
        int minor = brightness(image, 430, 37);
        int negativeMinor = brightness(image, 370, 37);
        int major = brightness(image, 700, 37);
        assertTrue(minor > 0);
        assertEquals(minor, negativeMinor);
        assertTrue(major > minor);
        assertEquals(major, brightness(image, 100, 37));
        assertEquals(major, brightness(image, 400, 37));
    }

    @Test
    void cameraPanMovesTheViewOfFixedWorldLinesRatherThanRecenteringTheGrid() {
        BufferedImage before = paint(new WorldGrid(), 1.25, 0, 30);
        BufferedImage after = paint(new WorldGrid(), 1.75, 0, 30);
        // World X=0 moves left by 15 pixels when the camera moves right by half a meter.
        int major = brightness(before, 363, 37);
        assertTrue(major > 0);
        assertEquals(major, brightness(after, 348, 37));
        assertEquals(0, brightness(after, 363, 37));
    }

    @Test
    void astronomicalCameraCoordinatesPreserveTheWorldGridPhase() {
        BufferedImage near = paint(new WorldGrid(), 0.25, 0.5, 30);
        BufferedImage far = paint(new WorldGrid(), 1e12 + 0.25, -1e12 + 0.5, 30);
        assertArrayEquals(near.getRGB(0, 0, 801, 603, null, 0, 801), far.getRGB(0, 0, 801, 603, null, 0, 801));
    }

    @Test
    void hiddenGridDrawsNothing() {
        WorldGrid grid = new WorldGrid();
        grid.setVisible(false);
        BufferedImage image = paint(grid, 0, 0, 30);
        assertEquals(0xFF000000, image.getRGB(400, 301));
        assertEquals(0xFF000000, image.getRGB(430, 37));
    }

    @Test
    void distantOriginsAndNarrowClipsDoNotEnumerateTheWorld() {
        assertTimeoutPreemptively(Duration.ofSeconds(3), new DistantClipCase());
    }

    private static BufferedImage paint(WorldGrid grid, double cameraX, double cameraY, double scale) {
        BufferedImage image = new BufferedImage(801, 603, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        try {
            graphics.setClip(0, 0, 801, 603);
            graphics.translate(400.5, 301.5);
            graphics.scale(scale, -scale);
            grid.drawWorld(graphics, cameraX, cameraY, new WorldScale(scale));
        } finally {
            graphics.dispose();
        }
        return image;
    }

    private static int brightness(BufferedImage image, int x, int y) {
        int brightest = 0;
        for (int column = x - 1; column <= x + 1; column++) {
            int rgb = image.getRGB(column, y);
            int value = ((rgb >> 16) & 255) + ((rgb >> 8) & 255) + (rgb & 255);
            brightest = Math.max(brightest, value);
        }
        return brightest;
    }

    private static final class DistantClipCase implements Executable {
        @Override
        public void execute() {
            BufferedImage image = new BufferedImage(801, 603, BufferedImage.TYPE_INT_RGB);
            Graphics2D graphics = image.createGraphics();
            try {
                graphics.setClip(380, 270, 60, 60);
                graphics.translate(400.5, 301.5);
                graphics.scale(30, -30);
                new WorldGrid().drawWorld(graphics, 1e12, -1e12, new WorldScale(30));
            } finally {
                graphics.dispose();
            }
            assertTrue(brightness(image, 400, 280) > 0);
            assertEquals(0xFF000000, image.getRGB(370, 280));
            assertEquals(0xFF000000, image.getRGB(400, 260));
            // Even when a line index exceeds exact integer precision, iteration remains bounded by the clip.
            paint(new WorldGrid(), 1e20, -1e20, 1000);
        }
    }
}
