package com.angellight.spacegame.client.ui;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;

/** Shows the player that their assigned spacecraft has become a wreck. */
public final class SpacecraftDestroyedOverlay implements UIComponent {
    private static final String MESSAGE = "Spacecraft destroyed";
    private static final Color BACKGROUND = new Color(60, 9, 9, 230);
    private static final Color BORDER = new Color(255, 105, 105);
    private boolean visible;

    /**
     * Controls whether the destruction notice is drawn in the screen overlay pass.
     *
     * @param visible whether the destruction message should be painted
     */
    public void setVisible(boolean visible) {
        this.visible = visible;
    }

    /** Draws a high-contrast notice without intercepting camera or inspection input. */
    @Override
    public void drawScreen(Graphics2D graphics, int width, int height) {
        if (!visible || width <= 0 || height <= 0) {
            return;
        }
        int bannerWidth = Math.min(360, Math.max(260, width - 24));
        int bannerHeight = 52;
        int x = Math.max(12, width - bannerWidth - 12);
        int y = 14;
        Graphics2D drawing = (Graphics2D) graphics.create();
        try {
            drawing.setColor(BACKGROUND);
            drawing.fillRoundRect(x, y, bannerWidth, bannerHeight, 12, 12);
            drawing.setColor(BORDER);
            drawing.setStroke(new BasicStroke(2));
            drawing.drawRoundRect(x, y, bannerWidth, bannerHeight, 12, 12);
            drawing.setColor(Color.WHITE);
            drawing.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 22));
            var metrics = drawing.getFontMetrics();
            int textX = x + (bannerWidth - metrics.stringWidth(MESSAGE)) / 2;
            int baseline = y + (bannerHeight - metrics.getHeight()) / 2 + metrics.getAscent();
            drawing.drawString(MESSAGE, textX, baseline);
        } finally {
            drawing.dispose();
        }
    }
}
