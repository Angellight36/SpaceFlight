package com.angellight.spacegame.ui;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.awt.Graphics2D;

import com.angellight.engine.input.MouseButton;
import com.angellight.engine.input.MouseInput;
import com.angellight.engine.render.transform.WorldScale;

/**
 * Draws components in registration order and routes each mouse interaction to one
 * target. Screen hits take priority over world hits, then fallback hits. The
 * most recently registered component wins ties within a hit space.
 */
public final class UIRegistry {

    private final List<UIComponent> components = new ArrayList<>();
    private final List<UIComponent> screenOverlays = new ArrayList<>();
    private final EnumMap<MouseButton, Capture> captures = new EnumMap<>(MouseButton.class);
    private final EnumSet<MouseButton> cancelledButtons = EnumSet.noneOf(MouseButton.class);
    private InteractiveUIComponent hovered;
    private MousePosition previousPosition;

    /**
     * Appends a component to the draw order. Registering the same instance again keeps its place.
     *
     * @param component component to register
     */
    public void register(UIComponent component) {
        Objects.requireNonNull(component, "component");
        if (indexOf(component) < 0) {
            components.add(component);
        }
    }

    /** Registers a component for normal input and draws it above every other screen component. */
    public void registerScreenOverlay(UIComponent component) {
        register(component);
        if (overlayIndexOf(component) < 0) {
            screenOverlays.add(component);
        }
    }

    /**
     * Removes a component and ends its hover and captures. A captured button stays
     * unowned until its next press, even if the component is registered again.
     *
     * @param component instance to remove
     */
    public void unregister(UIComponent component) {
        int index = indexOf(component);
        if (index < 0) {
            return;
        }
        components.remove(index);
        int overlayIndex = overlayIndexOf(component);
        if (overlayIndex >= 0) {
            screenOverlays.remove(overlayIndex);
        }
        if (hovered == component) {
            InteractiveUIComponent previous = hovered;
            hovered = null;
            previous.mouseExited();
        }
        for (MouseButton button : MouseButton.values()) {
            Capture capture = captures.get(button);
            if (capture != null && capture.target() == component) {
                // An unowned held button still waits for release or a new press.
                captures.put(button, new Capture(null, capture.press()));
                capture.target().mouseReleased(button);
            }
        }
    }

    private int indexOf(UIComponent component) {
        for (int index = 0; index < components.size(); index++) {
            if (components.get(index) == component) {
                return index;
            }
        }
        return -1;
    }

    private int overlayIndexOf(UIComponent component) {
        for (int index = 0; index < screenOverlays.size(); index++) {
            if (screenOverlays.get(index) == component) {
                return index;
            }
        }
        return -1;
    }

    /** Lets interactive components capture their previous state before routing this tick's input. */
    public void beginInputTick() {
        for (UIComponent component : components) {
            if (component instanceof InteractiveUIComponent interactive) {
                interactive.beginInputTick();
            }
        }
    }

    /** Cancels captures and queued actions, suppressing buttons held at cancellation until release. */
    public void cancelPointerInteractions(MouseInput mouse) {
        cancelledButtons.clear();
        cancelledButtons.addAll(mouse.getHeldButtons());
        for (MouseButton button : MouseButton.values()) endCapture(button);
        updateHover(null, null);
        for (UIComponent component : List.copyOf(components)) {
            if (component instanceof InteractiveUIComponent interactive) {
                interactive.cancelPointerInput();
            }
        }
    }

    /**
     * Routes one engine sample. Each pressed button retains its target until the
     * capture ends. Wheel input is routed separately at the current pointer.
     *
     * @param mouse current engine sample, including press anchors where available
     * @return unclaimed wheel rotation for camera zoom, or zero if none remains
     */
    public double routeMouse(MouseInput mouse) {
        MousePosition position = new MousePosition(mouse.isScreenPositionKnown(), mouse.getScreenX(), mouse.getScreenY(), mouse.isPositionKnown(), mouse.getWorldXDouble(), mouse.getWorldYDouble());
        for (MouseButton button : MouseButton.values()) {
            if (!mouse.isButtonDown(button)) {
                cancelledButtons.remove(button);
                endCapture(button);
                continue;
            }
            if (cancelledButtons.contains(button)) {
                continue;
            }

            Capture capture = captures.get(button);
            MouseInput.Press press = mouse.getPress(button);
            if (capture == null || (press != null && press != capture.press())) {
                endCapture(button);
                MousePosition start = position;
                if (press != null) {
                    start = new MousePosition(true, press.getScreenX(), press.getScreenY(), true, press.getWorldX(), press.getWorldY());
                }
                InteractiveUIComponent target = findTarget(start, button, false);
                captures.put(button, new Capture(target, press));
                if (target != null) {
                    target.mousePressed(button, start);
                }
            }

            capture = captures.get(button);
            if (capture != null && capture.target() != null) {
                capture.target().mouseDragged(button, position);
            }
        }

        updateHover(mouse.getHeldButtons().isEmpty() ? findTarget(position, null, false) : null, position);
        double rotation = mouse.getWheelRotation();
        if (rotation == 0) {
            return 0;
        }
        InteractiveUIComponent target = findTarget(position, null, true);
        if (target == null) {
            return rotation;
        }
        target.mouseScrolled(position, rotation);
        return 0;
    }

