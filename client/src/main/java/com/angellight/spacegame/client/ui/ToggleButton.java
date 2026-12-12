package com.angellight.spacegame.client.ui;

import java.util.Objects;
import java.util.function.Consumer;

/** Keeps a selected value independent of the underlying button's held state. */
public final class ToggleButton extends ActionButton {
    private final Consumer<Boolean> changed;
    private boolean selected;

    /**
     * Creates a button whose click switches a persistent selection on or off.
     *
     * @param x left edge of the element in its configured coordinate space
     * @param y top edge of the element in screen coordinates, or y origin in world coordinates
     * @param width horizontal size in the element's coordinate units
     * @param height vertical size in the element's coordinate units
     * @param screenSpace whether bounds use viewport pixels and screen hit testing instead of world coordinates
     * @param caption text displayed on the control
     * @param changed callback notified when a user click changes persistent selection
     */
    public ToggleButton(double x, double y, double width, double height, boolean screenSpace, String caption, Consumer<Boolean> changed) {
        super(x, y, width, height, screenSpace, caption, new NoAction());
        this.changed = Objects.requireNonNull(changed, "changed");
    }

    /** {@return the persistent selection, including after the mouse is released} */
    public boolean isSelected() { return selected; }

    /**
     * Synchronizes selection without notifying the change listener.
     *
     * @param selected persistent selection to display without emitting a user event
     */
    public void setSelected(boolean selected) { this.selected = selected; }

    @Override
    protected void activate() {
        selected = !selected;
        changed.accept(selected);
    }

    private static final class NoAction implements Runnable {
        @Override public void run() { }
    }
}
