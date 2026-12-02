package com.angellight.spacegame.camera;

import java.util.Objects;

import com.angellight.engine.RunCondition;
import com.angellight.engine.SimulationLoop;
import com.angellight.engine.input.KeyboardKey;
import com.angellight.engine.input.KeyboardState;
import com.angellight.engine.input.MouseInput;

/**
 * Handles presentation input once per engine step, then forwards the original
 * duration and input unchanged to the game. Camera movement never uses the
 * physics substeps.
 */
public final class CameraControls implements SimulationLoop {
    private static final double PAN_PIXELS_PER_SECOND = 400;
    private final Camera camera;
    private final SimulationLoop simulation;
    private boolean toggleWasDown;
    private boolean nextWasDown;
    private boolean previousWasDown;

    public CameraControls(Camera camera, SimulationLoop simulation) {
        this.camera = Objects.requireNonNull(camera, "camera");
        this.simulation = Objects.requireNonNull(simulation, "simulation");
    }

    @Override
    public void step(double secondsPerStep, KeyboardState keyboard, MouseInput mouse) {
        camera.zoom(mouse.getWheelRotation());

        boolean toggleDown = keyboard.isDown(KeyboardKey.SPACE);
        if (toggleDown && !toggleWasDown) {
            camera.toggleFollow();
        }
        boolean nextDown = keyboard.isDown(KeyboardKey.D);
        boolean previousDown = keyboard.isDown(KeyboardKey.A);
        if (nextDown && !nextWasDown) {
            camera.nextTarget();
        } else if (previousDown && !previousWasDown) {
            camera.previousTarget();
        }
        toggleWasDown = toggleDown;
        nextWasDown = nextDown;
        previousWasDown = previousDown;

        double horizontal = 0;
        double vertical = 0;
        if (keyboard.isDown(KeyboardKey.LEFT)) horizontal--;
        if (keyboard.isDown(KeyboardKey.RIGHT)) horizontal++;
        if (keyboard.isDown(KeyboardKey.DOWN)) vertical--;
        if (keyboard.isDown(KeyboardKey.UP)) vertical++;
        double length = Math.hypot(horizontal, vertical);
        if (length > 0) {
            double distance = PAN_PIXELS_PER_SECOND * secondsPerStep / camera.getWorldScale().getPixelsPerWorldUnit();
            camera.pan(horizontal * distance / length, vertical * distance / length);
        }

        simulation.step(secondsPerStep, keyboard, mouse);
    }

    @Override
    public RunCondition getRunCondition() {
        return simulation.getRunCondition();
    }
}
