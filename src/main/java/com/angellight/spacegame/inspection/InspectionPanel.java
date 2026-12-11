package com.angellight.spacegame.inspection;

import java.awt.Graphics2D;
import java.awt.HeadlessException;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import com.angellight.engine.input.MouseButton;
import com.angellight.spacegame.snapshot.EntityIdentity;
import com.angellight.spacegame.snapshot.EntitySnapshot;
import com.angellight.spacegame.snapshot.ForceBreakdownSnapshot;
import com.angellight.spacegame.network.DiagnosticCapturePacket;
import com.angellight.spacegame.navigation.NavigationReadout;
import com.angellight.spacegame.navigation.VelocityRepresentation;
import com.angellight.spacegame.ui.ActionButton;
import com.angellight.spacegame.ui.Dropdown;
import com.angellight.spacegame.ui.Label;
import com.angellight.spacegame.ui.MousePosition;
import com.angellight.spacegame.ui.NumericSelector;
import com.angellight.spacegame.ui.Panel;
import com.angellight.spacegame.ui.ScrollableText;
import com.angellight.spacegame.ui.ToggleButton;
import com.angellight.spacegame.ui.UIRegistry;

/** Renders and edits the game's inspection selection using registry-owned screen controls. */
public final class InspectionPanel extends Panel {
    private static final int LEFT = 12;
    private static final int INSET = 12;
    private static final int HEADER_HEIGHT = 218;
    private static final Choice AUTOMATIC = new Choice("Automatic nearest celestial", EntityInspection.ReferenceMode.AUTOMATIC, 0);
    private static final Choice UNIVERSE = new Choice("Universe", EntityInspection.ReferenceMode.UNIVERSE, 0);

    private final EntityInspection inspection;
    private final DiagnosticRecordingControl recordingControl;
    private final Dropdown<Choice> observed;
    private final Dropdown<Choice> reference;
    private final Dropdown<RepresentationChoice> velocityAxes;
    private final ToggleButton details;
    private final NumericSelector rate;
    private final ScrollableText readout = new ScrollableText();
    private final ActionButton copy;
    private final ToggleButton followControlled;
    private final ToggleButton kinematicsCategory;
    private final ToggleButton forcesCategory;
    private final ToggleButton contactsCategory;
    private final ToggleButton structureCategory;
    private final ActionButton recording;
    private ForceBreakdownSnapshot displayed;
    private NavigationReadout displayedNavigation;
    private EntitySnapshot displayedEntity;
    private List<EntitySnapshot> publication;
    private List<Choice> bodyChoices = List.of();
    private List<Choice> referenceChoices = List.of(AUTOMATIC, UNIVERSE);
    private int viewportWidth = 800;
    private int viewportHeight = 600;
    private boolean followControlledSpacecraft = true;
    private boolean recordingFollowsControlledSpacecraft = true;
    private String fixedRecordingTargetName = "";
    private boolean captureKinematics = true;
    private boolean captureForces;
    private boolean captureContacts;
    private boolean captureStructure = true;

    /**
     * Registers the panel and its controls in paint and hit order.
     *
     * @param registry client UI registry that will own the inspection widgets
     * @param inspection client-side selection and diagnostics model bound to the active publication
     */
    public InspectionPanel(UIRegistry registry, EntityInspection inspection) {
        this(registry, inspection, null);
    }

    /** Registers inspection and local diagnostic recording controls in paint and hit order. */
    public InspectionPanel(UIRegistry registry, EntityInspection inspection, DiagnosticRecordingControl recordingControl) {
        this.inspection = Objects.requireNonNull(inspection, "inspection");
        this.recordingControl = recordingControl;
        observed = new Dropdown<>(this::selectObserved, this::closeReference);
        reference = new Dropdown<>(this::selectReference, this::closeObserved);
        velocityAxes = new Dropdown<>(this::selectVelocityRepresentation, this::closeReference);
        details = new ToggleButton(0, 0, 0, 0, true, "Show diagnostics", this::setDetails);
        rate = new NumericSelector(0.1, 60, inspection.getDiagnosticRefreshHz(), inspection::setDiagnosticRefreshHz);
        copy = new ActionButton(0, 0, 0, 0, true, "Copy readout", this::copyReadout);
        followControlled = new ToggleButton(0, 0, 0, 0, true, "Follow controlled ship", this::setFollowControlled);
        kinematicsCategory = new ToggleButton(0, 0, 0, 0, true, "Kinematics", this::setKinematicsCategory);
        forcesCategory = new ToggleButton(0, 0, 0, 0, true, "Forces", this::setForcesCategory);
        contactsCategory = new ToggleButton(0, 0, 0, 0, true, "Contacts", this::setContactsCategory);
        structureCategory = new ToggleButton(0, 0, 0, 0, true, "Structure", this::setStructureCategory);
        recording = new ActionButton(0, 0, 0, 0, true, "Start recording", this::toggleRecording);
        details.setSelected(inspection.isDetailedForcesEnabled());
        kinematicsCategory.setSelected(captureKinematics);
        structureCategory.setSelected(captureStructure);
        layout();
        registry.register(this);
        registry.register(details);
        registry.register(rate);
        registry.register(copy);
        registry.register(followControlled);
        registry.register(kinematicsCategory);
        registry.register(forcesCategory);
        registry.register(contactsCategory);
        registry.register(structureCategory);
        registry.register(recording);
        registry.register(readout);
        // Popups are drawn and hit above the details area.
        registry.register(observed);
        registry.register(reference);
        registry.register(velocityAxes);
    }

