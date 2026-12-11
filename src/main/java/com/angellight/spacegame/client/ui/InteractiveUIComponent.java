package com.angellight.spacegame.client.ui;

import com.angellight.engine.input.MouseButton;

/**
 * A mouse target that can expose both screen and world hit areas. The registry
 * selects one owner per pressed button. Hit and eligibility checks should only
 * read state. Unused interaction callbacks do nothing by default.
 */
public interface InteractiveUIComponent extends UIComponent {
    /** Called before mouse routing to capture input state from the preceding tick. The default does nothing. */
    default void beginInputTick() { }

    /** Called once after mouse routing so a component can react to this tick's input. */
    default void update() { }

    /** Discards queued pointer work when routing is cancelled. Captures have already received release. */
    default void cancelPointerInput() { }

    /**
     * Tests the component's screen hit area. The default has no screen hit area.
     *
     * @param x viewport pixels from the left edge
     * @param y viewport pixels from the top edge
     * @return whether the point hits this component
     */
    default boolean hitScreen(double x, double y) { return false; }

    /**
     * Tests the component's world hit area. The default has no world hit area.
     *
     * @param x absolute world X, increasing to the right
     * @param y absolute world Y, increasing upward
     * @return whether the point hits this component
     */
    default boolean hitWorld(double x, double y) { return false; }

    /**
     * Tests a fallback area considered after screen and world hits. The default
     * has no fallback area.
     *
     * @param x viewport pixels from the left edge
     * @param y viewport pixels from the top edge
     * @return whether the point hits this component's fallback area
     */
    default boolean hitFallback(double x, double y) { return false; }

    /**
     * Filters new presses before hit testing.
     *
     * @param button logical button being pressed
     * @return whether this button can start a capture, true for every button by default
     */
    default boolean acceptsButton(MouseButton button) { return true; }

    /**
     * Determines whether this component can receive wheel input under the pointer.
     *
     * @return whether to consider this component for wheel routing, false by default
     */
    default boolean acceptsWheel() { return false; }

    /**
     * Called once after this component wins a press. The first drag sample can
     * follow in the same tick.
     *
     * @param button captured mouse button
     * @param position original press position, which may differ from the current pointer
     */
    default void mousePressed(MouseButton button, MousePosition position) { }

    /**
     * Called each tick while this component owns the button, including when the
     * pointer leaves its hit area.
     *
     * @param button captured mouse button
     * @param position current pointer position, which can have unavailable coordinates
     */
    default void mouseDragged(MouseButton button, MousePosition position) { }

    /**
     * Ends a capture on release, input loss, component removal, or a replacement press.
     *
     * @param button button whose interaction ended
     */
    default void mouseReleased(MouseButton button) { }

    /**
     * Called when this component gains hover or its sampled pointer position changes
     * while no mouse button is held.
     *
     * @param position current pointer position
     */
    default void mouseMoved(MousePosition position) { }

    /** Called when this component loses hover, including when a button is pressed or the component is removed. */
    default void mouseExited() { }

    /**
     * Receives wheel input if this component wins wheel routing at the current
     * pointer. Wheel routing is independent of button capture.
     *
     * @param position current pointer position
     * @param rotation signed wheel delta, including fractional rotations
     */
    default void mouseScrolled(MousePosition position, double rotation) { }
}
