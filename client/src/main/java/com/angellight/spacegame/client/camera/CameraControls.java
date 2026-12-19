package com.angellight.spacegame.client.camera;

import java.util.Objects;

import com.angellight.engine.input.KeyboardKey;
import com.angellight.engine.input.KeyboardState;
import com.angellight.engine.input.MouseButton;
import com.angellight.spacegame.client.ui.InteractiveUIComponent;
import com.angellight.spacegame.client.ui.MousePosition;

/**
 * Handles camera input once per engine step. Camera movement uses real step
 * time, independently of physics substeps and simulation time acceleration.
 */
public final class CameraControls implements InteractiveUIComponent {
    private static final double PAN_PIXELS_PER_SECOND = 400;
    private static final double ROTATION_RADIANS_PER_PIXEL = Math.PI / 360;
    private static final double SNAP_RADIANS = Math.PI / 4;
    private final Camera camera;
    private boolean toggleWasDown;
    private boolean nextWasDown;
    private boolean previousWasDown;
    private boolean orientationWasDown;
    private boolean nextOrientationWasDown;
    private boolean previousOrientationWasDown;
    private boolean rotationModifier;
    private boolean snapModifier;
    private MousePosition rotationStart;
    private double rotationStartRadians;

    /**
     * Creates a control handler for the client camera.
     *
     * @param camera camera whose zoom, position and target the handler controls
     */
    public CameraControls(Camera camera) {
        this.camera = Objects.requireNonNull(camera, "camera");
    }

    /**
     * Enables Ctrl-drag capture for the upcoming pointer routing pass.
     *
     * @param controlHeld whether Control is held and a camera rotation gesture may start
     * @param shiftHeld whether Shift is held to snap the rotation gesture
     */
    public void preparePointerRouting(boolean controlHeld, boolean shiftHeld) {
        rotationModifier = controlHeld;
        snapModifier = shiftHeld;
    }

    /** Claims fallback pointer space for camera rotation while the control modifier is held. */
    @Override public boolean hitFallback(double x, double y) { return rotationModifier; }

    /** Accepts primary-button rotation only while the control modifier is held. */
    @Override public boolean acceptsButton(MouseButton button) { return button == MouseButton.PRIMARY && rotationModifier; }

    /** Captures the initial screen position and camera orientation for a rotation drag. */
    @Override public void mousePressed(MouseButton button, MousePosition position) {
        if (!position.screenKnown()) {
            return;
        }
        rotationStart = position;
        rotationStartRadians = camera.getOrientationRadians();
    }

    /** Rotates from the captured horizontal displacement, optionally snapping the angle. */
    @Override public void mouseDragged(MouseButton button, MousePosition position) {
        if (rotationStart == null || !position.screenKnown()) {
            return;
        }
        double delta = (position.screenX() - rotationStart.screenX()) * ROTATION_RADIANS_PER_PIXEL;
        if (snapModifier) {
            delta = Math.rint(delta / SNAP_RADIANS) * SNAP_RADIANS;
        }
        camera.setDisplayedOrientationRadians(rotationStartRadians + delta);
    }

    /** Ends the captured rotation drag. */
    @Override public void mouseReleased(MouseButton button) { rotationStart = null; }

    /** Discards the rotation anchor when pointer routing is cancelled. */
    @Override public void cancelPointerInput() { rotationStart = null; }

    /**
     * Applies keyboard controls and any wheel rotation left by pointer routing.
     *
     * @param secondsPerStep unscaled engine step duration in seconds, used for keyboard pan distance
     * @param keyboard current key state sampled for camera movement and mode changes
     * @param wheelRotation scroll rotation left unconsumed by screen-space input routing
     */
    public void update(double secondsPerStep, KeyboardState keyboard, double wheelRotation) {
        update(secondsPerStep, keyboard, wheelRotation, false);
    }

    /** Uses Shift+A/D for target cycling when unmodified A/D control thrust. */
    public void update(double secondsPerStep, KeyboardState keyboard, double wheelRotation, boolean thrustControls) {
        camera.zoom(wheelRotation);

        boolean toggleDown = keyboard.isDown(KeyboardKey.SPACE);
        if (toggleDown && !toggleWasDown) {
            camera.toggleFollow();
        }
        boolean cycleAllowed = !thrustControls || keyboard.isDown(KeyboardKey.SHIFT);
        boolean nextDown = cycleAllowed && keyboard.isDown(KeyboardKey.D);
        boolean previousDown = cycleAllowed && keyboard.isDown(KeyboardKey.A);
        if (nextDown && !nextWasDown) {
            camera.nextTarget();
        } else if (previousDown && !previousWasDown) {
            camera.previousTarget();
        }
        toggleWasDown = toggleDown;
        nextWasDown = nextDown;
        previousWasDown = previousDown;
        boolean orientationDown = keyboard.isDown(KeyboardKey.R);
        if (orientationDown && !orientationWasDown) {
            camera.toggleOrientationLockToFollowTarget();
        }
        orientationWasDown = orientationDown;
        boolean nextOrientationDown = keyboard.isDown(KeyboardKey.T);
        boolean previousOrientationDown = keyboard.isDown(KeyboardKey.Y);
        if (nextOrientationDown && !nextOrientationWasDown) {
            camera.nextOrientationTarget();
        }
        else if (previousOrientationDown && !previousOrientationWasDown) {
            camera.previousOrientationTarget();
        }
        nextOrientationWasDown = nextOrientationDown;
        previousOrientationWasDown = previousOrientationDown;

        double horizontal = 0;
        double vertical = 0;
        if (keyboard.isDown(KeyboardKey.LEFT)) {
            horizontal--;
        }
        if (keyboard.isDown(KeyboardKey.RIGHT)) {
            horizontal++;
        }
        if (keyboard.isDown(KeyboardKey.DOWN)) {
            vertical--;
        }
        if (keyboard.isDown(KeyboardKey.UP)) {
            vertical++;
        }
        double length = Math.hypot(horizontal, vertical);
        if (length > 0) {
            double distance = PAN_PIXELS_PER_SECOND * secondsPerStep / length;
            var worldPan = camera.screenVectorToWorld(horizontal * distance, -vertical * distance);
            camera.pan(worldPan.x, worldPan.y);
        }
    }
}
