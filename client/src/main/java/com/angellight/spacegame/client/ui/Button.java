package com.angellight.spacegame.client.ui;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.geom.Rectangle2D;
import com.angellight.engine.input.MouseButton;
import com.angellight.engine.render.transform.WorldScale;

/** Tracks the current pressed state and its value at the start of the input tick. */
public class Button implements InteractiveUIComponent {
    private double x;
    private double y;
    private double width;
    private double height;

    private boolean active = false;
    private boolean previouslyActive;
    private final boolean screenSpace;
    private Color inactiveColor = Color.GRAY;

    private Color activeColor = Color.DARK_GRAY;

    /**
     * Creates a rectangular target in screen pixels or world coordinates according to screenSpace.
     *
     * @param x left edge of the element in its configured coordinate space
     * @param y top edge of the element in screen coordinates, or y origin in world coordinates
     * @param width horizontal size in the element's coordinate units
     * @param height vertical size in the element's coordinate units
     * @param screenSpace whether bounds use viewport pixels and screen hit testing instead of world coordinates
     */
    public Button(double x, double y, double width, double height, boolean screenSpace) {
        this.x = x;
        this.y = y;
        this.width = width;
        this.height = height;
        this.screenSpace = screenSpace;
    }

    /** Accepts the primary mouse button for capture. */
    @Override
    public boolean acceptsButton(MouseButton button) {
        return button == MouseButton.PRIMARY;
    }

    /** Captures the current state before this tick's mouse events can change it. */
    @Override
    public void beginInputTick() {
        previouslyActive = active;
    }
    /** {@return the current pressed state} */
    public boolean buttonIsActive() {
        return active;
    }

    /** {@return the state captured at the start of the current input tick} */
    public boolean buttonWasActive() {
        return previouslyActive;
    }

    /** Tests the rectangular hit area when the button uses screen coordinates. */
    @Override
    public boolean hitScreen(double x, double y) {
        return screenSpace && contains(x, y);
    }

    /** Tests the rectangular hit area when the button uses world coordinates. */
    @Override
    public boolean hitWorld(double x, double y) {
        return !screenSpace && contains(x, y);
    }

    /** Marks the button active when it wins pointer capture. */
    @Override
    public void mousePressed(MouseButton button, MousePosition position) {
        active = true;
    }

    /** Clears the active state when pointer capture ends. */
    @Override
    public void mouseReleased(MouseButton button) {
        active = false;
    }

    /**
     * Sets the colors used for inactive and pressed states.
     *
     * @param inactiveColor fill color while the button is not pressed
     * @param activeColor fill color while a pointer press is active
     */
    public void setColors(Color inactiveColor, Color activeColor) {
        this.inactiveColor = inactiveColor;
        this.activeColor = activeColor;
    }

    /**
     * Moves the button in its configured screen or world coordinate space.
     *
     * @param x left edge of the element in its configured coordinate space
     * @param y top edge of the element in screen coordinates, or y origin in world coordinates
     */
    public void setPosition(double x, double y) {
        this.x = x;
        this.y = y;
    }

    /**
     * Sets the rectangle dimensions in the button's configured coordinate space.
     *
     * @param width horizontal size in the element's coordinate units
     * @param height vertical size in the element's coordinate units
     */
    public void setSize(double width, double height) {
        this.width = width;
        this.height = height;
    }
    /** Draws the button in screen coordinates when configured for screen space. */
    @Override
    public void drawScreen(Graphics2D graphics, int width, int height) {
        if (screenSpace) {
            drawButton(graphics, x, y);
        }
    }

    /** Draws the button relative to the camera when configured for world space. */
    @Override
    public void drawWorld(Graphics2D graphics, double cameraX, double cameraY, WorldScale scale) {
        if (!screenSpace) {
            drawButton(graphics, x - cameraX, y - cameraY);
        }
    }

    /** Draws the current state using a temporary graphics context. */
    private void drawButton(Graphics2D graphics, double drawX, double drawY) {
        Graphics2D g = (Graphics2D) graphics.create();

        g.setColor(active ? activeColor : inactiveColor);
        g.fill(new Rectangle2D.Double(drawX, drawY, width, height));

        g.dispose();
    }

    /** Tests the closed rectangular bounds in the button's own coordinate space. */
    private boolean contains(double x, double y) {
        return x >= this.x && x <= this.x + width && y >= this.y && y <= this.y + height;
    }
}
