package com.angellight.spacegame.client.ui;

import java.awt.Color;
import java.awt.Graphics2D;
import java.util.Locale;
import java.util.Objects;
import java.util.function.DoubleConsumer;
import com.angellight.engine.input.MouseButton;

/** A bounded decimal selector using +/- for tenths and the wheel for whole units. */
public final class NumericSelector extends Panel {
    private final double min;
    private final double max;
    private final DoubleConsumer changed;
    private double value;
    private double delta;

    /**
     * Creates a bounded numeric control, with its initial value synchronized before input is accepted.
     *
     * @param min lower bound for the displayed value
     * @param max upper bound for the displayed value
     * @param value value to display, clamped to the configured bounds
     * @param changed callback invoked after a user adjustment changes the bounded value
     */
    public NumericSelector(double min, double max, double value, DoubleConsumer changed) {
        this.min = min;
        this.max = max;
        this.changed = Objects.requireNonNull(changed, "changed");
        setValue(value);
    }

    /**
     * Synchronizes the displayed value without notifying the listener.
     *
     * @param value value to display, clamped to the configured bounds
     */
    public void setValue(double value) { this.value = Math.max(min, Math.min(max, value)); }

    @Override
    public void mousePressed(MouseButton button, MousePosition position) {
        if (button != MouseButton.PRIMARY) {
            return;
        }
        if (position.screenX() < x() + 24) {
            delta -= 0.1;
        }
        else if (position.screenX() >= x() + width() - 24) {
            delta += 0.1;
        }
    }

    @Override
    public void mouseScrolled(MousePosition position, double rotation) { delta -= rotation; }

    @Override
    public void update() {
        if (delta == 0) {
            return;
        }
        double before = value;
        setValue(Math.round((value + delta) * 10) / 10d);
        delta = 0;
        if (value != before) {
            changed.accept(value);
        }
    }

    @Override
    public void cancelPointerInput() {
        delta = 0;
    }

    @Override
    public void drawScreen(Graphics2D graphics, int width, int height) {
        paintBox(graphics, x(), y(), width(), height(), new Color(38, 47, 63));
        if (width() < 48) {
            return;
        }
        Label.drawIn(graphics, "-", x(), y(), 24, height());
        Label.drawIn(graphics, String.format(Locale.ROOT, "%.1f Hz", value), x() + 24, y(), width() - 48, height());
        Label.drawIn(graphics, "+", x() + width() - 24, y(), 24, height());
    }
}
