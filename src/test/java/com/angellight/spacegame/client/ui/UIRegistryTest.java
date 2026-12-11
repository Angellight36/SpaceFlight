package com.angellight.spacegame.client.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.awt.geom.Rectangle2D;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.angellight.engine.input.MouseButton;
import com.angellight.engine.input.MouseInput;

class UIRegistryTest {
    private static final MouseButton PRIMARY = MouseButton.PRIMARY;
    private static final Rectangle2D HIT = new Rectangle2D.Double(0, 0, 20, 20);

    @Test
    void overlappingTargetsUseScreenThenWorldThenFallbackAndSkipPassiveComponents() {
        UIRegistry registry = new UIRegistry();
        Target panel = new Target(HIT, null, false);
        Target world = new Target(null, HIT, false);
        Target topPanel = new Target(HIT, null, false);
        Target fallback = new Target(null, null, true);
        registry.register(panel);
        registry.register(world);
        registry.register(topPanel);
        registry.register(fallback);
        registry.register(new PassiveOverlay());

        registry.routeMouse(mouse(10, 10, 0));
        assertEquals(1, topPanel.moves);
        assertEquals(0, world.moves);
        registry.routeMouse(mouse(10, 10, 0, PRIMARY));
        assertEquals(1, topPanel.presses);
        assertEquals(0, panel.presses);
        assertEquals(0, world.presses);
        assertEquals(0, fallback.presses);
        registry.routeMouse(mouse(10, 10, 0));

        registry.routeMouse(mouse(50, 10, 0, PRIMARY));
        assertEquals(1, world.presses);
        registry.routeMouse(mouse(50, 10, 0));
        registry.routeMouse(mouse(50, 50, 0, PRIMARY));
        assertEquals(1, fallback.presses);
    }

    @Test
    void originalPressPositionOwnsDragUntilReleaseAndAReclickIsASeparateCapture() {
        UIRegistry registry = new UIRegistry();
        Target panel = new Target(HIT, null, false);
        Target fallback = new Target(null, null, true);
        registry.register(panel);
        registry.register(fallback);
        MouseInput.Press start = new MouseInput.Press(5, 5, 5, 5);

        registry.routeMouse(new MouseInput(true, 50, 5, 50, 5, Set.of(PRIMARY), 0, Map.of(PRIMARY, start)));
        assertEquals(1, panel.presses);
        assertEquals(5, panel.pressPosition.screenX());
        assertEquals(50, panel.dragPosition.screenX());
        assertEquals(0, fallback.presses);

        MouseInput.Press reclick = new MouseInput.Press(50, 5, 50, 5);
        registry.routeMouse(new MouseInput(true, 5, 5, 5, 5, Set.of(PRIMARY), 0, Map.of(PRIMARY, reclick)));
        assertEquals(1, panel.releases);
        assertEquals(1, fallback.presses);
        assertEquals(5, fallback.dragPosition.screenX());
        registry.routeMouse(new MouseInput(false, 0, 0, Set.of()));
        assertEquals(1, fallback.releases);
    }

    @Test
    void wheelChoosesOneEligibleTargetAndDoesNotStealAnExistingDrag() {
        UIRegistry registry = new UIRegistry();
        Target bothSpaces = new Target(HIT, HIT, false);
        Target panel = new Target(HIT, null, false);
        registry.register(bothSpaces);
        registry.register(panel);
        registry.routeMouse(mouse(50, 10, 0, PRIMARY));
        assertEquals(1, bothSpaces.presses);
        assertEquals(0, registry.routeMouse(mouse(10, 10, -0.5, PRIMARY)));
        assertEquals(-0.5, panel.wheel);
        assertEquals(0, bothSpaces.wheel);
        assertEquals(10, bothSpaces.dragPosition.screenX());
        assertEquals(0, panel.presses);
        assertEquals(1.25, registry.routeMouse(mouse(50, 50, 1.25, PRIMARY)));
        assertEquals(50, bothSpaces.dragPosition.worldX());
    }

    private static MouseInput mouse(double screenX, double worldX, double wheel, MouseButton... buttons) {
        return new MouseInput(true, worldX, 5, screenX, 5, Set.of(buttons), wheel);
    }

    private static final class PassiveOverlay implements UIComponent {
        @Override public void drawScreen(java.awt.Graphics2D graphics, int width, int height) {
            graphics.drawRect(0, 0, width - 1, height - 1);
        }
    }

    private static final class Target implements InteractiveUIComponent {
        private final Rectangle2D screen;
        private final Rectangle2D world;
        private final boolean fallback;
        private int presses;
        private int releases;
        private int moves;
        private double wheel;
        private MousePosition pressPosition;
        private MousePosition dragPosition;

        private Target(Rectangle2D screen, Rectangle2D world, boolean fallback) {
            this.screen = screen;
            this.world = world;
            this.fallback = fallback;
        }

        @Override public boolean hitScreen(double x, double y) { return screen != null && screen.contains(x, y); }
        @Override public boolean hitWorld(double x, double y) { return world != null && world.contains(x, y); }
        @Override public boolean hitFallback(double x, double y) { return fallback; }
        @Override public boolean acceptsWheel() { return !fallback; }
        @Override public void mousePressed(MouseButton button, MousePosition position) { presses++; pressPosition = position; }
        @Override public void mouseDragged(MouseButton button, MousePosition position) { dragPosition = position; }
        @Override public void mouseReleased(MouseButton button) { releases++; }
        @Override public void mouseMoved(MousePosition position) { moves++; }
        @Override public void mouseScrolled(MousePosition position, double rotation) { wheel += rotation; }
    }
}
