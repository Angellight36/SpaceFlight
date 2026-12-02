package com.angellight.spacegame.inspection;

import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.util.ArrayList;
import java.util.List;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.DefaultComboBoxModel;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JTextArea;
import javax.swing.JToggleButton;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingUtilities;
import javax.swing.event.ChangeEvent;
import javax.swing.event.ChangeListener;
import javax.swing.event.PopupMenuEvent;
import javax.swing.event.PopupMenuListener;
import javax.swing.text.DefaultCaret;
import com.angellight.engine.RenderFrameSupplier;
import com.angellight.engine.window.backend.swing.WorldView;
import com.angellight.spacegame.snapshot.EntityIdentity;
import com.angellight.spacegame.snapshot.EntitySnapshot;
import com.angellight.spacegame.snapshot.ForceBreakdownSnapshot;

/** WorldView with native, keyboard-accessible inspection dropdowns over its left edge; configure and use on the EDT. */
public final class InspectionView extends WorldView {
    private static final long serialVersionUID = 1L;
    private final EntityInspection inspection;
    private final JPanel panel = new JPanel();
    private final JComboBox<Choice> observed = new JComboBox<>();
    private final JComboBox<Choice> reference = new JComboBox<>();
    private final JToggleButton detailsToggle = new JToggleButton("Show force breakdown");
    private final JSpinner diagnosticHz = new JSpinner(new SpinnerNumberModel(10d, 0.1d, 60d, 1d));
    private final JPanel details = new JPanel();
    private final JTextArea forceText = new JTextArea();
    private final JScrollPane detailScroll = new JScrollPane(forceText);
    private ForceBreakdownSnapshot displayedBreakdown;
    private boolean diagnosticTextInitialized;
    private List<EntityIdentity> listed = List.of();
    private boolean synchronizing;

