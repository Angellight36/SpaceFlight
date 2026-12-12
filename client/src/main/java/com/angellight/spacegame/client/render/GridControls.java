package com.angellight.spacegame.client.render;

import java.util.Objects;

import com.angellight.engine.input.KeyboardKey;
import com.angellight.engine.input.KeyboardState;

/** Toggles the rendering-only world grid once per W press. */
public final class GridControls {
    private final WorldGrid grid;
    private boolean toggleWasDown;

    /**
     * Binds the grid toggle to a specific world grid.
     *
     * @param grid world grid whose visibility is controlled
     */
    public GridControls(WorldGrid grid) {
        this.grid = Objects.requireNonNull(grid, "grid");
    }

    /**
     * Applies the grid visibility key without modifying the input state.
     *
     * @param keyboard current keyboard state sampled for the display toggle
     */
    public void update(KeyboardState keyboard) {
        boolean toggleDown = keyboard.isDown(KeyboardKey.W);
        if (toggleDown && !toggleWasDown) {
            grid.toggle();
        }
        toggleWasDown = toggleDown;
    }
}
