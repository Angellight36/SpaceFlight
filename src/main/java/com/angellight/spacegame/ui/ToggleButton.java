package com.angellight.spacegame.ui;

import java.util.Objects;
import java.util.function.Consumer;

/** Keeps a selected value independent of the underlying button's held state. */
public final class ToggleButton extends ActionButton {
    private final Consumer<Boolean> changed;
    private boolean selected;

    public ToggleButton(double x, double y, double width, double height, boolean screenSpace, String caption, Consumer<Boolean> changed) {
        super(x, y, width, height, screenSpace, caption, new NoAction());
        this.changed = Objects.requireNonNull(changed, "changed");
    }

    /** Returns the persistent selection, including after the mouse is released. */
    public boolean isSelected() { return selected; }

    /** Synchronizes selection without notifying the change listener. */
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
