package com.angellight.spacegame.ui;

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

import com.angellight.engine.input.MouseButton;
import com.angellight.spacegame.GameLoop;
import com.angellight.spacegame.serialization.SaveStorage;

/** Screen-space save controls that run after pointer routing and before the next simulation advance. */
public final class SaveLoadPanel extends Panel {
    private static final int MARGIN = 12;
    private static final int INSET = 8;
    private static final DateTimeFormatter TIMESTAMP = DateTimeFormatter.ofPattern("'flight-'uuuuMMdd-HHmmss-SSS'Z'", Locale.ROOT).withZone(ZoneOffset.UTC);

    private final GameLoop gameLoop;
    private final SaveStorage storage;
    private final Dropdown<String> files = new Dropdown<>(this::select, this::cancelOverwrite);
    private final ScrollableText directory = new ScrollableText();
    private final ScrollableText status = new ScrollableText();
    private final ActionButton save = new ActionButton(0, 0, 0, 0, true, "Save new", this::saveNew);
    private final ActionButton load = new ActionButton(0, 0, 0, 0, true, "Load", this::loadSelected);
    private final ActionButton overwrite = new ActionButton(0, 0, 0, 0, true, "Overwrite", this::overwriteSelected);
    private final ActionButton refresh = new ActionButton(0, 0, 0, 0, true, "Refresh", this::refresh);
    private String selected;
    private String confirmedFilename;
    private String loadingFilename;
    private CompletableFuture<Boolean> pendingLoad;

    /** Registers the panel as a screen target ahead of the thrust fallback. */
    public SaveLoadPanel(UIRegistry registry, GameLoop gameLoop, SaveStorage storage) {
        this.gameLoop = Objects.requireNonNull(gameLoop, "gameLoop");
        this.storage = Objects.requireNonNull(storage, "storage");
        directory.setText(storage.getSaveDirectory().toString());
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

    private void select(String filename) {
        selected = filename;
        cancelOverwrite();
        status.setText("Selected " + filename);
    }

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

    private List<String> refreshFiles() throws IOException {
        List<String> names = storage.listSaves();
        if (selected != null && !names.contains(selected)) selected = null;
        setFiles(names);
        return names;
    }

    private void setFiles(List<String> names) {
        files.setEmptyCaption(names.isEmpty() ? "No save files" : "Select a save");
        files.setChoices(names, selected);
    }

    private void saveNew() {
        cancelOverwrite();
        // The suffix also distinguishes saves made by different clients at the same time.
        String filename = TIMESTAMP.format(Instant.now()) + "-" + UUID.randomUUID().toString().substring(0, 8) + ".save";
        save(filename, false);
    }

    private void overwriteSelected() {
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

    private void save(String filename, boolean replace) {
        files.close();
        try {
            if (replace) storage.save(filename, gameLoop.getState());
            else storage.saveNew(filename, gameLoop.getState());
        } catch (IOException | IllegalArgumentException | IllegalStateException | SecurityException failure) {
            reportFailure("Could not save " + filename, failure);
            return;
        }
        selected = filename;
        status.setText("Saved " + filename);
        try {
            refreshFiles();
        } catch (IOException | SecurityException failure) {
            reportFailure("Saved " + filename + ". Could not refresh the list", failure);
        }
    }

    private void loadSelected() {
        files.close();
        cancelOverwrite();
        if (selected == null) {
            status.setText("Select a save to load.");
            return;
        }
        try {
            pendingLoad = gameLoop.requestStateReplacement(storage.load(selected));
            loadingFilename = selected;
            status.setText("Loading " + selected);
        } catch (IOException | IllegalArgumentException | SecurityException failure) {
            reportFailure("Could not load " + selected, failure);
        }
    }

    @Override
    public void prepareFrame() {
        if (pendingLoad == null || !pendingLoad.isDone()) return;
        if (pendingLoad.getNow(false)) status.setText("Loaded " + loadingFilename);
        else status.setText("Load did not install " + loadingFilename);
        pendingLoad = null;
        loadingFilename = null;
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

    private void cancelOverwrite() {
        if (confirmedFilename == null) return;
        confirmedFilename = null;
        overwrite.setCaption("Overwrite");
        status.setText("Overwrite cancelled.");
    }

    private void reportFailure(String operation, Exception failure) {
        String cause = failure.getMessage();
        if (cause == null || cause.isBlank()) cause = failure.getClass().getSimpleName();
        status.setText(operation + ". " + cause);
    }

    String getStatus() {
        return status.getText();
    }

    @Override
    public void drawScreen(Graphics2D graphics, int width, int height) {
        layout(width, height);
        super.drawScreen(graphics, width, height);
        Label.drawIn(graphics, "Save games", x() + INSET, y() + 4, width() - 2 * INSET, 20);
    }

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

    private void layoutButton(ActionButton button, double left, double width) {
        double height = rowHeight(90, 24);
        button.setPosition(left, y() + 90);
        button.setSize(width, height);
        button.setVisible(width > 0 && height > 0);
    }

    private double rowHeight(int offset, int height) {
        return Math.max(0, Math.min(height, height() - offset));
    }
}
