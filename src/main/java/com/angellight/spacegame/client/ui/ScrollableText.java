package com.angellight.spacegame.client.ui;

import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.geom.Rectangle2D;
import java.util.ArrayList;
import java.util.List;
import com.angellight.engine.input.MouseButton;

/** Displays read-only wrapped text with clipped drawing, wheel scrolling and a draggable scrollbar. */
public final class ScrollableText extends Panel {
    private static final int LINE_HEIGHT = 16;
    private static final int BAR_WIDTH = 12;
    private static final Font FONT = new Font(Font.MONOSPACED, Font.PLAIN, 12);
    private String text = "";
    private List<String> lines = List.of();
    private int columns;
    private double scroll;
    private boolean dragging;

    /**
     * Replaces content while keeping the current scroll offset if it still fits.
     *
     * @param text replacement content displayed in the scrollable area
     */
    public void setText(String text) {
        if (this.text.equals(text)) {
            return;
        }
        this.text = text;
        columns = 0;
    }

    /** {@return the complete text, including lines outside the viewport} */
    public String getText() { return text; }

    /** {@return the current vertical scroll offset in pixels} */
    public double getScrollOffset() { return scroll; }

    /** Computes the largest pixel offset that keeps the end of the wrapped text visible. */
    private double maximumScroll() { return Math.max(0, lines.size() * (double) LINE_HEIGHT + 8 - height()); }

    /** Restricts the current scroll offset to the wrapped text's available range. */
    private void clampScroll() { scroll = Math.max(0, Math.min(scroll, maximumScroll())); }

    /** Scrolls three lines per wheel rotation and clamps the result to the text. */
    @Override
    public void mouseScrolled(MousePosition position, double rotation) {
        scroll += rotation * LINE_HEIGHT * 3;
        clampScroll();
    }

    /** Starts scrollbar dragging for a primary press in the scrollbar strip. */
    @Override
    public void mousePressed(MouseButton button, MousePosition position) {
        dragging = button == MouseButton.PRIMARY && position.screenX() >= x() + width() - BAR_WIDTH;
        if (dragging) {
            mouseDragged(button, position);
        }
    }

    /** Maps the captured scrollbar drag position to a bounded text offset. */
    @Override
    public void mouseDragged(MouseButton button, MousePosition position) {
        if (!dragging || button != MouseButton.PRIMARY || !position.screenKnown() || height() <= 0) {
            return;
        }
        double travel = height() - thumbHeight();
        if (travel <= 0) {
            return;
        }
        scroll = maximumScroll() * (position.screenY() - y() - thumbHeight() / 2) / travel;
        clampScroll();
    }

    /** Ends scrollbar dragging when the primary capture ends. */
    @Override public void mouseReleased(MouseButton button) {
        if (button == MouseButton.PRIMARY) {
            dragging = false;
        }
    }

    /** Calculates the scrollbar thumb size from the visible and total wrapped heights. */
    private double thumbHeight() {
        double content = height() + maximumScroll();
        return Math.min(height(), Math.max(12, height() * height() / content));
    }

    /** Wraps and clips visible text and draws a scrollbar when content exceeds the viewport. */
    @Override
    public void drawScreen(Graphics2D graphics, int width, int height) {
        if (width() <= BAR_WIDTH || height() <= 0) {
            return;
        }
        super.drawScreen(graphics, width, height);
        Graphics2D drawing = (Graphics2D) graphics.create();
        try {
            drawing.setFont(FONT);
            int count = Math.max(1, (int) (width() - BAR_WIDTH - 12) / drawing.getFontMetrics().charWidth('M'));
            if (columns != count) {
                wrap(count);
            }
            clampScroll();
            drawing.clip(new Rectangle2D.Double(x() + 1, y() + 1, width() - BAR_WIDTH - 2, height() - 2));
            drawing.setColor(new Color(215, 235, 245));
            int first = (int) (scroll / LINE_HEIGHT);
            for (int i = first; i < lines.size() && i * LINE_HEIGHT < scroll + height(); i++) {
                drawing.drawString(lines.get(i), (float) (x() + 6), (float) (y() + 15 + i * LINE_HEIGHT - scroll));
            }
        } finally {
            drawing.dispose();
        }
        if (maximumScroll() > 0) {
            double top = y() + (height() - thumbHeight()) * scroll / maximumScroll();
            paintBox(graphics, x() + width() - BAR_WIDTH, top, BAR_WIDTH, thumbHeight(), new Color(70, 84, 105));
        }
    }

    /** Rebuilds display lines for the available character width, preferring word boundaries. */
    private void wrap(int count) {
        columns = count;
        List<String> wrapped = new ArrayList<>();
        for (String line : text.split("\n", -1)) {
            while (line.length() > count) {
                int split = line.lastIndexOf(' ', count);
                if (split <= 0) {
                    split = count;
                }
                wrapped.add(line.substring(0, split));
                line = line.substring(split).stripLeading();
            }
            wrapped.add(line);
        }
        lines = wrapped;
    }
}
