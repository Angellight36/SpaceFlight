package com.angellight.spacegame.client;

import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.util.Locale;
import java.util.function.LongSupplier;
import com.angellight.spacegame.client.ui.UIComponent;

/** Reports connection progress and missing authoritative publications independently of local camera responsiveness. */
final class ClientStatus implements UIComponent {
    private final LongSupplier clock;
    private String message = "Connecting to SpaceFlight server...";
    private Long publicationNanos;

    ClientStatus() { this(System::nanoTime); }
    ClientStatus(LongSupplier clock) { this.clock = clock; }

    /** Displays protocol-verification progress and clears any previous publication time. */
    void awaitingHandshake() { message = "Verifying SpaceFlight connection..."; publicationNanos = null; }
    /** Displays the wait for the first authoritative world publication. */
    void awaitingWorld() { message = "Waiting for authoritative world..."; }
    /** Clears connection progress text and records the latest applied publication time. */
    void published() { message = ""; publicationNanos = clock.getAsLong(); }
    /** Displays a disconnection or handshake failure and stops publication-age reporting. */
    void disconnected(String reason, boolean assigned) {
        message = (assigned ? "Disconnected: " + reason + ". Restart the client to reconnect." : "Connection failed during protocol verification: " + reason);
        publicationNanos = null;
    }

    /** Returns current connection text or a stall warning once a publication is at least two seconds old. */
    String message() {
        if (!message.isEmpty()) {
            return message;
        }
        double age = (clock.getAsLong() - publicationNanos) / 1e9;
        return age < 2 ? "" : String.format(Locale.ROOT, "No authoritative update for %.1f s. Server or connection may be stalled.", age);
    }

    @Override
    public void drawScreen(Graphics2D graphics, int width, int height) {
        String text = message();
        if (text.isEmpty()) {
            return;
        }
        Graphics2D drawing = (Graphics2D) graphics.create();
        try {
            drawing.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 12));
            int boxWidth = Math.min(width - 24, drawing.getFontMetrics().stringWidth(text) + 20);
            int left = Math.max(12, width - boxWidth - 12);
            drawing.setColor(new Color(28, 17, 8, 240));
            drawing.fillRoundRect(left, 50, boxWidth, 30, 6, 6);
            drawing.setColor(new Color(255, 200, 120));
            drawing.drawString(text, left + 10, 70);
        } finally {
            drawing.dispose();
        }
    }
}
