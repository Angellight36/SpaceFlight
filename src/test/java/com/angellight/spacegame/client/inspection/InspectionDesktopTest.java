package com.angellight.spacegame.client.inspection;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import java.awt.Color;
import java.awt.Container;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.Window;
import java.awt.event.WindowEvent;
import java.awt.image.BufferedImage;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import javax.swing.JFrame;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import com.angellight.spacegame.Main;

class InspectionDesktopTest {
    @Test
    void launcherPaintsCustomInspectionAndHudInTheEngineView() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless(), "requires a desktop graphics environment");
        LaunchCheck check = new LaunchCheck();
        Set<Thread> existingThreads = Thread.getAllStackTraces().keySet();
        Thread serverThread;
        SwingUtilities.invokeAndWait(check::open);
        try {
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            do {
                SwingUtilities.invokeAndWait(check::sample);
                if (check.hudVisible) {
                    break;
                }
                Thread.sleep(20);
            } while (System.nanoTime() < deadline);
            assertTrue(check.hudVisible, "The first server publication should drive the HUD");
            serverThread = findServerThread(existingThreads);
            assertNotNull(serverThread, "The local server should have its own Engine scheduler thread");
        } finally {
            SwingUtilities.invokeAndWait(check::close);
        }
        serverThread.join(5000);
        assertFalse(serverThread.isAlive(), "Closing the local window should stop its server scheduler");
    }

    private static Thread findServerThread(Set<Thread> existingThreads) {
        for (Thread thread : Thread.getAllStackTraces().keySet()) {
            if (thread.getName().equals("Engine-Loop") && !existingThreads.contains(thread)) {
                return thread;
            }
        }
        return null;
    }

    private static final class LaunchCheck {
        private JFrame window;
        private boolean hudVisible;

        private void open() {
            Main.main(new String[] {"--environment=empty-space"});
            window = findGameWindow();
            assertNotNull(window, "SpaceFlight did not open its desktop window");
            assertEquals(0, window.getContentPane().getComponentCount(), "Inspection is drawn through the registry");
        }

        private void sample() { hudVisible = hudIsVisible(window.getContentPane()); }

        private void close() {
            window.dispatchEvent(new WindowEvent(window, WindowEvent.WINDOW_CLOSING));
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

    private static boolean hudIsVisible(Container view) {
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
        assertEquals(new Color(14, 18, 27).getRGB(), image.getRGB(15, 20));
        assertEquals(new Color(14, 18, 27).getRGB(), image.getRGB(width - 25, 20));
        double scale = Math.min(1, Math.min((width - 24d) / 346, (height - 24d) / 414));
        int centerX = (int) Math.round(width - 12 - 346 * scale + 76 * scale);
        int centerY = (int) Math.round(height - 12 - 414 * scale + 75 * scale);
        return containsColorNear(image, Color.ORANGE, centerX, centerY, (int) Math.ceil(55 * scale));
    }

    private static boolean containsColorNear(BufferedImage image, Color color, int centerX, int centerY, int radius) {
        for (int y = Math.max(0, centerY - radius); y <= Math.min(image.getHeight() - 1, centerY + radius); y++) {
            for (int x = Math.max(0, centerX - radius); x <= Math.min(image.getWidth() - 1, centerX + radius); x++) {
                if (image.getRGB(x, y) == color.getRGB()) {
                    return true;
                }
            }
        }
        return false;
    }
}
