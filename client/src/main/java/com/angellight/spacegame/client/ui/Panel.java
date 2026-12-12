package com.angellight.spacegame.client.ui;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.geom.Rectangle2D;

/** A screen-space surface that owns input on its background. Register controls after the panel. */
public class Panel implements InteractiveUIComponent {
    private final Rectangle2D.Double bounds = new Rectangle2D.Double();

    /**
     * Sets the visible and interactive rectangle in viewport pixels.
     *
     * @param x left edge of the element in its configured coordinate space
     * @param y top edge of the element in screen coordinates, or y origin in world coordinates
     * @param width horizontal size in the element's coordinate units
     * @param height vertical size in the element's coordinate units
     */
    public final void setBounds(double x, double y, double width, double height) {
        bounds.setRect(x, y, Math.max(0, width), Math.max(0, height));
    }

    /** {@return the panel's left edge in viewport pixels} */
    protected final double x() { return bounds.x; }
    /** {@return the panel's top edge in viewport pixels} */
    protected final double y() { return bounds.y; }
    /** {@return the panel's width in viewport pixels} */
    protected final double width() { return bounds.width; }
    /** {@return the panel's height in viewport pixels} */
    protected final double height() { return bounds.height; }

    /** Tests whether a screen position is inside the panel's interactive background. */
    @Override public boolean hitScreen(double x, double y) { return bounds.contains(x, y); }

    /** Unhandled wheel input over the panel belongs to the panel. */
    @Override public boolean acceptsWheel() { return true; }

    /** Draws the panel's standard background in screen coordinates. */
    @Override
    public void drawScreen(Graphics2D graphics, int width, int height) {
        paintBox(graphics, x(), y(), width(), height(), new Color(14, 18, 27));
    }

    /**
     * Paints the standard panel background and border.
     *
     * @param graphics screen graphics context where the filled box will be painted
     * @param x box left edge in viewport pixels
     * @param y box top edge in viewport pixels
     * @param width box width in viewport pixels
     * @param height box height in viewport pixels
     * @param color box fill color
     */
    protected static void paintBox(Graphics2D graphics, double x, double y, double width, double height, Color color) {
        if (width <= 0 || height <= 0) {
            return;
        }
        Graphics2D drawing = (Graphics2D) graphics.create();
        try {
            Rectangle2D bounds = new Rectangle2D.Double(x, y, width, height);
            drawing.setColor(color);
            drawing.fill(bounds);
            drawing.setColor(new Color(95, 110, 130));
            drawing.draw(bounds);
        } finally {
            drawing.dispose();
        }
    }
}