    @Override
    public void prepareFrame() {
        List<EntitySnapshot> entities = inspection.getEntities();
        if (publication != entities) {
            publication = entities;
            List<Choice> choices = new ArrayList<>();
            for (EntitySnapshot entity : entities) {
                EntityIdentity identity = entity.identity();
                choices.add(new Choice(identity.name(), EntityInspection.ReferenceMode.BODY, identity.id()));
            }
            if (!bodyChoices.equals(choices)) {
                bodyChoices = List.copyOf(choices);
                List<Choice> references = new ArrayList<>(List.of(AUTOMATIC, UNIVERSE));
                references.addAll(bodyChoices);
                referenceChoices = List.copyOf(references);
            }
        }
        observed.setChoices(bodyChoices, bodyChoice(inspection.getObservedId()));
        Choice selectedReference = switch (inspection.getReferenceMode()) {
            case AUTOMATIC -> AUTOMATIC;
            case UNIVERSE -> UNIVERSE;
            case BODY -> bodyChoice(inspection.getReferenceBody().orElseThrow().id());
        };
        reference.setChoices(referenceChoices, selectedReference);
        List<RepresentationChoice> representations = new ArrayList<>();
        RepresentationChoice selectedRepresentation = null;
        for (VelocityRepresentation representation : VelocityRepresentation.values()) {
            RepresentationChoice choice = new RepresentationChoice(representation);
            representations.add(choice);
            if (representation == inspection.getVelocityRepresentation()) {
                selectedRepresentation = choice;
            }
        }
        velocityAxes.setChoices(representations, selectedRepresentation);
        details.setSelected(inspection.isDetailedForcesEnabled());
        details.setCaption(details.isSelected() ? "Hide diagnostics" : "Show diagnostics");
        recording.setVisible(recordingControl != null);
        recording.setCaption(recordingControl == null ? "Start recording" : recordingControl.isRecording() ? "Stop recording" : recordingControl.isRecordingRequestPending() ? "Recording request pending" : "Start recording");
        boolean captureSelectionAvailable = recordingControl != null && !recordingControl.isRecording() && !recordingControl.isRecordingRequestPending();
        followControlled.setSelected(followControlledSpacecraft);
        kinematicsCategory.setSelected(captureKinematics);
        forcesCategory.setSelected(captureForces);
        contactsCategory.setSelected(captureContacts);
        structureCategory.setSelected(captureStructure);
        followControlled.setVisible(details.isSelected() && captureSelectionAvailable);
        kinematicsCategory.setVisible(details.isSelected() && captureSelectionAvailable);
        forcesCategory.setVisible(details.isSelected() && captureSelectionAvailable);
        contactsCategory.setVisible(details.isSelected() && captureSelectionAvailable);
        structureCategory.setVisible(details.isSelected() && captureSelectionAvailable);
        rate.setValue(inspection.getDiagnosticRefreshHz());
        if (!details.isSelected()) {
            displayed = null;
            displayedEntity = null;
            return;
        }
        ForceBreakdownSnapshot current = inspection.getForceBreakdown().orElse(null);
        NavigationReadout navigation = inspection.getNavigationReadout().orElse(null);
        EntitySnapshot entity = inspection.get();
        if (entity == null) {
            readout.setText("No observed body in the current publication.");
        }
        else if (current != displayed || entity != displayedEntity || !java.util.Objects.equals(navigation, displayedNavigation)) {
            String forceText = current == null ? "Force diagnostics unavailable for this update.\n" : ForceBreakdownText.format(current);
            readout.setText(forceText + ContactDiagnosticsText.format(entity) + StructuralDiagnosticsText.format(entity) + (navigation == null ? "" : NavigationText.format(navigation)));
        }
        displayed = current;
        displayedEntity = entity;
        displayedNavigation = navigation;
    }

