package com.angellight.spacegame.client.render;

import com.angellight.engine.input.MouseButton;
import com.angellight.spacegame.math.Vec3;
import com.angellight.spacegame.client.inspection.EntityInspection;
import com.angellight.spacegame.client.ui.InteractiveUIComponent;
import com.angellight.spacegame.client.ui.MousePosition;

/** Selects the frontmost rendered component using the previous frame's ID buffer. */
public final class ScenePicker implements InteractiveUIComponent {
    private final RenderableRegistry registry;
    private final EntityInspection inspection;

    private final SnapshotPresentation presentation;
    private long picked = -1;
    private Vec3 surface;

    public ScenePicker(RenderableRegistry registry, EntityInspection inspection, SnapshotPresentation presentation) {
        this.registry = registry;
        this.inspection = inspection;
        this.presentation = presentation;
    }

    public Vec3 pickedSurface(long id) { return id == picked && surface != null ? new Vec3(surface) : null; }
    public void clear() { picked = -1; surface = null; }
    @Override public boolean hitFallback(double x, double y) { return true; }
    @Override public boolean acceptsButton(MouseButton button) { return button == MouseButton.PRIMARY; }
    @Override public void mousePressed(MouseButton button, MousePosition position) {
        if (!position.screenKnown() || registry.renderer() == null) return;
        long id = registry.renderer().pick((int) position.screenX(), (int) position.screenY());
        if (id >= 0 && presentation.find(id) != null) {
            inspection.observe(id);
            picked = id;
            surface = registry.renderer().pickSurface(presentation.find(id), (int) position.screenX(), (int) position.screenY());
        }
    }
}
