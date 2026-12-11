package com.angellight.spacegame.client.ui;

import static org.junit.jupiter.api.Assertions.*;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import com.angellight.engine.input.MouseButton;
import com.angellight.engine.input.MouseInput;
import com.angellight.engine.render.transform.WorldScale;

class WidgetsTest {
    @Test
    void actionAndToggleFireOncePerPressOnTheirOwnCoordinateSpaces() {
        UIRegistry ui = new UIRegistry();
        Counter count = new Counter();
        ActionButton world = new ActionButton(100, 200, 10, 10, false, "World", count::increment);
        ToggleButton screen = new ToggleButton(10, 10, 30, 30, true, "Screen", count::select);
        ui.register(screen);
        ui.register(world);

        tick(ui, input(20, 20, 105, 205, 0, MouseButton.PRIMARY));
        assertTrue(screen.isSelected());
        assertTrue(screen.buttonIsActive());
        assertFalse(screen.buttonWasActive());
        assertEquals(0, count.actions);
        tick(ui, input(70, 70, 105, 205, 0, MouseButton.PRIMARY));
        assertTrue(screen.buttonWasActive());
        assertEquals(1, count.toggles);
        assertEquals(0, count.actions);
        tick(ui, input(70, 70, 105, 205, 0));
        assertFalse(screen.buttonIsActive());
        assertTrue(screen.isSelected());

        tick(ui, input(70, 70, 105, 205, 0, MouseButton.PRIMARY));
        tick(ui, input(70, 70, 105, 205, 0, MouseButton.PRIMARY));
        assertEquals(1, count.actions);
        tick(ui, input(70, 70, 105, 205, 0));
        tick(ui, input(20, 20, 105, 205, 0, MouseButton.PRIMARY));
        assertFalse(screen.isSelected());
        assertEquals(2, count.toggles);
    }

    @Test
    void scrollableTextClipsAndKeepsItsOffsetAfterContentRefresh() {
        UIRegistry ui = new UIRegistry();
        ScrollableText text = new ScrollableText();
        text.setBounds(10, 10, 240, 120);
        text.setText("Line of force data\n".repeat(60));
        ui.register(text);
        BufferedImage image = new BufferedImage(300, 170, BufferedImage.TYPE_INT_RGB);
        draw(ui, image);
        assertEquals(Color.BLACK.getRGB(), image.getRGB(15, 135));
        assertEquals(0, tick(ui, input(20, 20, 0, 0, 2)));
        assertEquals(96, text.getScrollOffset());
        text.setText("Updated line of force data\n".repeat(60));
        draw(ui, image);
        assertEquals(96, text.getScrollOffset());

        tick(ui, input(245, 15, 0, 0, 0, MouseButton.PRIMARY));
        tick(ui, input(290, 160, 0, 0, 0, MouseButton.PRIMARY));
        double bottom = text.getScrollOffset();
        assertTrue(bottom > 500);
        tick(ui, input(290, 160, 0, 0, 0));
        tick(ui, input(245, 15, 0, 0, 0));
        assertEquals(bottom, text.getScrollOffset());
        text.setText("Shorter content");
        draw(ui, image);
        assertEquals(0, text.getScrollOffset());
    }

    @Test
    void dropdownScrollsLongListsAndRoutesCoveredRowsBeforeTheBackground() {
        UIRegistry ui = new UIRegistry();
        Counter count = new Counter();
        ActionButton covered = new ActionButton(10, 80, 100, 22, true, "Behind popup", count::increment);
        Dropdown<String> dropdown = new Dropdown<>(count::choose, count::increment);
        dropdown.setBounds(10, 10, 100, 22);
        dropdown.layoutPopup(80, 132);
        dropdown.setChoices(List.of("zero", "one", "two", "three", "four"), "zero");
        ui.register(covered);
        ui.register(dropdown);

        tick(ui, input(20, 20, 0, 0, 0, MouseButton.PRIMARY));
        tick(ui, input(20, 20, 0, 0, 0));
        assertEquals(0, tick(ui, input(20, 90, 0, 0, 3)));
        tick(ui, input(20, 90, 0, 0, 0, MouseButton.PRIMARY));
        assertEquals("three", count.choice);
        assertEquals(1, count.actions);
    }

    @Test
    void worldButtonRendersRelativeToTheCamera() {
        ActionButton button = new ActionButton(1e12, 2e12, 5, 5, false, "", new Counter()::increment);
        BufferedImage image = new BufferedImage(100, 100, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        try {
            graphics.translate(50, 50);
            graphics.scale(2, -2);
            button.drawWorld(graphics, 1e12, 2e12, new WorldScale(2));
        } finally {
            graphics.dispose();
        }
        assertEquals(Color.GRAY.getRGB(), image.getRGB(54, 46));
        assertEquals(Color.BLACK.getRGB(), image.getRGB(46, 54));
    }

    private static void draw(UIRegistry ui, BufferedImage image) {
        Graphics2D graphics = image.createGraphics();
        try {
            ui.drawScreen(graphics, image.getWidth(), image.getHeight());
        } finally {
            graphics.dispose();
        }
    }

    private static double tick(UIRegistry ui, MouseInput mouse) {
        ui.beginInputTick();
        double wheel = ui.routeMouse(mouse);
        ui.update();
        return wheel;
    }

    private static MouseInput input(double x, double y, double worldX, double worldY, double wheel, MouseButton... buttons) {
        return new MouseInput(true, worldX, worldY, x, y, Set.of(buttons), wheel);
    }

    private static final class Counter {
        private int actions;
        private int toggles;
        private String choice;
        private void increment() { actions++; }
        private void select(boolean selected) { toggles++; }
        private void choose(String choice) { this.choice = choice; }
    }
}