    /** Finds the current dropdown entry for a persistent entity identity. */
    private Choice bodyChoice(long id) {
        for (Choice choice : bodyChoices) {
            if (choice.id() == id) {
                return choice;
            }
        }
        return null;
    }

    /** Prevents stale selections from changing inspection after a publication replaces the entity set. */
    private boolean hasBody(long id) {
        for (EntitySnapshot entity : inspection.getEntities()) {
            if (entity.identity().id() == id) {
                return true;
            }
        }
        return false;
    }

    /** Applies an observed-body selection only while the identity remains in the latest publication. */
    private void selectObserved(Choice choice) {
        if (hasBody(choice.id())) {
            inspection.observe(choice.id());
        }
    }

    /** Applies automatic, universe, or explicit-body reference selection from the dropdown value. */
    private void selectReference(Choice choice) {
        switch (choice.mode()) {
            case AUTOMATIC -> inspection.relativeToNearest();
            case UNIVERSE -> inspection.relativeToUniverse();
            case BODY -> {
                if (hasBody(choice.id())) {
                    inspection.relativeTo(choice.id());
                }
            }
        }
    }

    /** Closes the observed-body popup after a selection-dependent action. */
    private void closeObserved() { observed.close(); }
    /** Closes the reference-body popup after a selection-dependent action. */
    private void closeReference() { reference.close(); }

    /** Changes velocity axes and closes open menus so the readout reflects one stable selection. */
    private void selectVelocityRepresentation(RepresentationChoice choice) {
        inspection.setVelocityRepresentation(choice.representation());
        closeObserved();
        closeReference();
    }

    /** Updates diagnostic detail visibility and recomputes the expanded panel layout. */
    private void setDetails(boolean enabled) {
        inspection.setDetailedForcesEnabled(enabled);
        closeObserved();
        closeReference();
        copy.setCaption("Copy readout");
        layout();
    }

