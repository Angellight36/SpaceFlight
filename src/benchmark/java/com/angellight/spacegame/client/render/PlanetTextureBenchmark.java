package com.angellight.spacegame.client.render;

import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.Arrays;
import java.util.Locale;

import com.angellight.engine.geometry.Position;
import com.angellight.spacegame.world.CelestialBody;

/** Measures viewport-clipped procedural planet detail without simulation or window scheduling. */
public final class PlanetTextureBenchmark {
    private static final int WARMUP = 12;
    private static final int SAMPLES = 40;
    private static final int WIDTH = 1200;
    private static final int HEIGHT = 1200;
    private static final double RADIUS = 500_000;

    private PlanetTextureBenchmark() { }

    public static void main(String[] args) {
        BodyRenderable body = new BodyRenderable(new Position(0, 0), RADIUS, BodyRenderable.defaultColor(CelestialBody.Kind.PLANET), 42);
        body.setOrientation(0.7);
        BufferedImage image = new BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_INT_ARGB);
        System.out.println("zoom screen_radius median_ms_per_visible_limb_draw");
        for (double zoom : new double[] {0.025, 1, 32, 276, 1000}) {
            long[] elapsed = new long[SAMPLES];
            Graphics2D graphics = image.createGraphics();
            try {
                graphics.setClip(0, 0, WIDTH, HEIGHT);
                graphics.translate(WIDTH / 2, HEIGHT / 2);
                graphics.scale(zoom, -zoom);
                for (int i = 0; i < WARMUP; i++) PlanetTextureRenderer.draw(graphics, body, -RADIUS, 0);
                for (int i = 0; i < SAMPLES; i++) {
                    long start = System.nanoTime();
                    PlanetTextureRenderer.draw(graphics, body, -RADIUS, 0);
                    elapsed[i] = System.nanoTime() - start;
                }
            } finally {
                graphics.dispose();
            }
            Arrays.sort(elapsed);
            double median = (elapsed[SAMPLES / 2 - 1] + elapsed[SAMPLES / 2]) / 2d;
            System.out.printf(Locale.ROOT, "%.3f %.1f %.4f%n", zoom, zoom * RADIUS, median / 1_000_000);
        }
    }
}
