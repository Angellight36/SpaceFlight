package com.angellight.spacegame.inspection;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import java.awt.Color;
import java.awt.Container;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.Window;
import java.awt.event.WindowEvent;
import java.awt.image.BufferedImage;
import javax.swing.JFrame;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import com.angellight.spacegame.Main;

class InspectionDesktopTest {
    @Test
    void launcherPaintsCustomInspectionAndHudInTheEngineView() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless(), "requires a desktop graphics environment");
        SwingUtilities.invokeAndWait(new LaunchCheck());
    }

    private static final class LaunchCheck implements Runnable {
        @Override
        public void run() {
            Main.main(new String[] {"--environment=empty-space"});
            JFrame window = findGameWindow();
            assertNotNull(window, "SpaceFlight did not open its desktop window");
            try {
                Container view = window.getContentPane();
                assertEquals(0, view.getComponentCount(), "Inspection is drawn through the registry");
                assertHudIsVisible(view);
            } finally {
                window.dispatchEvent(new WindowEvent(window, WindowEvent.WINDOW_CLOSING));
            }
            assertFalse(window.isDisplayable());
        }
    }

    private static JFrame findGameWindow() {
        for (Window candidate : Window.getWindows()) {
            if (candidate instanceof JFrame frame && frame.isShowing() && frame.getTitle().equals("SpaceFlight")) {
                return frame;
            }
        }
        return null;
    }

    private static void assertHudIsVisible(Container view) {
        int width = view.getWidth();
        int height = view.getHeight();
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        try {
            view.paint(graphics);
        } finally {
            graphics.dispose();
        }
        // The empty-space HUD's orange force origin is distinct from the ship at the view center.
        assertEquals(Color.ORANGE.getRGB(), image.getRGB(width - 282, height - 315));
        assertEquals(new Color(14, 18, 27).getRGB(), image.getRGB(15, 20));
        assertEquals(new Color(14, 18, 27).getRGB(), image.getRGB(width - 25, 20));
    }
}
