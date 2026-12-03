package com.angellight.spacegame.ui;

/**
 * Pointer coordinates for one routed input sample. Check the availability flag
 * for the coordinate space before reading its coordinates.
 *
 * @param screenKnown whether the viewport position is available
 * @param screenX viewport pixels from the left edge
 * @param screenY viewport pixels from the top edge
 * @param worldKnown whether the world position is available
 * @param worldX absolute world X, increasing to the right
 * @param worldY absolute world Y, increasing upward
 */
public record MousePosition(boolean screenKnown, double screenX, double screenY, boolean worldKnown, double worldX, double worldY) {
}
