package com.angellight.spacegame.ui;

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

    public Button(double x, double y, double width, double height, boolean screenSpace) {
        this.x = x;
        this.y = y;
        this.width = width;
        this.height = height;
        this.screenSpace = screenSpace;
    }

    @Override
    public boolean acceptsButton(MouseButton button) {
        return button == MouseButton.PRIMARY;
    }

    /** Captures the current state before this tick's mouse events can change it. */
    @Override
    public void beginInputTick() {
        previouslyActive = active;
    }
    /** Returns the current pressed state. */
    public boolean buttonIsActive() {
        return active;
    }

    /** Returns the state captured at the start of the current input tick. */
    public boolean buttonWasActive() {
        return previouslyActive;
    }

    @Override
    public boolean hitScreen(double x, double y) {
        return screenSpace && contains(x, y);
    }

    @Override
    public boolean hitWorld(double x, double y) {
        return !screenSpace && contains(x, y);
    }

    @Override
    public void mousePressed(MouseButton button, MousePosition position) {
        active = true;
    }

    @Override
    public void mouseReleased(MouseButton button) {
        active = false;
    }

    public void setColors(Color inactiveColor, Color activeColor) {
        this.inactiveColor = inactiveColor;
        this.activeColor = activeColor;
    }

    public void setPosition(double x, double y) {
        this.x = x;
        this.y = y;
    }

    public void setSize(double width, double height) {
        this.width = width;
        this.height = height;
    }
    @Override
    public void drawScreen(Graphics2D graphics, int width, int height) {
        if (screenSpace) {
            drawButton(graphics, x, y);
        }
    }

    @Override
    public void drawWorld(Graphics2D graphics, double cameraX, double cameraY, WorldScale scale) {
        if (!screenSpace) {
            drawButton(graphics, x - cameraX, y - cameraY);
        }
    }

    private void drawButton(Graphics2D graphics, double drawX, double drawY) {
        Graphics2D g = (Graphics2D) graphics.create();

        g.setColor(active ? activeColor : inactiveColor);
        g.fill(new Rectangle2D.Double(drawX, drawY, width, height));

        g.dispose();
    }

    private boolean contains(double x, double y) {
        return x >= this.x && x <= this.x + width && y >= this.y && y <= this.y + height;
    }
}
