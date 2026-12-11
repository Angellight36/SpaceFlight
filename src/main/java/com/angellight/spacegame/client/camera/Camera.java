package com.angellight.spacegame.client.camera;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import com.angellight.engine.geometry.Bounds;
import com.angellight.engine.geometry.PositionView;
import com.angellight.engine.render.RenderBounds;
import com.angellight.engine.render.Renderable;
import com.angellight.engine.render.transform.WorldScale;

import com.angellight.spacegame.math.Vec2;
import com.angellight.spacegame.client.render.RenderableRegistry;

/**
 * Owns presentation position, zoom, and optional visual tracking independently
 * of physical state. Use on the EDT. The engine follows stable camera bounds in
 * both free and tracking modes; WorldScale values are replaced when zoom changes.
 */
public final class Camera {
    private static final double MIN_SCALE = 1e-12;
    private static final double MAX_SCALE = 1000;
    private static final double ZOOM_FACTOR = 1.2;
    private final RenderableRegistry renderables;
    private final Bounds followBounds = new RenderBounds(new CameraPosition(this), 0, 0, 0, 0);
    private WorldScale worldScale;
    private double x;
    private double y;
    private Renderable selectedTarget;
    private boolean following;
    private Renderable orientationTarget;
    private double freeOrientation;
    private double orientationOffset;

    /**
     * Starts by following the registry's marked target, or its first visual if none is marked.
     *
     * @param renderables live registry of client visuals eligible for tracking
     * @param worldScale immutable scale defining viewport pixels per world unit
     */
    public Camera(RenderableRegistry renderables, WorldScale worldScale) {
        this.renderables = Objects.requireNonNull(renderables, "renderables");
        setWorldScale(worldScale);
        selectedTarget = preferredTarget();
        following = selectedTarget != null;
        updateTracking();
    }

    /** {@return the current immutable pixels-per-world-unit scale, including zoom} */
    public WorldScale getWorldScale() {
        return worldScale;
    }

    /**
     * Sets the current immutable scale without replacing the camera or its live bounds.
     *
     * @param worldScale immutable scale defining viewport pixels per world unit
     */
    public void setWorldScale(WorldScale worldScale) {
        double scale = Objects.requireNonNull(worldScale, "worldScale").getPixelsPerWorldUnit();
        if (scale < MIN_SCALE || scale > MAX_SCALE) {
            throw new IllegalArgumentException("Camera scale must be between " + MIN_SCALE + " and " + MAX_SCALE);
        }
        this.worldScale = worldScale;
    }

    /**
     * Supplies one live bounds object, including while the camera is free.
     *
     * @return live read-only bounds for the camera center and followed visual size
     */
    public Bounds getFollowBounds() {
        return followBounds;
    }

    /** {@return the current camera center's universe X coordinate in world units} */
    public double getX() {
        updateTracking();
        return x;
    }

    /** {@return the current camera center's universe Y coordinate in world units} */
    public double getY() {
        updateTracking();
        return y;
    }

    /** {@return the tracked visual, or null in free mode or after the target is removed} */
    public Renderable getFollowTarget() {
        updateTracking();
        return following ? selectedTarget : null;
    }

    /** {@return whether a currently registered visual is being followed} */
    public boolean isFollowing() {
        return getFollowTarget() != null;
    }

    /** {@return the independent orientation target, or null when the camera is freely rotated} */
    public Renderable getOrientationTarget() {
        updateOrientationTarget();
        return orientationTarget;
    }

    /** {@return the current inertial camera orientation in radians} */
    public double getOrientationRadians() {
        updateOrientationTarget();
        return orientationTarget == null ? freeOrientation : ((CameraOrientationTarget) orientationTarget).getCameraOrientationRadians() + orientationOffset;
    }

    /**
     * Locks camera orientation to a registered oriented renderable without changing its position target.
     *
     * @param target registered renderable that implements {@link CameraOrientationTarget}
     * @throws IllegalArgumentException if the visual is unregistered or does not supply orientation
     * @see #unlockOrientation()
     */
    public void lockOrientationTo(Renderable target) {
        Objects.requireNonNull(target, "target");
        if (!renderables.contains(target)) {
            throw new IllegalArgumentException("Register the visual before locking camera orientation");
        }
        if (!(target instanceof CameraOrientationTarget)) {
            throw new IllegalArgumentException("The selected visual does not provide orientation");
        }
        double currentOrientation = getOrientationRadians();
        orientationTarget = target;
        orientationOffset = currentOrientation - ((CameraOrientationTarget) target).getCameraOrientationRadians();
    }

    /** Releases orientation tracking while retaining the current angle. */
    public void unlockOrientation() {
        freeOrientation = getOrientationRadians();
        orientationTarget = null;
        orientationOffset = 0;
    }

