package com.angellight.spacegame.client.ui;

import java.awt.Graphics2D;
import java.util.Objects;
import com.angellight.engine.input.MouseButton;
import com.angellight.engine.render.transform.WorldScale;

/** Runs an action once per press and draws a caption in the button's coordinate space. */
public class ActionButton extends Button {
    private double x;
    private double y;
    private double width;
    private double height;
    private final boolean screenSpace;
    private String caption;
    private final Runnable action;
    private boolean visible = true;
    private boolean enabled = true;
    private boolean pendingPress;

    /**
     * Creates a captioned action in screen pixels or world units according to {@code screenSpace}.
     *
     * @param x left edge of the element in its configured coordinate space
     * @param y top edge of the element in screen coordinates, or y origin in world coordinates
     * @param width horizontal size in the element's coordinate units
     * @param height vertical size in the element's coordinate units
     * @param screenSpace whether bounds use viewport pixels and screen hit testing instead of world coordinates
     * @param caption text displayed on the control
     * @param action callback invoked after input routing for an active button press
     */
    public ActionButton(double x, double y, double width, double height, boolean screenSpace, String caption, Runnable action) {
        super(x, y, width, height, screenSpace);
        this.screenSpace = screenSpace;
        this.caption = Objects.requireNonNull(caption, "caption");
        this.action = Objects.requireNonNull(action, "action");
        setPosition(x, y);
        setSize(width, height);
    }

    /**
     * Changes the caption without changing the hit area.
     *
     * @param caption text displayed on the control
     */
    public void setCaption(String caption) {
        this.caption = Objects.requireNonNull(caption, "caption");
    }

    /**
     * Hidden buttons are omitted from rendering and hit testing.
     *
     * @param visible whether the button is painted and available for pointer input
     */
    public void setVisible(boolean visible) {
        this.visible = visible;
    }

    /** Enables pointer activation while preserving the button's visibility. */
    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    @Override public boolean acceptsButton(MouseButton button) { return enabled && super.acceptsButton(button); }

    /** Moves both the interaction rectangle and caption together. */
    @Override
    public void setPosition(double x, double y) {
        super.setPosition(x, y);
        this.x = x;
        this.y = y;
    }

    /** Resizes both the interaction rectangle and caption area. */
    @Override
    public void setSize(double width, double height) {
        super.setSize(width, height);
        this.width = width;
        this.height = height;
    }

    /** Tests the screen-space area only while the button is visible. */
    @Override public boolean hitScreen(double x, double y) { return visible && super.hitScreen(x, y); }
    /** Tests the world-space area only while the button is visible. */
    @Override public boolean hitWorld(double x, double y) { return visible && super.hitWorld(x, y); }

    /** Records a captured press for processing after mouse routing. */
    @Override
    public void mousePressed(MouseButton button, MousePosition position) {
        super.mousePressed(button, position);
        pendingPress = true;
    }

    /** Runs the action once if the queued press is still active, visible and enabled. */
    @Override
    public void update() {
        boolean pressed = pendingPress;
        pendingPress = false;
        if (visible && enabled && pressed && buttonIsActive()) {
            activate();
        }
    }

    /** Discards an action queued before pointer input was cancelled. */
    @Override
    public void cancelPointerInput() {
        pendingPress = false;
    }

    /** Handles a new press after input routing is complete. */
    protected void activate() { action.run(); }

    /** Draws the visible button and caption in screen space. */
    @Override
    public void drawScreen(Graphics2D graphics, int width, int height) {
        if (!visible || !screenSpace) {
            return;
        }
        super.drawScreen(graphics, width, height);
        Label.drawIn(graphics, caption, x, y, this.width, this.height);
    }

    /** Draws the visible world-space button and a screen-scaled, upright caption. */
    @Override
    public void drawWorld(Graphics2D graphics, double cameraX, double cameraY, WorldScale scale) {
        if (!visible || screenSpace) {
            return;
        }
        super.drawWorld(graphics, cameraX, cameraY, scale);
        Graphics2D text = (Graphics2D) graphics.create();
        try {
            text.translate(x - cameraX, y - cameraY + height);
            double unit = scale.pixelsToWorld(1d);
            text.scale(unit, -unit);
            Label.drawIn(text, caption, 0, 0, scale.worldToPixels(width), scale.worldToPixels(height));
        } finally {
            text.dispose();
        }
    }
}
