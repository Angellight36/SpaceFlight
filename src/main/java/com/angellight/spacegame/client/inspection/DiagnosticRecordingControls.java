package com.angellight.spacegame.client.inspection;

// TODO [DAMAGE-REWORK] Review this code when reworking damage and collision results.

import java.awt.Color;
import java.awt.Graphics2D;
import java.util.EnumMap;
import java.util.StringJoiner;

import com.angellight.spacegame.network.DiagnosticCapturePacket;
import com.angellight.spacegame.snapshot.EntitySnapshot;
import com.angellight.spacegame.client.ui.ActionButton;
import com.angellight.spacegame.client.ui.Label;
import com.angellight.spacegame.client.ui.UIComponent;
import com.angellight.spacegame.client.ui.UIRegistry;

/** Displays the draft recording options and the configuration accepted by the local server. */
final class DiagnosticRecordingControls implements UIComponent {
    private static final int GAP = 6;
    private static final int ROW_HEIGHT = 24;
    private static final int ROW_STEP = 28;
    private static final Color ENABLED = new Color(38, 47, 63);
    private static final Color PRESSED = new Color(59, 73, 96);
    private static final Color DISABLED = new Color(25, 32, 44);

    private final EntityInspection inspection;
    private final DiagnosticRecordingControl control;
    private final ActionButton follow;
    private final ActionButton fixed;
    private final ActionButton selectAll;
    private final EnumMap<Category, ActionButton> categories = new EnumMap<>(Category.class);
    private final ActionButton recording;
    private int categoryMask = DiagnosticCapturePacket.KINEMATICS | DiagnosticCapturePacket.STRUCTURE;
    private boolean followControlledShip = true;
    private int x;
    private int contentWidth;
    private int bottom;
    private int targetY;
    private int countY;
    private int countWidth;
    private int actionY;

    DiagnosticRecordingControls(UIRegistry registry, EntityInspection inspection, DiagnosticRecordingControl control) {
        this.inspection = inspection;
        this.control = control;
        registry.register(this);
        follow = addButton(registry, this::selectFollow);
        fixed = addButton(registry, this::selectFixed);
        selectAll = addButton(registry, this::toggleAll);
        for (Category category : Category.values()) {
            categories.put(category, addButton(registry, new ToggleCategory(category)));
        }
        recording = addButton(registry, this::toggleRecording);
    }

    private static ActionButton addButton(UIRegistry registry, Runnable action) {
        ActionButton button = new ActionButton(0, 0, 0, 0, true, "", action);
        registry.register(button);
        return button;
    }

    /** Fits the recorder inside the inspection panel and returns the top of the diagnostics below it. */
    int layout(int x, int top, int width, int bottom) {
        this.x = x;
        contentWidth = width;
        this.bottom = bottom;
        int modeWidth = Math.max(0, width - GAP);
        int followWidth = Math.min(modeWidth, Math.max(158, modeWidth / 2));
        place(follow, x, top, followWidth);
        place(fixed, x + followWidth + GAP, top, modeWidth - followWidth);
        targetY = top + 26;

        countY = top + 46;
        int bulkWidth = Math.min(100, width / 2);
        countWidth = Math.max(0, width - bulkWidth - GAP);
        place(selectAll, x + width - bulkWidth, countY, bulkWidth);
        int columns = width >= 396 ? 4 : 2;
        int categoryWidth = Math.max(0, (width - (columns - 1) * GAP) / columns);
        int categoryTop = countY + ROW_STEP;
        int index = 0;
        for (ActionButton button : categories.values()) {
            place(button, x + index % columns * (categoryWidth + GAP), categoryTop + index / columns * ROW_STEP, categoryWidth);
            index++;
        }
        actionY = categoryTop + ((index + columns - 1) / columns) * ROW_STEP;
        place(recording, x, actionY, width);
        return actionY + 70;
    }

    private void place(ActionButton button, int x, int y, int width) {
        int height = Math.max(0, Math.min(ROW_HEIGHT, bottom - y));
        button.setPosition(x, y);
        button.setSize(width, height);
        button.setVisible(width > 0 && height > 0);
    }

