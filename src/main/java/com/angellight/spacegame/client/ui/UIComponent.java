package com.angellight.spacegame.client.ui;

import java.awt.Graphics2D;
import com.angellight.engine.render.transform.WorldScale;

/** A component with optional drawing passes. By default it draws nothing in each pass. */
public interface UIComponent {
    /** Called once before the drawing passes to capture shared paint data. The default does nothing. */
    default void prepareFrame() {
    }

    /**
     * Draws above background entities and below foreground entities.
     *
     * @param graphics borrowed graphics in camera-relative world units with Y up
     * @param cameraX absolute world X at the viewport center
     * @param cameraY absolute world Y at the viewport center
     * @param scale current world-to-viewport scale
     */
    default void drawWorld(Graphics2D graphics, double cameraX, double cameraY, WorldScale scale) {
    }

    /**
     * Draws world-space annotations above foreground entities, before screen overlays.
     *
     * @param graphics borrowed graphics in camera-relative world units with Y up
     * @param cameraX absolute world X at the viewport center
     * @param cameraY absolute world Y at the viewport center
     * @param scale current world-to-viewport scale
     */
    default void drawWorldAnnotations(Graphics2D graphics, double cameraX, double cameraY, WorldScale scale) {
    }

    /**
     * Draws above all world passes in viewport pixels, with the origin at the top left.
     *
     * @param graphics borrowed screen graphics with X right and Y down
     * @param width full viewport width in pixels
     * @param height full viewport height in pixels
     */
    default void drawScreen(Graphics2D graphics, int width, int height) {
    }
}
