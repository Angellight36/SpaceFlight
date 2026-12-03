package com.angellight.spacegame.camera;

import java.util.Objects;

import com.angellight.engine.input.KeyboardKey;
import com.angellight.engine.input.KeyboardState;

/**
 * Handles camera input once per engine step. Camera movement uses real step
 * time, independently of physics substeps and simulation time acceleration.
 */
public final class CameraControls {
    private static final double PAN_PIXELS_PER_SECOND = 400;
    private final Camera camera;
    private boolean toggleWasDown;
    private boolean nextWasDown;
    private boolean previousWasDown;

    /**
     * Creates a control handler for the client camera.
     *
     * @param camera camera whose zoom, position and target the handler controls
     */
    public CameraControls(Camera camera) {
        this.camera = Objects.requireNonNull(camera, "camera");
    }

    /**
     * Applies keyboard controls and any wheel rotation left by pointer routing.
     *
     * @param secondsPerStep engine step duration before simulation time scaling
     * @param keyboard live held-key state for this step
     * @param wheelRotation unclaimed wheel delta, with negative values zooming in
     */
    public void update(double secondsPerStep, KeyboardState keyboard, double wheelRotation) {
        camera.zoom(wheelRotation);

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
    }
}
