package com.angellight.spacegame.app.ui;

import java.awt.Graphics2D;
import java.io.IOException;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

import com.angellight.engine.input.MouseButton;
import com.angellight.spacegame.app.LocalSaves;
import com.angellight.spacegame.client.ui.ActionButton;
import com.angellight.spacegame.client.ui.Dropdown;
import com.angellight.spacegame.client.ui.Label;
import com.angellight.spacegame.client.ui.MousePosition;
import com.angellight.spacegame.client.ui.Panel;
import com.angellight.spacegame.client.ui.ScrollableText;
import com.angellight.spacegame.client.ui.UIRegistry;

/** Screen-space save controls that queue operations on the locally hosted server. */
public final class SaveLoadPanel extends Panel {
    private static final int MARGIN = 12;
    private static final int INSET = 8;
    private static final DateTimeFormatter TIMESTAMP = DateTimeFormatter.ofPattern("'flight-'uuuuMMdd-HHmmss-SSS'Z'", Locale.ROOT).withZone(ZoneOffset.UTC);

    private final LocalSaves saves;
    private final Dropdown<String> files = new Dropdown<>(this::select, this::cancelOverwrite);
    private final ScrollableText directory = new ScrollableText();
    private final ScrollableText status = new ScrollableText();
    private final ActionButton save = new ActionButton(0, 0, 0, 0, true, "Save new", this::saveNew);
    private final ActionButton load = new ActionButton(0, 0, 0, 0, true, "Load", this::loadSelected);
    private final ActionButton overwrite = new ActionButton(0, 0, 0, 0, true, "Overwrite", this::overwriteSelected);
    private final ActionButton refresh = new ActionButton(0, 0, 0, 0, true, "Refresh", this::refresh);
    private String selected;
    private String confirmedFilename;
    private PendingOperation pending;

    /**
     * Registers the panel as a screen target ahead of the thrust fallback.
     *
     * @param registry client UI registry that owns this panel and its child controls
     * @param saves local save service that queues operations on the in-process server
     */
    public SaveLoadPanel(UIRegistry registry, LocalSaves saves) {
        this.saves = Objects.requireNonNull(saves, "saves");
        directory.setText(saves.getDirectory().toString());
        layout(800, 600);
        registry.register(this);
        registry.register(directory);
        registry.register(status);
        registry.register(save);
        registry.register(load);
        registry.register(overwrite);
        registry.register(refresh);
        registry.register(files);
        refresh();
    }

    /** Selects one save and clears any pending overwrite confirmation. */
    private void select(String filename) {
        selected = filename;
        cancelOverwrite();
        status.setText("Selected " + filename);
    }

    /** Refreshes the visible save list and converts storage failures into panel status text. */
    private void refresh() {
        files.close();
        cancelOverwrite();
        try {
            List<String> names = refreshFiles();
            status.setText(names.isEmpty() ? "No saves yet." : "Select a save to load or overwrite.");
        } catch (IOException | SecurityException failure) {
            selected = null;
            setFiles(List.of());
            reportFailure("Could not list saves", failure);
        }
    }

    /** Reloads filenames while retaining the selection only if that save still exists. */
    private List<String> refreshFiles() throws IOException {
        List<String> names = saves.listSaves();
        if (selected != null && !names.contains(selected)) {
            selected = null;
        }
        setFiles(names);
        return names;
    }

    /** Updates the dropdown caption and its current filename selection. */
    private void setFiles(List<String> names) {
        files.setEmptyCaption(names.isEmpty() ? "No save files" : "Select a save");
        files.setChoices(names, selected);
    }

    /** Creates a unique timestamped save name before starting an asynchronous save request. */
    private void saveNew() {
        cancelOverwrite();
        // The suffix also distinguishes saves made by different clients at the same time.
        String filename = TIMESTAMP.format(Instant.now()) + "-" + UUID.randomUUID().toString().substring(0, 8) + ".save";
        save(filename, false);
    }

    /** Requires a second explicit activation before replacing the selected save. */
    private void overwriteSelected() {
        if (pending != null) {
            return;
        }
        if (selected == null) {
            status.setText("Select a save to overwrite.");
            return;
        }
        if (!selected.equals(confirmedFilename)) {
            confirmedFilename = selected;
            overwrite.setCaption("Confirm");
            status.setText("Click Confirm to overwrite " + selected);
            return;
        }
        cancelOverwrite();
        save(selected, true);
    }

