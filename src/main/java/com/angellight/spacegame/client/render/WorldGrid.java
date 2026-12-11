package com.angellight.spacegame.client.render;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Shape;
import java.awt.geom.Line2D;
import java.awt.geom.Rectangle2D;

import com.angellight.engine.render.transform.WorldScale;
import com.angellight.spacegame.client.ui.UIComponent;

/** Draws a world-zero-anchored debug grid over the visible clip without creating simulation objects. */
public final class WorldGrid implements UIComponent {
    private static final double MIN_SPACING_PIXELS = 30;
    private static final Color MINOR_COLOR = new Color(180, 190, 205, 55);
    private static final Color MAJOR_COLOR = new Color(210, 220, 235, 90);
    private boolean visible = true;

    /** {@return whether the world-anchored grid is currently displayed} */
    public boolean isVisible() {
        return visible;
    }

    /**
     * Enables or disables grid rendering.
     *
     * @param visible whether the grid should be drawn in the next world pass
     */
    public void setVisible(boolean visible) {
        this.visible = visible;
    }

    /** Switches grid visibility. */
    public void toggle() {
        visible = !visible;
    }

    /**
     * Draws only lines intersecting the borrowed graphics' camera-relative clip.
     * Scale and Y inversion must already be applied, as supplied by WorldView.
     * Missing or empty clips draw nothing. The camera changes the visible area,
     * never the world origin or orientation of the grid.
     */
    @Override
    public void drawWorld(Graphics2D graphics, double cameraX, double cameraY, WorldScale scale) {
        if (!visible) {
            return;
        }
        Shape clip = graphics.getClip();
        if (clip == null || clip.getBounds2D().isEmpty()) {
            return;
        }
        Rectangle2D bounds = clip.getBounds2D();
        double spacing = spacingFor(scale);
        Graphics2D gridGraphics = (Graphics2D) graphics.create();
        try {
            gridGraphics.setStroke(new BasicStroke((float) scale.pixelsToWorld(1d)));
            drawLines(gridGraphics, bounds, cameraX, spacing, true);
            drawLines(gridGraphics, bounds, cameraY, spacing, false);
        } finally {
            gridGraphics.dispose();
        }
    }

    /** Chooses a power of ten giving approximately 30-300 pixels between minor lines. */
    static double spacingFor(WorldScale scale) {
        double pixelsPerUnit = scale.getPixelsPerWorldUnit();
        double spacing = Math.pow(10, Math.ceil(Math.log10(MIN_SPACING_PIXELS / pixelsPerUnit)));
        if (spacing * pixelsPerUnit < MIN_SPACING_PIXELS) {
            spacing *= 10;
        }
        return spacing;
    }

    /** Draws one axis family within the clip using world-aligned line indices and camera-relative coordinates. */
    private void drawLines(Graphics2D graphics, Rectangle2D bounds, double cameraCoordinate, double spacing, boolean vertical) {
        double minimum = vertical ? bounds.getMinX() : bounds.getMinY();
        double maximum = vertical ? bounds.getMaxX() : bounds.getMaxY();
        double firstIndex = Math.ceil((cameraCoordinate + minimum) / spacing);
        double lastIndex = Math.floor((cameraCoordinate + maximum) / spacing);
        // The clip also bounds iteration when distant world indices lose exact integer precision.
        int count = (int) Math.min(lastIndex - firstIndex + 1, Math.ceil((maximum - minimum) / spacing) + 1);
        for (int line = 0; line < count; line++) {
            double index = firstIndex + line;
            // One rounding after world-position multiplication and camera subtraction.
            double coordinate = Math.fma(index, spacing, -cameraCoordinate);
            if (!Double.isFinite(coordinate) || coordinate < minimum || coordinate > maximum) {
                continue;
            }
            graphics.setColor(index % 10 == 0 ? MAJOR_COLOR : MINOR_COLOR);
            if (vertical) {
                graphics.draw(new Line2D.Double(coordinate, bounds.getMinY(), coordinate, bounds.getMaxY()));
            } else {
                graphics.draw(new Line2D.Double(bounds.getMinX(), coordinate, bounds.getMaxX(), coordinate));
            }
        }
    }
}