    /** Dispatches post-input work after press, drag, release and wheel events are routed. */
    public void update() {
        for (UIComponent component : List.copyOf(components)) {
            if (component instanceof InteractiveUIComponent interactive && indexOf(component) >= 0) {
                interactive.update();
            }
        }
    }

    private void endCapture(MouseButton button) {
        Capture capture = captures.remove(button);
        if (capture != null && capture.target() != null) {
            capture.target().mouseReleased(button);
        }
    }

    private void updateHover(InteractiveUIComponent target, MousePosition position) {
        InteractiveUIComponent previous = hovered;
        hovered = target;
        if (previous != null && previous != target) {
            previous.mouseExited();
        }
        if (target != null && hovered == target && (previous != target || !position.equals(previousPosition))) {
            target.mouseMoved(position);
        }
        previousPosition = position;
    }

    /** Later registrations are drawn last and win ties within the same hit space. */
    private InteractiveUIComponent findTarget(MousePosition position, MouseButton button, boolean wheel) {
        InteractiveUIComponent world = null;
        InteractiveUIComponent fallback = null;
        for (int index = components.size() - 1; index >= 0; index--) {
            if (!(components.get(index) instanceof InteractiveUIComponent target)) {
                continue;
            }
            if (button != null && !target.acceptsButton(button)) {
                continue;
            }
            if (wheel && !target.acceptsWheel()) {
                continue;
            }
            if (position.screenKnown() && target.hitScreen(position.screenX(), position.screenY())) {
                return target;
            }
            if (world == null && position.worldKnown() && target.hitWorld(position.worldX(), position.worldY())) {
                world = target;
            }
            if (fallback == null && position.screenKnown() && target.hitFallback(position.screenX(), position.screenY())) {
                fallback = target;
            }
        }
        return world != null ? world : fallback;
    }

    private record Capture(InteractiveUIComponent target, MouseInput.Press press) { }

    /** Prepares registered components once before drawing a frame. */
    public void prepareFrame() {
        for (UIComponent component : components) {
            component.prepareFrame();
        }
    }

    /**
     * Draws the world pass in registration order.
     *
     * @param graphics borrowed camera-relative world graphics with Y up
     * @param cameraX absolute world X at the viewport center
     * @param cameraY absolute world Y at the viewport center
     * @param scale current world-to-viewport scale
     */
    public void drawWorld(Graphics2D graphics, double cameraX, double cameraY, WorldScale scale) {
        for (UIComponent component : components) {
            component.drawWorld(graphics, cameraX, cameraY, scale);
        }
    }

    /**
     * Draws the world annotation pass above foreground entities, in registration order.
     *
     * @param graphics borrowed camera-relative world graphics with Y up
     * @param cameraX absolute world X at the viewport center
     * @param cameraY absolute world Y at the viewport center
     * @param scale current world-to-viewport scale
     */
    public void drawWorldAnnotations(Graphics2D graphics, double cameraX, double cameraY, WorldScale scale) {
        for (UIComponent component : components) {
            component.drawWorldAnnotations(graphics, cameraX, cameraY, scale);
        }
    }

    /**
     * Draws the final screen pass in registration order.
     *
     * @param graphics borrowed screen graphics with X right and Y down
     * @param width full viewport width in pixels
     * @param height full viewport height in pixels
     */
    public void drawScreen(Graphics2D graphics, int width, int height) {
        for (UIComponent component : components) {
            if (overlayIndexOf(component) < 0) {
                component.drawScreen(graphics, width, height);
            }
        }
        for (UIComponent overlay : screenOverlays) {
            overlay.drawScreen(graphics, width, height);
        }
    }
}
