package com.angellight.spacegame.ui;

import java.awt.Color;
import java.awt.Graphics2D;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import com.angellight.engine.input.MouseButton;

/** A screen-space choice list with a bounded, wheel-scrollable popup. */
public final class Dropdown<T> extends Panel {
    private static final int ROW_HEIGHT = 22;
    private final Consumer<T> changed;
    private final Runnable opened;
    private List<T> choices = List.of();
    private T selected;
    private T pending;
    private String emptyCaption = "No entities";
    private boolean togglePending;
    private boolean open;
    private double popupY;
    private int visibleRows;
    private double scroll;

    public Dropdown(Consumer<T> changed, Runnable opened) {
        this.changed = Objects.requireNonNull(changed, "changed");
        this.opened = Objects.requireNonNull(opened, "opened");
    }

    /** Refreshes available choices and selection without emitting an input event. */
    public void setChoices(List<T> choices, T selected) {
        this.choices = List.copyOf(choices);
        this.selected = selected;
        if (choices.isEmpty()) {
            close();
        }
        clampScroll();
    }

    /** Sets the label shown when there is no selected item. */
    public void setEmptyCaption(String caption) {
        emptyCaption = Objects.requireNonNull(caption, "caption");
    }

    /** Fits the popup below the panel's controls within the viewport. */
    public void layoutPopup(double top, int viewportHeight) {
        popupY = top;
        visibleRows = Math.max(0, Math.min(10, (int) ((viewportHeight - top - 8) / ROW_HEIGHT)));
        clampScroll();
    }

    /** Closes the popup without changing selection. */
    public void close() { open = false; }

    @Override
    public void cancelPointerInput() {
        pending = null;
        togglePending = false;
        scroll = 0;
        close();
    }

    private int rows() { return Math.min(choices.size(), visibleRows); }

    private void clampScroll() { scroll = Math.max(0, Math.min(choices.size() - rows(), scroll)); }

    private boolean hitPopup(double x, double y) {
        return open && x >= x() && x < x() + width() && y >= popupY && y < popupY + rows() * ROW_HEIGHT;
    }

    @Override
    public boolean hitScreen(double x, double y) {
        return super.hitScreen(x, y) || hitPopup(x, y);
    }

    @Override
    public void mousePressed(MouseButton button, MousePosition position) {
        if (button != MouseButton.PRIMARY) {
            return;
        }
        if (hitPopup(position.screenX(), position.screenY())) {
            pending = choices.get((int) scroll + (int) ((position.screenY() - popupY) / ROW_HEIGHT));
        } else {
            togglePending = true;
        }
    }

    @Override
    public void mouseScrolled(MousePosition position, double rotation) {
        if (!open) {
            return;
        }
        scroll += rotation;
        clampScroll();
    }

    @Override
    public void update() {
        if (togglePending) {
            togglePending = false;
            if (open) {
                close();
            }
            else if (rows() > 0) {
                open = true;
                opened.run();
            }
        }
        if (pending != null) {
            selected = pending;
            pending = null;
            close();
            changed.accept(selected);
        }
    }

    @Override
    public void drawScreen(Graphics2D graphics, int width, int height) {
        paintBox(graphics, x(), y(), width(), height(), new Color(38, 47, 63));
        Label.drawIn(graphics, selected == null ? emptyCaption : selected.toString(), x(), y(), width() - 24, height());
        Label.drawIn(graphics, open ? "^" : "v", x() + width() - 22, y(), 22, height());
        if (!open) {
            return;
        }
        for (int i = 0; i < rows(); i++) {
            T item = choices.get((int) scroll + i);
            double top = popupY + i * ROW_HEIGHT;
            Color color = Objects.equals(item, selected) ? new Color(59, 73, 96) : new Color(30, 39, 54);
            paintBox(graphics, x(), top, width(), ROW_HEIGHT, color);
            Label.drawIn(graphics, item.toString(), x(), top, width(), ROW_HEIGHT);
        }
    }
}
