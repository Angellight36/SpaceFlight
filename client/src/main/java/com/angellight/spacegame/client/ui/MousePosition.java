package com.angellight.spacegame.client.ui;

/**
 * Pointer coordinates for one routed input sample. Check the availability flag
 * for the coordinate space before reading its coordinates.
 *
 * @param screenKnown whether this sample supplies a viewport position
 * @param screenX horizontal coordinate in pixels from the viewport's left edge, when available
 * @param screenY vertical coordinate in pixels from the viewport's top edge, when available
 * @param worldKnown whether this sample supplies a position in universe coordinates
 * @param worldX absolute universe x coordinate in meters, when available
 * @param worldY absolute universe y coordinate in meters, when available
 */
public record MousePosition(boolean screenKnown, double screenX, double screenY, boolean worldKnown, double worldX, double worldY) {
}