    public InspectionView(RenderFrameSupplier frames, EntityInspection inspection) {
        super(frames);
        this.inspection = java.util.Objects.requireNonNull(inspection, "inspection");
        setLayout(null);
        panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));
        panel.setBackground(new Color(14, 18, 27));
        panel.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(new Color(95, 110, 130)), BorderFactory.createEmptyBorder(10, 12, 10, 12)));
        addSelector("Observed body", observed);
        panel.add(Box.createVerticalStrut(10));
        addSelector("Reference body", reference);
        addDiagnostics();
        observed.setName("observedBody");
        reference.setName("referenceBody");
        observed.setToolTipText("Inspect this entity; player control and camera tracking are independent");
        reference.setToolTipText("Universe-aligned frame for relative readouts and two-body prediction");
        SelectionHandler handler = new SelectionHandler();
        observed.addActionListener(handler);
        reference.addActionListener(handler);
        observed.addPopupMenuListener(handler);
        reference.addPopupMenuListener(handler);
        PanelInput panelInput = new PanelInput();
        panel.addMouseListener(panelInput);
        panel.addMouseMotionListener(panelInput);
        panel.addMouseWheelListener(panelInput);
        observed.addMouseWheelListener(panelInput);
        reference.addMouseWheelListener(panelInput);
        forceText.addMouseListener(panelInput);
        forceText.addMouseMotionListener(panelInput);
        details.addMouseListener(panelInput);
        details.addMouseWheelListener(panelInput);
        add(panel);
        synchronizeSelectors();
    }

    /** Exposes the native controls for UI configuration; selection changes are owned by EntityInspection. */
    public JComboBox<?> getObservedSelector() {
        return observed;
    }

    public JComboBox<?> getReferenceSelector() {
        return reference;
    }

    public JToggleButton getForceBreakdownToggle() { return detailsToggle; }
    public JSpinner getDiagnosticRefreshControl() { return diagnosticHz; }
    public JTextArea getForceBreakdownText() { return forceText; }

    @Override
    public void refresh() {
        synchronizeSelectors();
        super.refresh();
    }

    @Override
    public void doLayout() {
        int width = detailsToggle.isSelected() ? 760 : 280;
        panel.setBounds(12, 12, Math.max(0, Math.min(width, getWidth() - 24)), Math.max(0, Math.min(panel.getPreferredSize().height, getHeight() - 24)));
    }

    private void addDiagnostics() {
        panel.add(Box.createVerticalStrut(10));
        detailsToggle.setName("forceBreakdownToggle");
        detailsToggle.setAlignmentX(Component.LEFT_ALIGNMENT);
        detailsToggle.setFocusable(false);
        detailsToggle.setToolTipText("Optional source-by-source gravity and differential acceleration; no physics changes");
        panel.add(detailsToggle);
        details.setLayout(new BoxLayout(details, BoxLayout.Y_AXIS));
        details.setOpaque(false);
        details.setAlignmentX(Component.LEFT_ALIGNMENT);
        JPanel rate = new JPanel();
        rate.setOpaque(false);
        rate.setLayout(new BoxLayout(rate, BoxLayout.X_AXIS));
        rate.setAlignmentX(Component.LEFT_ALIGNMENT);
        JLabel label = new JLabel("Diagnostic refresh Hz: ");
        label.setForeground(Color.WHITE);
        label.setLabelFor(diagnosticHz);
        rate.add(label);
        diagnosticHz.setName("diagnosticRefreshHz");
        diagnosticHz.setMaximumSize(new Dimension(85, 26));
        rate.add(diagnosticHz);
        rate.add(Box.createHorizontalGlue());
        details.add(Box.createVerticalStrut(6));
        details.add(rate);
        details.add(Box.createVerticalStrut(6));
        forceText.setName("forceBreakdownText");
        forceText.setEditable(false);
        ((DefaultCaret) forceText.getCaret()).setUpdatePolicy(DefaultCaret.NEVER_UPDATE);
        forceText.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        forceText.setBackground(new Color(14, 18, 27));
        forceText.setForeground(new Color(215, 235, 245));
        forceText.setCaretColor(Color.WHITE);
        forceText.setMargin(new java.awt.Insets(8, 6, 8, 6));
        forceText.setText("Enable detailed diagnostics to reconstruct the selected pair's force breakdown.");
        detailScroll.setAlignmentX(Component.LEFT_ALIGNMENT);
        detailScroll.setPreferredSize(new Dimension(730, 600));
        detailScroll.setMinimumSize(new Dimension(0, 80));
        detailScroll.getVerticalScrollBar().setUnitIncrement(16);
        details.add(detailScroll);
        details.setVisible(false);
        panel.add(details);
        DiagnosticsHandler handler = new DiagnosticsHandler();
        detailsToggle.addActionListener(handler);
        diagnosticHz.addChangeListener(handler);
    }

    private void addSelector(String label, JComboBox<Choice> selector) {
        JLabel title = new JLabel(label);
        title.setForeground(Color.WHITE);
        title.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 12));
        title.setAlignmentX(Component.LEFT_ALIGNMENT);
        title.setLabelFor(selector);
        panel.add(title);
        panel.add(Box.createVerticalStrut(4));
        selector.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 12));
        selector.setAlignmentX(Component.LEFT_ALIGNMENT);
        selector.setMaximumSize(new Dimension(Integer.MAX_VALUE, 26));
        selector.setPreferredSize(new Dimension(254, 26));
        selector.setMaximumRowCount(12);
        panel.add(selector);
    }

    private void synchronizeSelectors() {
        List<EntitySnapshot> entities = inspection.getEntities();
        List<EntityIdentity> identities = new ArrayList<>();
        for (EntitySnapshot entity : entities) identities.add(entity.identity());
        synchronizing = true;
        try {
            if (!identities.equals(listed) || reference.getItemCount() == 0) {
                DefaultComboBoxModel<Choice> observedChoices = new DefaultComboBoxModel<>();
                DefaultComboBoxModel<Choice> referenceChoices = new DefaultComboBoxModel<>();
                referenceChoices.addElement(new Choice("Automatic nearest celestial", EntityInspection.ReferenceMode.AUTOMATIC, 0));
                referenceChoices.addElement(new Choice("Universe", EntityInspection.ReferenceMode.UNIVERSE, 0));
                for (EntityIdentity identity : identities) {
                    Choice choice = new Choice(identity.name(), EntityInspection.ReferenceMode.BODY, identity.id());
                    observedChoices.addElement(choice);
                    referenceChoices.addElement(choice);
                }
                observed.setModel(observedChoices);
                reference.setModel(referenceChoices);
                listed = List.copyOf(identities);
            }
            observed.setEnabled(!entities.isEmpty());
            select(observed, EntityInspection.ReferenceMode.BODY, inspection.getObservedId());
            long referenceId = inspection.getReferenceBody().isPresent() ? inspection.getReferenceBody().get().id() : 0;
            select(reference, inspection.getReferenceMode(), referenceId);
        } finally {
            synchronizing = false;
        }
        refreshDiagnostics();
    }

    private void refreshDiagnostics() {
        if (!detailsToggle.isSelected()) return;
        ForceBreakdownSnapshot result = inspection.getForceBreakdown().orElse(null);
        if (result == displayedBreakdown && diagnosticTextInitialized) return;
        int scroll = detailScroll.getVerticalScrollBar().getValue();
        displayedBreakdown = result;
        diagnosticTextInitialized = true;
        forceText.setText(result == null ? "No observed body in the current publication." : ForceBreakdownText.format(result));
        detailScroll.getVerticalScrollBar().setValue(scroll);
    }

    private void select(JComboBox<Choice> selector, EntityInspection.ReferenceMode mode, long identity) {
        for (int index = 0; index < selector.getItemCount(); index++) {
            Choice choice = selector.getItemAt(index);
            if (choice.mode() == mode && (mode != EntityInspection.ReferenceMode.BODY || choice.identity() == identity)) {
                if (selector.getSelectedIndex() != index) selector.setSelectedIndex(index);
                return;
            }
        }
    }

    private record Choice(String label, EntityInspection.ReferenceMode mode, long identity) {
        @Override public String toString() { return label; }
    }

    /** Keep background/label clicks and closed-selector wheel events out of the world's input listeners. */
    private static final class PanelInput extends MouseAdapter {
        @Override public void mousePressed(MouseEvent event) { event.consume(); }
        @Override public void mouseReleased(MouseEvent event) { event.consume(); }
        @Override public void mouseDragged(MouseEvent event) { event.consume(); }
        @Override public void mouseWheelMoved(MouseWheelEvent event) { event.consume(); }
    }

    private final class SelectionHandler implements ActionListener, PopupMenuListener {
        @Override
        public void actionPerformed(ActionEvent event) {
            if (synchronizing) return;
            if (event.getSource() == observed) {
                Choice choice = (Choice) observed.getSelectedItem();
                if (choice != null) inspection.observe(choice.identity());
            } else {
                Choice choice = (Choice) reference.getSelectedItem();
                if (choice == null) return;
                if (choice.mode() == EntityInspection.ReferenceMode.AUTOMATIC) inspection.relativeToNearest();
                else if (choice.mode() == EntityInspection.ReferenceMode.UNIVERSE) inspection.relativeToUniverse();
                else inspection.relativeTo(choice.identity());
            }
            refreshDiagnostics();
            repaint();
        }

        @Override public void popupMenuWillBecomeVisible(PopupMenuEvent event) { }
        @Override public void popupMenuWillBecomeInvisible(PopupMenuEvent event) { SwingUtilities.invokeLater(new RestoreWorldFocus()); }
        @Override public void popupMenuCanceled(PopupMenuEvent event) { SwingUtilities.invokeLater(new RestoreWorldFocus()); }
    }

    private final class DiagnosticsHandler implements ActionListener, ChangeListener {
        @Override public void actionPerformed(ActionEvent event) {
            inspection.setDetailedForcesEnabled(detailsToggle.isSelected());
            details.setVisible(detailsToggle.isSelected());
            detailsToggle.setText(detailsToggle.isSelected() ? "Hide force breakdown" : "Show force breakdown");
            if (!detailsToggle.isSelected()) requestFocusInWindow();
            displayedBreakdown = null;
            diagnosticTextInitialized = false;
            refreshDiagnostics();
            doLayout();
            revalidate();
            repaint();
        }

        @Override public void stateChanged(ChangeEvent event) {
            inspection.setDiagnosticRefreshHz(((Number) diagnosticHz.getValue()).doubleValue());
            refreshDiagnostics();
        }
    }

    private final class RestoreWorldFocus implements Runnable {
        @Override public void run() {
            if (isShowing() && !observed.isPopupVisible() && !reference.isPopupVisible()) requestFocusInWindow();
        }
    }
}