    /** Toggles orientation tracking of the current position target without changing camera position tracking. */
    public void toggleOrientationLockToFollowTarget() {
        Renderable target = getFollowTarget();
        if (target == null) {
            return;
        }
        if (getOrientationTarget() == target) {
            unlockOrientation();
        }
        else {
            lockOrientationTo(target);
        }
    }

    /** Selects the next registered oriented visual without changing position tracking. */
    public void nextOrientationTarget() { cycleOrientationTarget(1); }

    /** Selects the previous registered oriented visual without changing position tracking. */
    public void previousOrientationTarget() { cycleOrientationTarget(-1); }

    /**
     * Sets a free camera orientation and releases any orientation target.
     *
     * @param orientation finite angle in radians relative to universe axes
     * @throws IllegalArgumentException if the angle is nonfinite
     */
    public void setOrientationRadians(double orientation) {
        if (!Double.isFinite(orientation)) {
            throw new IllegalArgumentException("Camera orientation must be finite");
        }
        orientationTarget = null;
        freeOrientation = orientation;
        orientationOffset = 0;
    }

    /**
     * Sets the visible orientation while retaining the current orientation target when locked.
     *
     * @param orientation finite angle in radians relative to universe axes
     * @throws IllegalArgumentException if the angle is nonfinite
     */
    public void setDisplayedOrientationRadians(double orientation) {
        if (!Double.isFinite(orientation)) {
            throw new IllegalArgumentException("Camera orientation must be finite");
        }
        updateOrientationTarget();
        if (orientationTarget == null) {
            freeOrientation = orientation;
        }
        else {
            orientationOffset = orientation - ((CameraOrientationTarget) orientationTarget).getCameraOrientationRadians();
        }
    }

    /**
     * Rotates a screen displacement into world axes using the current camera orientation and scale.
     *
     * @param screenDx horizontal displacement in pixels, positive to the right
     * @param screenDy vertical displacement in pixels, positive down the screen
     * @return displacement in world units, rotated into universe axes
     */
    public Vec2 screenVectorToWorld(double screenDx, double screenDy) {
        double scale = worldScale.getPixelsPerWorldUnit();
        Vec2 direction = screenDirectionToWorld(screenDx, -screenDy);
        return new Vec2(direction.x / scale, direction.y / scale);
    }

    /**
     * Rotates a right/up screen-space direction into universe axes without applying zoom.
     *
     * @param screenDx horizontal displacement, positive to the right
     * @param screenDyUp vertical component of the input direction, positive up the screen
     * @return vector rotated into universe axes with its input magnitude preserved
     */
    public Vec2 screenDirectionToWorld(double screenDx, double screenDyUp) {
        double angle = getOrientationRadians();
        double cosine = Math.cos(angle);
        double sine = Math.sin(angle);
        return new Vec2(Math.fma(screenDx, cosine, -screenDyUp * sine), Math.fma(screenDx, sine, screenDyUp * cosine));
    }

    /**
     * Converts viewport pixels to a world position using the rotated camera view.
     *
     * @param screenX horizontal pixel coordinate measured from the viewport's left edge
     * @param screenY vertical pixel coordinate measured from the viewport's top edge
     * @param width width of the viewport in pixels
     * @param height height of the viewport in pixels
     * @return point in inertial world coordinates at the supplied viewport pixel
     * @throws IllegalArgumentException if a coordinate or viewport dimension is nonfinite
     */
    public Vec2 screenToWorld(double screenX, double screenY, double width, double height) {
        if (!Double.isFinite(screenX) || !Double.isFinite(screenY) || !Double.isFinite(width) || !Double.isFinite(height)) {
            throw new IllegalArgumentException("Screen coordinates and dimensions must be finite");
        }
        Vec2 offset = screenVectorToWorld(screenX - width / 2, screenY - height / 2);
        return new Vec2(getX() + offset.x, getY() + offset.y);
    }

    /**
     * Moves in world units, entering free mode at the current tracking position.
     *
     * @param dx displacement along the universe x axis in world units
     * @param dy displacement along the universe y axis in world units
     * @throws IllegalArgumentException if the new camera position is nonfinite
     */
    public void pan(double dx, double dy) {
        updateTracking();
        double nextX = x + dx;
        double nextY = y + dy;
        if (!Double.isFinite(nextX) || !Double.isFinite(nextY)) {
            throw new IllegalArgumentException("Camera position must be finite");
        }
        x = nextX;
        y = nextY;
        following = false;
    }