    @Override
    public void prepareFrame() {
        DiagnosticCapturePacket request = control.recordingRequest();
        int shownMask = request == null ? categoryMask : request.categoryMask();
        boolean follows = request == null ? followControlledShip : request.target() == DiagnosticCapturePacket.Target.CONTROLLED_SPACECRAFT;
        boolean editable = canConfigure();
        style(follow, (follows ? "◉ " : "○ ") + "Follow controlled ship", editable);
        style(fixed, (follows ? "○ " : "◉ ") + "Fixed body", editable);
        for (var entry : categories.entrySet()) {
            Category category = entry.getKey();
            style(entry.getValue(), ((shownMask & category.bit) != 0 ? "☑ " : "☐ ") + category.label, editable);
        }
        String bulkCaption = shownMask == DiagnosticCapturePacket.ALL_CATEGORIES ? "Deselect all" : "Select all";
        style(selectAll, editable ? bulkCaption : "Settings locked", editable);

        boolean active = control.isRecording();
        boolean pending = control.isRecordingRequestPending();
        String action = active ? "Stop recording" : "Start recording";
        if (pending) action = active ? "Stopping recording…" : "Starting recording…";
        style(recording, action, !pending && (active || shownMask != 0));
    }

    private static void style(ActionButton button, String caption, boolean enabled) {
        button.setCaption(caption);
        button.setEnabled(enabled);
        button.setColors(enabled ? ENABLED : DISABLED, enabled ? PRESSED : DISABLED);
    }

    @Override
    public void drawScreen(Graphics2D graphics, int width, int height) {
        DiagnosticCapturePacket request = control.recordingRequest();
        int shownMask = request == null ? categoryMask : request.categoryMask();
        boolean active = control.isRecording();
        drawLabel(graphics, targetDescription(request, active), targetY, contentWidth, 18);
        drawLabel(graphics, Integer.bitCount(shownMask) + "/" + categories.size() + " categories enabled", countY, countWidth, ROW_HEIGHT);
        if (active && request != null) {
            StringJoiner names = new StringJoiner(", ");
            for (Category category : categories.keySet()) {
                if ((shownMask & category.bit) != 0) names.add(category.label);
            }
            drawLabel(graphics, names.toString(), actionY + 26, contentWidth, 18);
        } else if (shownMask == 0) {
            drawLabel(graphics, "Select at least one category to record.", actionY + 26, contentWidth, 18);
        }
        drawLabel(graphics, control.recordingStatus(), actionY + 44, contentWidth, 18);
    }

    private void drawLabel(Graphics2D graphics, String text, int y, int width, int height) {
        Label.drawIn(graphics, text, x, y, width, Math.min(height, bottom - y));
    }

    private String targetDescription(DiagnosticCapturePacket request, boolean active) {
        if (request != null) {
            String prefix = active ? "Recording · " : "Starting · ";
            if (request.target() == DiagnosticCapturePacket.Target.CONTROLLED_SPACECRAFT) {
                return prefix + "Follow " + control.controlledSpacecraftDescription();
            }
            long targetId = request.targetEntityId();
            for (EntitySnapshot entity : inspection.getEntities()) {
                if (entity.identity().id() == targetId) return prefix + "Fixed " + entity.identity().name();
            }
            return prefix + "Fixed body #" + targetId;
        }
        if (followControlledShip) return "Next target · Follow " + control.controlledSpacecraftDescription();
        EntitySnapshot observed = inspection.get();
        return observed == null ? "Select an observed body to record." : "Next target · Fixed " + observed.identity().name();
    }

    private boolean canConfigure() {
        return !control.isRecording() && !control.isRecordingRequestPending();
    }

    private void selectFollow() {
        if (canConfigure()) followControlledShip = true;
    }

    private void selectFixed() {
        if (canConfigure()) followControlledShip = false;
    }

    private void toggleAll() {
        if (canConfigure()) {
            categoryMask = categoryMask == DiagnosticCapturePacket.ALL_CATEGORIES ? 0 : DiagnosticCapturePacket.ALL_CATEGORIES;
        }
    }

    private void toggleRecording() {
        if (control.isRecordingRequestPending()) return;
        if (control.isRecording()) {
            control.stopRecording();
        } else if (categoryMask != 0) {
            EntitySnapshot observed = inspection.get();
            long observedId = observed == null ? -1 : observed.identity().id();
            control.startRecording(observedId, followControlledShip, categoryMask);
        }
    }

    private final class ToggleCategory implements Runnable {
        private final Category category;

        private ToggleCategory(Category category) { this.category = category; }

        @Override public void run() {
            if (canConfigure()) categoryMask ^= category.bit;
        }
    }

    private enum Category {
        KINEMATICS("Kinematics", DiagnosticCapturePacket.KINEMATICS),
        FORCES("Forces", DiagnosticCapturePacket.FORCES),
        CONTACTS("Contacts", DiagnosticCapturePacket.CONTACTS),
        STRUCTURE("Structure", DiagnosticCapturePacket.STRUCTURE);

        private final String label;
        private final int bit;

        Category(String label, int bit) {
            this.label = label;
            this.bit = bit;
        }
    }
}
