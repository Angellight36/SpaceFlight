package com.angellight.spacegame.render;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.BasicStroke;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Rectangle2D;
import java.awt.geom.AffineTransform;

/** Draws deterministic, body-locked surface bands and details without storing a full-resolution texture. */
public final class PlanetTextureRenderer {
    private static final int MAX_VISIBLE_CELLS_PER_LEVEL = 12_000;
    private static final int MAX_VISIBLE_CELLS_PER_DRAW = 128;
    private static final double MAX_FEATURE_WIDTH_PIXELS = 256;

    private PlanetTextureRenderer() { }

    /**
     * Draws stable local-coordinate patches clipped to the true circular visual.
     * The finite viewport determines which procedural cells are visited.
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
            Rectangle2D clip = texture.getClip() == null ? new Rectangle2D.Double(centerX - radius, centerY - radius, 2 * radius, 2 * radius) : texture.getClip().getBounds2D();
            double orientation = body.getOrientation();
            double[] localBounds = localBounds(clip, centerX, centerY, radius, orientation);
            texture.clip(new Ellipse2D.Double(centerX - radius, centerY - radius, 2 * radius, 2 * radius));
            texture.rotate(orientation, centerX, centerY);
            Color[] palette = palette(body.getColor());

            if (screenRadius >= 18) {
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
                drawGroundMarks(texture, body, centerX, centerY, radius, pixelsPerWorldUnit);
            }
            drawMajorBands(texture, body.getColor(), centerX, centerY, radius);
        } finally {
            texture.dispose();
        }
    }

    /** Draws broad, asymmetric latitude bands in local coordinates so body heading visibly rotates them. */
    private static void drawMajorBands(Graphics2D graphics, Color base, double centerX, double centerY, double radius) {
        Color light = blend(base, Color.WHITE, 0.74, 242);
        Color dark = blend(base, Color.BLACK, 0.66, 242);
        Color middle = blend(base, Color.WHITE, 0.42, 235);
        double[] offsets = {-0.77, -0.49, -0.16, 0.20, 0.51, 0.79};
        double[] heights = {0.13, 0.17, 0.22, 0.12, 0.19, 0.10};
        Color[] bands = {light, dark, middle, dark, light, dark};
        for (int index = 0; index < offsets.length; index++) {
            double y = centerY + offsets[index] * radius;
            double height = heights[index] * radius;
            graphics.setColor(bands[index]);
            graphics.fill(new Rectangle2D.Double(centerX - radius * 1.2, y - height / 2, radius * 2.4, height));
        }
    }

    /** Draws sparse, high-contrast local landmarks so small surface motion is visible in gameplay. */
    private static void drawGroundMarks(Graphics2D graphics, BodyRenderable body, double centerX, double centerY, double radius, double pixelsPerWorldUnit) {
        Color base = body.getColor();
        Color light = blend(base, Color.WHITE, 0.72, 235);
        Color dark = blend(base, Color.BLACK, 0.62, 225);
        Color edge = blend(base, Color.BLACK, 0.82, 245);
        for (int index = 0; index < 9; index++) {
            long seed = mix(body.getAppearanceSeed() ^ (index * 0x9e3779b97f4a7c15L));
            double angle = unit(seed) * Math.PI * 2;
            double radialDistance = 0.22 + unit(mix(seed + 1)) * 0.48;
            double x = centerX + Math.cos(angle) * radialDistance * radius;
            double y = centerY + Math.sin(angle) * radialDistance * radius;
            double width = radius * (0.14 + 0.12 * unit(mix(seed + 2)));
            double height = radius * (0.055 + 0.055 * unit(mix(seed + 3)));
            Graphics2D mark = (Graphics2D) graphics.create();
            try {
                mark.rotate(unit(mix(seed + 4)) * Math.PI, x, y);
                Ellipse2D feature = new Ellipse2D.Double(x - width / 2, y - height / 2, width, height);
                mark.setColor((index & 1) == 0 ? light : dark);
                mark.fill(feature);
                mark.setColor(edge);
                mark.setStroke(new BasicStroke((float) Math.max(1 / pixelsPerWorldUnit, radius * 0.008)));
                mark.draw(feature);
            } finally {
                mark.dispose();
            }
        }
    }

    /**
     * Recursively paints the deterministic texture subdivision visible inside the clipped planet bounds.
     * The cell budget bounds work at large radii; returned count is the remaining budget.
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

    /** Converts the screen clip into normalized planet-local bounds before subdivision. */
    private static double[] localBounds(Rectangle2D clip, double centerX, double centerY, double radius, double orientation) {
        double minX = 1;
        double maxX = -1;
        double minY = 1;
        double maxY = -1;
        double[] xs = {clip.getMinX(), clip.getMaxX(), clip.getMaxX(), clip.getMinX()};
        double[] ys = {clip.getMinY(), clip.getMinY(), clip.getMaxY(), clip.getMaxY()};
        double cosine = Math.cos(-orientation);
        double sine = Math.sin(-orientation);
        for (int i = 0; i < xs.length; i++) {
            double x = (xs[i] - centerX) / radius;
            double y = (ys[i] - centerY) / radius;
            double localX = Math.fma(x, cosine, -y * sine);
            double localY = Math.fma(x, sine, y * cosine);
            minX = Math.min(minX, localX);
            maxX = Math.max(maxX, localX);
            minY = Math.min(minY, localY);
            maxY = Math.max(maxY, localY);
        }
        return new double[]{Math.max(-1, minX), Math.min(1, maxX), Math.max(-1, minY), Math.min(1, maxY)};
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