    /** Starts one save request and disables further file operations until it completes. */
    private void save(String filename, boolean replace) {
        if (pending != null) {
            return;
        }
        files.close();
        pending = new PendingOperation(filename, false, saves.save(filename, replace));
        status.setText("Saving " + filename);
    }

    /** Publishes successful completion and refreshes the visible files without hiding refresh errors. */
    private void reportSaved(String filename) {
        selected = filename;
        status.setText("Saved " + filename);
        try {
            refreshFiles();
        } catch (IOException | SecurityException failure) {
            reportFailure("Saved " + filename + ". Could not refresh the list", failure);
        }
    }

    /** Starts a load request for the current filename; completion is reported from the UI update. */
    private void loadSelected() {
        if (pending != null) {
            return;
        }
        files.close();
        cancelOverwrite();
        if (selected == null) {
            status.setText("Select a save to load.");
            return;
        }
        pending = new PendingOperation(selected, true, saves.load(selected));
        status.setText("Loading " + selected);
    }

    @Override
    public void prepareFrame() {
        if (pending == null || !pending.result().isDone()) {
            return;
        }
        PendingOperation operation = pending;
        pending = null;
        try {
            operation.result().join();
            if (operation.load()) {
                status.setText("Loaded " + operation.filename());
            }
            else {
                reportSaved(operation.filename());
            }
        } catch (CompletionException failure) {
            reportFailure((operation.load() ? "Could not load " : "Could not save ") + operation.filename(), failure.getCause());
        }
    }

    @Override
    public void mousePressed(MouseButton button, MousePosition position) {
        files.close();
        cancelOverwrite();
    }

    @Override
    public void cancelPointerInput() {
        cancelOverwrite();
    }

    /** Clears the two-step overwrite state when selection or pointer interaction changes. */
    private void cancelOverwrite() {
        if (confirmedFilename == null) {
            return;
        }
        confirmedFilename = null;
        overwrite.setCaption("Overwrite");
        status.setText("Overwrite cancelled.");
    }

    /** Shows an operation and its most useful available failure detail in the panel. */
    private void reportFailure(String operation, Throwable failure) {
        String cause = failure.getMessage();
        if (cause == null || cause.isBlank()) {
            cause = failure.getClass().getSimpleName();
        }
        status.setText(operation + ". " + cause);
    }

    private record PendingOperation(String filename, boolean load, CompletableFuture<Void> result) { }

    /** Returns the current save/load status text for local inspection. */
    String getStatus() {
        return status.getText();
    }

    @Override
    public void drawScreen(Graphics2D graphics, int width, int height) {
        layout(width, height);
        super.drawScreen(graphics, width, height);
        Label.drawIn(graphics, "Save games", x() + INSET, y() + 4, width() - 2 * INSET, 20);
    }

    /** Recomputes child bounds from the current viewport and clamps every row to panel height. */
    private void layout(int viewportWidth, int viewportHeight) {
        int width = Math.max(0, Math.min(346, (viewportWidth - 3 * MARGIN) / 2));
        setBounds(viewportWidth - width - MARGIN, MARGIN, width, Math.min(174, viewportHeight - 2 * MARGIN));
        double left = x() + INSET;
        double content = Math.max(0, width - 2 * INSET);
        directory.setBounds(left, y() + 24, content, rowHeight(24, 34));
        files.setBounds(left, y() + 62, content, rowHeight(62, 24));
        files.layoutPopup(y() + 86, viewportHeight);
        status.setBounds(left, y() + 120, content, rowHeight(120, 48));
        double buttonWidth = Math.max(0, (content - 12) / 4);
        layoutButton(save, left, buttonWidth);
        layoutButton(load, left + buttonWidth + 4, buttonWidth);
        layoutButton(overwrite, left + 2 * (buttonWidth + 4), buttonWidth);
        layoutButton(refresh, left + 3 * (buttonWidth + 4), buttonWidth);
    }

    /** Applies the shared button row geometry and hides buttons with no available width. */
    private void layoutButton(ActionButton button, double left, double width) {
        double height = rowHeight(90, 24);
        button.setPosition(left, y() + 90);
        button.setSize(width, height);
        button.setVisible(width > 0 && height > 0);
    }

    /** Returns the portion of a fixed-height row that fits within the panel. */
    private double rowHeight(int offset, int height) {
        return Math.max(0, Math.min(height, height() - offset));
    }
}
