package com.angellight.spacegame.ui;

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
    private boolean pendingPress;

    /** Creates a captioned action in screen pixels or world units according to {@code screenSpace}. */
    public ActionButton(double x, double y, double width, double height, boolean screenSpace, String caption, Runnable action) {
        super(x, y, width, height, screenSpace);
        this.screenSpace = screenSpace;
        this.caption = Objects.requireNonNull(caption, "caption");
        this.action = Objects.requireNonNull(action, "action");
        setPosition(x, y);
        setSize(width, height);
    }

    /** Changes the caption without changing the hit area. */
    public void setCaption(String caption) {
        this.caption = Objects.requireNonNull(caption, "caption");
    }

    /** Hidden buttons are omitted from rendering and hit testing. */
    public void setVisible(boolean visible) {
        this.visible = visible;
    }

    @Override
    public void setPosition(double x, double y) {
        super.setPosition(x, y);
        this.x = x;
        this.y = y;
    }

    @Override
    public void setSize(double width, double height) {
        super.setSize(width, height);
        this.width = width;
        this.height = height;
    }

    @Override public boolean hitScreen(double x, double y) { return visible && super.hitScreen(x, y); }
    @Override public boolean hitWorld(double x, double y) { return visible && super.hitWorld(x, y); }

    @Override
    public void mousePressed(MouseButton button, MousePosition position) {
        super.mousePressed(button, position);
        pendingPress = true;
    }

    @Override
    public void update() {
        boolean pressed = pendingPress;
        pendingPress = false;
        if (visible && pressed && buttonIsActive()) {
            activate();
        }
    }

    @Override
    public void cancelPointerInput() {
        pendingPress = false;
    }

    /** Handles a new press after input routing is complete. */
    protected void activate() { action.run(); }

    @Override
    public void drawScreen(Graphics2D graphics, int width, int height) {
        if (!visible || !screenSpace) {
            return;
        }
        super.drawScreen(graphics, width, height);
        Label.drawIn(graphics, caption, x, y, this.width, this.height);
    }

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
