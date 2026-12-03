package com.angellight.spacegame.camera;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import com.angellight.engine.geometry.Bounds;
import com.angellight.engine.geometry.PositionView;
import com.angellight.engine.render.RenderBounds;
import com.angellight.engine.render.Renderable;
import com.angellight.engine.render.transform.WorldScale;

import com.angellight.spacegame.render.RenderableRegistry;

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

    /** Starts by following the registry's marked target, or its first visual if none is marked. */
    public Camera(RenderableRegistry renderables, WorldScale worldScale) {
        this.renderables = Objects.requireNonNull(renderables, "renderables");
        setWorldScale(worldScale);
        selectedTarget = preferredTarget();
        following = selectedTarget != null;
        updateTracking();
    }

    public WorldScale getWorldScale() {
        return worldScale;
    }

    /** Sets the current immutable scale without replacing the camera or its live bounds. */
    public void setWorldScale(WorldScale worldScale) {
        double scale = Objects.requireNonNull(worldScale, "worldScale").getPixelsPerWorldUnit();
        if (scale < MIN_SCALE || scale > MAX_SCALE) {
            throw new IllegalArgumentException("Camera scale must be between " + MIN_SCALE + " and " + MAX_SCALE);
        }
        this.worldScale = worldScale;
    }

    /** Supplies one live bounds object, including while the camera is free. */
    public Bounds getFollowBounds() {
        return followBounds;
    }

    public double getX() {
        updateTracking();
        return x;
    }

    public double getY() {
        updateTracking();
        return y;
    }

    /** Returns the tracked visual, or null in free mode or after the target is removed. */
    public Renderable getFollowTarget() {
        updateTracking();
        return following ? selectedTarget : null;
    }

    public boolean isFollowing() {
        return getFollowTarget() != null;
    }

    /** Moves in world units, entering free mode at the current tracking position. */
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

    /** Follows a registered visual immediately without moving its physical body. */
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

    private void updateTracking() {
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
