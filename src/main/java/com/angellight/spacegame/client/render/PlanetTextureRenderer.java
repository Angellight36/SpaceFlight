package com.angellight.spacegame.client.render;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Shape;
import java.awt.geom.AffineTransform;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Rectangle2D;

import com.angellight.engine.render.primitive.CircleRenderer;

/** Draws deterministic, body-locked surface bands and details without storing a full-resolution texture. */
public final class PlanetTextureRenderer {
    private static final int MAX_VISIBLE_CELLS_PER_LEVEL = 12_000;
    private static final int MAX_VISIBLE_CELLS_PER_DRAW = 128;
    private static final double MAX_FEATURE_WIDTH_PIXELS = 256;

    private PlanetTextureRenderer() { }

    /**
     * Draws stable local-coordinate patches clipped to the true circular visual.
     * A finite viewport clip determines which procedural cells are visited.
     *
     * @param graphics graphics context already transformed into camera-relative world coordinates
     * @param body celestial visual providing the surface radius, orientation and deterministic appearance
     * @param centerX x coordinate of the disk center in camera-relative world coordinates
     * @param centerY y coordinate of the disk center in camera-relative world coordinates
     */
    public static void draw(Graphics2D graphics, BodyRenderable body, double centerX, double centerY) {
        AffineTransform transform = graphics.getTransform();
        double pixelsPerWorldUnit = Math.hypot(transform.getScaleX(), transform.getShearY());
        double screenRadius = body.getRadius() * pixelsPerWorldUnit;
        if (!Double.isFinite(screenRadius) || screenRadius < 3) {
            return;
        }

        Graphics2D texture = (Graphics2D) graphics.create();
        try {
            double radius = body.getRadius();
            texture.rotate(body.getOrientation(), centerX, centerY);
            Shape viewport = texture.getClip();
            if (viewport == null) {
                throw new IllegalArgumentException("Planet textures require a finite viewport clip");
            }
            Rectangle2D clip = viewport.getBounds2D();
            if (!clip.intersects(centerX - radius, centerY - radius, 2 * radius, 2 * radius)) {
                return;
            }

            if (screenRadius >= 18) {
                double[] localBounds = localBounds(clip, centerX, centerY, radius);
                Color[] palette = palette(body.getColor());
                int maxLevel = Math.max(0, Math.min(27, (int) Math.floor(Math.log(screenRadius / 8) / Math.log(2)) - 3));
                int minLevel = 0;
                double largestFeaturePixels = screenRadius * 0.78 / 8;
                while (largestFeaturePixels > MAX_FEATURE_WIDTH_PIXELS && minLevel < maxLevel) {
                    largestFeaturePixels /= 2;
                    minLevel++;
                }
                long remainingCells = MAX_VISIBLE_CELLS_PER_DRAW;
                for (int level = minLevel; level <= maxLevel; level++) {
                    long visited = drawLevel(texture, body, centerX, centerY, radius, screenRadius, localBounds, level, palette, remainingCells);
                    if (visited < 0) {
                        break;
                    }
                    remainingCells -= visited;
                }
                drawGroundMarks(texture, body, centerX, centerY, radius, pixelsPerWorldUnit, clip);
            }
            drawMajorBands(texture, body.getColor(), centerX, centerY, radius, clip);
        } finally {
            texture.dispose();
        }
    }

    /** Uses the base disk's circle renderer to fill the viewport-sized portion of each body-local band. */
    private static void drawMajorBands(Graphics2D graphics, Color base, double centerX, double centerY, double radius, Rectangle2D clip) {
        Color light = blend(base, Color.WHITE, 0.74, 242);
        Color dark = blend(base, Color.BLACK, 0.66, 242);
        Color middle = blend(base, Color.WHITE, 0.42, 235);
        double[] offsets = {-0.77, -0.49, -0.16, 0.20, 0.51, 0.79};
        double[] heights = {0.13, 0.17, 0.22, 0.12, 0.19, 0.10};
        Color[] bands = {light, dark, middle, dark, light, dark};
        for (int index = 0; index < offsets.length; index++) {
            double y = centerY + offsets[index] * radius;
            double height = heights[index] * radius;
            double bottom = Math.max(clip.getMinY(), y - height / 2);
            double top = Math.min(clip.getMaxY(), y + height / 2);
            if (top <= bottom) {
                continue;
            }
            Graphics2D band = (Graphics2D) graphics.create();
            try {
                if (bottom > clip.getMinY() || top < clip.getMaxY()) {
                    band.clip(new Rectangle2D.Double(clip.getMinX(), bottom, clip.getWidth(), top - bottom));
                }
                band.setColor(bands[index]);
                CircleRenderer.fill(band, centerX, centerY, radius);
            } finally {
                band.dispose();
            }
        }
    }

