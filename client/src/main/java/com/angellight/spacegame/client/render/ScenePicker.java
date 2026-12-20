package com.angellight.spacegame.client.render;

import com.angellight.engine.input.MouseButton;
import com.angellight.spacegame.client.inspection.EntityInspection;
import com.angellight.spacegame.client.ui.InteractiveUIComponent;
import com.angellight.spacegame.client.ui.MousePosition;

/** Selects the frontmost rendered component using the previous frame's ID buffer. */
public final class ScenePicker implements InteractiveUIComponent {
    private final RenderableRegistry registry;
    private final EntityInspection inspection;

    public ScenePicker(RenderableRegistry registry, EntityInspection inspection) { this.registry = registry; this.inspection = inspection; }
    @Override public boolean hitFallback(double x, double y) { return true; }
    @Override public boolean acceptsButton(MouseButton button) { return button == MouseButton.PRIMARY; }
    @Override public void mousePressed(MouseButton button, MousePosition position) {
        if (!position.screenKnown() || registry.renderer() == null) return;
        long id = registry.renderer().pick((int) position.screenX(), (int) position.screenY());
        if (id >= 0) {
            for (var entity : inspection.getEntities()) if (entity.identity().id() == id) { inspection.observe(id); break; }
        }
    }
}