    /**
     * Follows a registered visual immediately without moving its physical body.
     *
     * @param target registered visual whose position the camera should track
     * @throws IllegalArgumentException if the visual is unregistered
     */
    public void follow(Renderable target) {
        Objects.requireNonNull(target, "target");
        if (!renderables.contains(target)) {
            throw new IllegalArgumentException("Register the visual before following it");
        }
        selectedTarget = target;
        following = true;
        updateTracking();
    }

    /** Freezes at the current location, or resumes tracking the last selected visual. */
    public void toggleFollow() {
        updateTracking();
        if (following) {
            following = false;
            return;
        }
        if (selectedTarget == null) {
            selectedTarget = preferredTarget();
        }
        following = selectedTarget != null;
        updateTracking();
    }

    /** Selects and follows the next registered visual, wrapping at the end. */
    public void nextTarget() {
        cycleTarget(1);
    }

    /** Selects and follows the preceding registered visual, wrapping at the beginning. */
    public void previousTarget() {
        cycleTarget(-1);
    }

    /**
     * Zooms around the viewport center by 1.2 per wheel notch. Negative rotation
     * zooms in; positive zooms out. Fractional rotation is preserved. Limits keep
     * scale between 1e-12 and 1000 pixels per world unit.
     *
     * @param wheelRotation signed finite wheel rotation, negative for zoom in and positive for zoom out
     * @throws IllegalArgumentException if the wheel rotation is nonfinite
     */
    public void zoom(double wheelRotation) {
        if (!Double.isFinite(wheelRotation)) {
            throw new IllegalArgumentException("Wheel rotation must be finite");
        }
        if (wheelRotation == 0) {
            return;
        }
        double scale = worldScale.getPixelsPerWorldUnit() * Math.pow(ZOOM_FACTOR, -wheelRotation);
        scale = Math.max(MIN_SCALE, Math.min(MAX_SCALE, scale));
        if (scale != worldScale.getPixelsPerWorldUnit()) {
            worldScale = new WorldScale(scale);
        }
    }

    /** Moves the follow selection through registered renderables while preserving wraparound order. */
    private void cycleTarget(int direction) {
        updateTracking();
        List<Renderable> targets = new ArrayList<>();
        int current = -1;
        for (Renderable renderable : renderables) {
            if (renderable == selectedTarget) {
                current = targets.size();
            }
            targets.add(renderable);
        }
        if (targets.isEmpty()) {
            return;
        }
        int next = current < 0 ? (direction > 0 ? 0 : targets.size() - 1) : Math.floorMod(current + direction, targets.size());
        follow(targets.get(next));
    }

    /** Cycles the independent orientation source without changing the positional follow target. */
    private void cycleOrientationTarget(int direction) {
        updateOrientationTarget();
        List<Renderable> targets = new ArrayList<>();
        int current = -1;
        for (Renderable renderable : renderables) {
            if (!(renderable instanceof CameraOrientationTarget)) {
                continue;
            }
            if (renderable == orientationTarget) {
                current = targets.size();
            }
            targets.add(renderable);
        }
        if (targets.isEmpty()) {
            return;
        }
        int next = current < 0 ? (direction > 0 ? 0 : targets.size() - 1) : Math.floorMod(current + direction, targets.size());
        lockOrientationTo(targets.get(next));
    }

    /** Resolves the explicitly selected renderable, falling back to the current registry target. */
    private Renderable preferredTarget() {
        Renderable marked = renderables.getFollowTarget();
        if (marked != null) {
            return marked;
        }
        for (Renderable renderable : renderables) {
            return renderable;
        }
        return null;
    }

    /** Recomputes camera position from the active follow target or current free-camera location. */
    private void updateTracking() {
        updateOrientationTarget();
        if (selectedTarget != null && !renderables.contains(selectedTarget)) {
            selectedTarget = null;
            following = false;
        }
        if (following) {
            Bounds bounds = selectedTarget.getRenderBounds();
            x = bounds.getCenterXDouble();
            y = bounds.getCenterYDouble();
        }
    }

    /** Updates the target heading used by camera-relative presentation transforms. */
    private void updateOrientationTarget() {
        if (orientationTarget != null && !renderables.contains(orientationTarget)) {
            freeOrientation = ((CameraOrientationTarget) orientationTarget).getCameraOrientationRadians() + orientationOffset;
            orientationTarget = null;
            orientationOffset = 0;
        }
    }

    private static final class CameraPosition implements PositionView {
        private final Camera camera;

        private CameraPosition(Camera camera) {
            this.camera = camera;
        }

        @Override
        public float getX() {
            return (float) camera.getX();
        }

        @Override
        public float getY() {
            return (float) camera.getY();
        }

        @Override
        public double getXDouble() {
            return camera.getX();
        }

        @Override
        public double getYDouble() {
            return camera.getY();
        }
    }
}