    /** Draws interior landmarks so small surface motion is visible at close zoom. */
    private static void drawGroundMarks(Graphics2D graphics, BodyRenderable body, double centerX, double centerY, double radius, double pixelsPerWorldUnit, Rectangle2D clip) {
        Color base = body.getColor();
        Color light = blend(base, Color.WHITE, 0.72, 235);
        Color dark = blend(base, Color.BLACK, 0.62, 225);
        Color edge = blend(base, Color.BLACK, 0.82, 245);
        BasicStroke outline = new BasicStroke((float) Math.max(1 / pixelsPerWorldUnit, radius * 0.008));
        for (int index = 0; index < 9; index++) {
            long seed = mix(body.getAppearanceSeed() ^ (index * 0x9e3779b97f4a7c15L));
            double angle = unit(seed) * Math.PI * 2;
            double radialDistance = 0.22 + unit(mix(seed + 1)) * 0.48;
            double x = centerX + Math.cos(angle) * radialDistance * radius;
            double y = centerY + Math.sin(angle) * radialDistance * radius;
            double width = radius * (0.14 + 0.12 * unit(mix(seed + 2)));
            double height = radius * (0.055 + 0.055 * unit(mix(seed + 3)));
            double extent = (Math.max(width, height) + outline.getLineWidth()) / 2;
            if (!clip.intersects(x - extent, y - extent, 2 * extent, 2 * extent)) {
                continue;
            }
            Graphics2D mark = (Graphics2D) graphics.create();
            try {
                mark.rotate(unit(mix(seed + 4)) * Math.PI, x, y);
                Ellipse2D feature = new Ellipse2D.Double(x - width / 2, y - height / 2, width, height);
                mark.setColor((index & 1) == 0 ? light : dark);
                mark.fill(feature);
                mark.setColor(edge);
                mark.setStroke(outline);
                mark.draw(feature);
            } finally {
                mark.dispose();
            }
        }
    }

    /**
     * Recursively paints the deterministic texture subdivision visible inside the clipped planet bounds.
     * Returns the number of visited cells or -1 when the draw would exceed its budget.
     */
    private static long drawLevel(Graphics2D graphics, BodyRenderable body, double centerX, double centerY, double radius, double screenRadius, double[] bounds, int level, Color[] palette, long remainingCells) {
        long count = 1L << (level + 3);
        long minX = clampIndex((long) Math.floor((bounds[0] + 1) * 0.5 * count) - 1, count);
        long maxX = clampIndex((long) Math.floor((bounds[1] + 1) * 0.5 * count) + 1, count);
        long minY = clampIndex((long) Math.floor((bounds[2] + 1) * 0.5 * count) - 1, count);
        long maxY = clampIndex((long) Math.floor((bounds[3] + 1) * 0.5 * count) + 1, count);
        if (maxX < minX || maxY < minY) {
            return 0;
        }
        long visited = (maxX - minX + 1) * (maxY - minY + 1);
        if (visited > MAX_VISIBLE_CELLS_PER_LEVEL || visited > remainingCells) {
            return -1;
        }
        double cell = 2d / count;
        for (long x = minX; x <= maxX; x++) {
            for (long y = minY; y <= maxY; y++) {
                long hash = mix(body.getAppearanceSeed() ^ (level * 0x9e3779b97f4a7c15L) ^ (x * 0xbf58476d1ce4e5b9L) ^ (y * 0x94d049bb133111ebL));
                double u = -1 + (x + 0.18 + unit(hash)) * cell;
                double v = -1 + (y + 0.18 + unit(mix(hash))) * cell;
                double radiusSquared = u * u + v * v;
                if (radiusSquared > 0.99) {
                    continue;
                }
                if (radiusSquared < 0.55) {
                    if ((hash & 3) == 0) {
                        continue;
                    }
                } else if ((hash & 7) == 0) {
                    continue;
                }
                double width = cell * (0.48 + 0.3 * unit(mix(hash + 1)));
                double height = cell * (0.24 + 0.25 * unit(mix(hash + 2)));
                double safeRadius = 1 - 1 / screenRadius;
                if (Math.hypot(Math.abs(u) + width / 2, Math.abs(v) + height / 2) > safeRadius) {
                    continue;
                }
                graphics.setColor(palette[(int) (hash >>> 61) & 3]);
                graphics.fill(new Ellipse2D.Double(centerX + u * radius - width * radius / 2,
                        centerY + v * radius - height * radius / 2, width * radius, height * radius));
            }
        }
        return visited;
    }

    /** Normalizes the viewport bounds in the current body-oriented axes before subdivision. */
    private static double[] localBounds(Rectangle2D clip, double centerX, double centerY, double radius) {
        double minX = Math.max(-1, (clip.getMinX() - centerX) / radius);
        double maxX = Math.min(1, (clip.getMaxX() - centerX) / radius);
        double minY = Math.max(-1, (clip.getMinY() - centerY) / radius);
        double maxY = Math.min(1, (clip.getMaxY() - centerY) / radius);
        return new double[]{minX, maxX, minY, maxY};
    }

    /** Clamps a texture-cell coordinate to the valid subdivision range. */
    private static long clampIndex(long value, long count) {
        return Math.max(0, Math.min(count - 1, value));
    }

    /** Builds the fixed neighboring-color palette used by deterministic texture cells. */
    private static Color[] palette(Color base) {
        Color light = blend(base, Color.WHITE, 0.32, 115);
        Color dark = blend(base, Color.BLACK, 0.36, 125);
        Color pale = blend(base, Color.WHITE, 0.58, 90);
        return new Color[]{light, dark, pale, base};
    }

    /** Interpolates RGB channels while applying the caller-selected alpha. */
    private static Color blend(Color first, Color second, double amount, int alpha) {
        int red = (int) Math.round(first.getRed() * (1 - amount) + second.getRed() * amount);
        int green = (int) Math.round(first.getGreen() * (1 - amount) + second.getGreen() * amount);
        int blue = (int) Math.round(first.getBlue() * (1 - amount) + second.getBlue() * amount);
        return new Color(red, green, blue, alpha);
    }

    /** Maps a stable mixed integer hash into the half-open unit interval. */
    private static double unit(long value) {
        return (mix(value) >>> 11) * 0x1.0p-53;
    }

    /** Applies a deterministic 64-bit avalanche mix for stable texture variation. */
    private static long mix(long value) {
        value = (value ^ (value >>> 30)) * 0xbf58476d1ce4e5b9L;
        value = (value ^ (value >>> 27)) * 0x94d049bb133111ebL;
        return value ^ (value >>> 31);
    }
}
