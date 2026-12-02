package com.angellight.spacegame.render;

import java.util.Objects;
import com.angellight.engine.RunCondition;
import com.angellight.engine.SimulationLoop;
import com.angellight.engine.input.KeyboardKey;
import com.angellight.engine.input.KeyboardState;
import com.angellight.engine.input.MouseInput;

/** Toggles prediction once per O press, forwarding the original simulation duration and input. */
public final class OrbitControls implements SimulationLoop {
    private final OrbitOverlay overlay;
    private final SimulationLoop simulation;
    private boolean wasDown;

    public OrbitControls(OrbitOverlay overlay, SimulationLoop simulation) {
        this.overlay = Objects.requireNonNull(overlay, "overlay");
        this.simulation = Objects.requireNonNull(simulation, "simulation");
    }

    @Override
    public void step(double secondsPerStep, KeyboardState keyboard, MouseInput mouse) {
        boolean down = keyboard.isDown(KeyboardKey.O);
        if (down && !wasDown) overlay.toggle();
        wasDown = down;
        simulation.step(secondsPerStep, keyboard, mouse);
    }

    @Override
    public RunCondition getRunCondition() {
        return simulation.getRunCondition();
    }
}
