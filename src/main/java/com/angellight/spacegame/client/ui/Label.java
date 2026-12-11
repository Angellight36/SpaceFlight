package com.angellight.spacegame.client.ui;

import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.geom.Rectangle2D;

/** Paints passive text clipped to a widget's screen-space rectangle. */
public final class Label {
    private static final Font FONT = new Font(Font.SANS_SERIF, Font.PLAIN, 12);

    private Label() { }

    /**
     * Draws one line with padding and vertical alignment inside the given rectangle.
     *
     * @param graphics screen graphics context for painting the label
     * @param text label text to fit and draw in the rectangle
     * @param x left edge of the text rectangle in viewport pixels
     * @param y top edge of the text rectangle in viewport pixels
     * @param width horizontal clipping extent in viewport pixels
     * @param height vertical clipping extent in viewport pixels
     */
    public static void drawIn(Graphics2D graphics, String text, double x, double y, double width, double height) {
        if (width <= 0 || height <= 0) {
            return;
        }
        Graphics2D drawing = (Graphics2D) graphics.create();
        try {
            drawing.clip(new Rectangle2D.Double(x, y, width, height));
            drawing.setFont(FONT);
            drawing.setColor(Color.WHITE);
            var metrics = drawing.getFontMetrics();
            drawing.drawString(text, (float) (x + 6), (float) (y + (height - metrics.getHeight()) / 2 + metrics.getAscent()));
        } finally {
            drawing.dispose();
        }
    }
}