    /** Copies the current immutable readout when desktop clipboard access is available. */
    private void copyReadout() {
        try {
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(readout.getText()), null);
            copy.setCaption("Copied");
        } catch (IllegalStateException | HeadlessException exception) {
            copy.setCaption("Copy unavailable");
        }
    }

    @Override
    public void mousePressed(MouseButton button, MousePosition position) {
        closeObserved();
        closeReference();
    }

    @Override
    public void cancelPointerInput() {
        publication = null;
        displayed = null;
        displayedEntity = null;
        displayedNavigation = null;
        readout.setText("");
        copy.setCaption("Copy readout");
    }

    @Override
    public void drawScreen(Graphics2D graphics, int width, int height) {
        viewportWidth = width;
        viewportHeight = height;
        layout();
        super.drawScreen(graphics, width, height);
        Label.drawIn(graphics, "Observed body", LEFT + INSET, 18, width() - 2 * INSET, 18);
        Label.drawIn(graphics, "Reference body", LEFT + INSET, 62, width() - 2 * INSET, 18);
        if (recordingControl != null) {
            int targetY = details.isSelected() ? 370 : 174;
            int statusY = details.isSelected() ? 390 : 194;
            Label.drawIn(graphics, recordingTargetDescription(), LEFT + INSET, targetY, width() - 2 * INSET, 18);
            Label.drawIn(graphics, recordingControl.recordingStatus(), LEFT + INSET, statusY, width() - 2 * INSET, 18);
        }
        if (details.isSelected()) {
            Label.drawIn(graphics, "Diagnostic refresh", LEFT + INSET, 174, width() - 2 * INSET, 18);
            Label.drawIn(graphics, "Velocity display axes", LEFT + INSET, 220, width() - 2 * INSET, 18);
            Label.drawIn(graphics, "Capture categories", LEFT + INSET, 280, width() - 2 * INSET, 18);
        }
    }

    /** Places controls and readout rows for the compact or expanded panel state. */
    private void layout() {
        boolean expanded = details.isSelected();
        int preferredWidth = expanded ? Math.min(760, Math.max(280, viewportWidth - 370)) : 280;
        int width = Math.max(0, Math.min(preferredWidth, viewportWidth - 2 * LEFT));
        int height = Math.max(0, Math.min(expanded ? 790 : HEADER_HEIGHT, viewportHeight - 2 * LEFT));
        setBounds(LEFT, LEFT, width, height);
        int contentWidth = Math.max(0, width - 2 * INSET);
        int x = LEFT + INSET;
        observed.setBounds(x, 36, contentWidth, rowHeight(36));
        reference.setBounds(x, 80, contentWidth, rowHeight(80));
        observed.layoutPopup(106, viewportHeight);
        reference.layoutPopup(106, viewportHeight);
        velocityAxes.setBounds(x, 240, contentWidth, rowHeight(240));
        velocityAxes.layoutPopup(266, viewportHeight);
        details.setPosition(x, 116);
        details.setSize(contentWidth, rowHeight(116));
        details.setVisible(contentWidth > 0 && rowHeight(116) > 0);
        recording.setPosition(x, 144);
        recording.setSize(contentWidth, rowHeight(144));
        recording.setVisible(recordingControl != null && contentWidth > 0 && rowHeight(144) > 0);

        followControlled.setPosition(x, 304);
        followControlled.setSize(contentWidth, expanded ? rowHeight(304) : 0);
        int categoryWidth = Math.max(0, (contentWidth - 18) / 4);
        int categoryY = 334;
        kinematicsCategory.setPosition(x, categoryY);
        forcesCategory.setPosition(x + categoryWidth + 6, categoryY);
        contactsCategory.setPosition(x + (categoryWidth + 6) * 2, categoryY);
        structureCategory.setPosition(x + (categoryWidth + 6) * 3, categoryY);
        kinematicsCategory.setSize(categoryWidth, expanded ? rowHeight(categoryY) : 0);
        forcesCategory.setSize(categoryWidth, expanded ? rowHeight(categoryY) : 0);
        contactsCategory.setSize(categoryWidth, expanded ? rowHeight(categoryY) : 0);
        structureCategory.setSize(categoryWidth, expanded ? rowHeight(categoryY) : 0);

        int rateWidth = Math.min(126, contentWidth);
        rate.setBounds(x, 194, rateWidth, expanded && rateWidth >= 80 ? rowHeight(194) : 0);
        int copyWidth = Math.max(0, Math.min(112, contentWidth - rateWidth - 8));
        copy.setPosition(x + rateWidth + 8, 194);
        copy.setSize(copyWidth, rowHeight(194));
        copy.setVisible(expanded && copyWidth > 0 && rowHeight(176) > 0);
        readout.setBounds(x, 404, contentWidth, expanded ? Math.max(0, LEFT + height - INSET - 404) : 0);
    }

    private void setFollowControlled(boolean selected) { followControlledSpacecraft = selected; }
    private void setKinematicsCategory(boolean selected) { captureKinematics = selected; }
    private void setForcesCategory(boolean selected) { captureForces = selected; }
    private void setContactsCategory(boolean selected) { captureContacts = selected; }
    private void setStructureCategory(boolean selected) { captureStructure = selected; }

    String recordingTargetDescription() {
        boolean recordingTargetActive = recordingControl.isRecording() || recordingControl.isRecordingRequestPending();
        if (recordingTargetActive) {
            if (recordingFollowsControlledSpacecraft) return "Recording target: follow " + recordingControl.controlledSpacecraftDescription();
            return "Recording target: fixed " + fixedRecordingTargetName;
        }
        if (followControlledSpacecraft) return "Next target: follow " + recordingControl.controlledSpacecraftDescription();
        EntitySnapshot selected = inspection.get();
        return selected == null ? "Next target: selected body unavailable" : "Next target: fixed " + selected.identity().name();
    }

    private void toggleRecording() {
        if (recordingControl == null || recordingControl.isRecordingRequestPending()) return;
        if (recordingControl.isRecording()) {
            recordingControl.stopRecording();
            return;
        }
        int categories = (captureKinematics ? DiagnosticCapturePacket.KINEMATICS : 0) | (captureForces ? DiagnosticCapturePacket.FORCES : 0) | (captureContacts ? DiagnosticCapturePacket.CONTACTS : 0) | (captureStructure ? DiagnosticCapturePacket.STRUCTURE : 0);
        if (categories != 0) {
            recordingFollowsControlledSpacecraft = followControlledSpacecraft;
            EntitySnapshot selected = inspection.get();
            fixedRecordingTargetName = selected == null ? "selected body" : selected.identity().name();
            recordingControl.startRecording(inspection.getObservedId(), followControlledSpacecraft, categories);
        }
    }

    /** Clips one row to the visible panel bottom. */
    private double rowHeight(int top) {
        return Math.max(0, Math.min(24, y() + height() - top));
    }

    private record Choice(String label, EntityInspection.ReferenceMode mode, long id) {
        @Override public String toString() { return label; }
    }

    private record RepresentationChoice(VelocityRepresentation representation) {
        @Override public String toString() { return representation.displayName(); }
    }
}
