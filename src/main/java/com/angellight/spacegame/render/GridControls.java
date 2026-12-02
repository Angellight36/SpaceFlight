package com.angellight.spacegame.render;

import java.util.Objects;

import com.angellight.engine.RunCondition;
import com.angellight.engine.SimulationLoop;
import com.angellight.engine.input.KeyboardKey;
import com.angellight.engine.input.KeyboardState;
import com.angellight.engine.input.MouseInput;

/** Toggles the rendering-only world grid once per W press, forwarding simulation input unchanged. */
public final class GridControls implements SimulationLoop {
    private final WorldGrid grid;
    private final SimulationLoop simulation;
    private boolean toggleWasDown;

    public GridControls(WorldGrid grid, SimulationLoop simulation) {
        this.grid = Objects.requireNonNull(grid, "grid");
        this.simulation = Objects.requireNonNull(simulation, "simulation");
    }

    @Override
    public void step(double secondsPerStep, KeyboardState keyboard, MouseInput mouse) {
        boolean toggleDown = keyboard.isDown(KeyboardKey.W);
        if (toggleDown && !toggleWasDown) {
            grid.toggle();
        }
        toggleWasDown = toggleDown;
        simulation.step(secondsPerStep, keyboard, mouse);
    }

    @Override
    public RunCondition getRunCondition() {
        return simulation.getRunCondition();
    }
}
