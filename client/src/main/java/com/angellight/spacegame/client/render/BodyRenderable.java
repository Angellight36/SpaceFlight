package com.angellight.spacegame.client.render;

import java.awt.Color;
import java.util.Objects;
import com.angellight.spacegame.math.Angle2D;
import com.angellight.spacegame.client.camera.CameraOrientationTarget;

import com.angellight.engine.geometry.Bounds;
import com.angellight.engine.geometry.PositionView;
import com.angellight.engine.render.RenderBounds;
import com.angellight.engine.render.Renderable;
import com.angellight.spacegame.world.CelestialBody;

/** Circular visual whose bounds observe a live position in meters. */
public final class BodyRenderable implements Renderable, CameraOrientationTarget {
    private final RenderBounds renderBounds;
    private double radius;
    private Color color;
    private final long appearanceSeed;
    private double orientation;

    /**
     * Retains the original constructor for existing callers; new geometry can supply a double radius.
     *
     * @param position live read-only world position used by the visual bounds
     * @param radius positive finite surface radius in world meters
     * @param color base color of the celestial disk
     * @throws IllegalArgumentException if the visual radius is nonpositive or nonfinite
     */
    public BodyRenderable(PositionView position, float radius, Color color) {
        this(position, (double) radius, color);
    }

    /**
     * Centers the visual on the supplied position using a radius in meters.
     *
     * @param position live read-only world position used by the visual bounds
     * @param radius positive finite surface radius in world meters
     * @param color base color of the celestial disk
     * @throws IllegalArgumentException if the visual radius is nonpositive or nonfinite
     */
    public BodyRenderable(PositionView position, double radius, Color color) {
        this(position, radius, color, 0);
    }

    /**
     * Creates a stable procedural appearance keyed by persistent entity identity.
     *
     * @param position live read-only world position used by the visual bounds
     * @param radius positive finite surface radius in world meters
     * @param color base color of the celestial disk
     * @param appearanceSeed stable seed used for deterministic surface detail across client updates
     * @throws IllegalArgumentException if the visual radius is nonpositive or nonfinite
     */
    public BodyRenderable(PositionView position, double radius, Color color, long appearanceSeed) {
        renderBounds = new RenderBounds(Objects.requireNonNull(position, "position cannot be null"), 0, 0, 0, 0);
        this.appearanceSeed = appearanceSeed;
        setRadius(radius);
        setColor(color);
    }

    /** {@return the deterministic seed used for client-side surface detail} */
    public long getAppearanceSeed() { return appearanceSeed; }

    /** {@return inertial body orientation in radians} */
    public double getOrientation() { return orientation; }

    @Override
    public double getCameraOrientationRadians() { return orientation; }

    /**
     * Updates orientation without changing the body's local texture coordinates.
     *
     * @param orientation body orientation relative to universe axes, in radians
     * @throws IllegalArgumentException if the angle is nonfinite
     */
    public void setOrientation(double orientation) {
        if (!Double.isFinite(orientation)) {
            throw new IllegalArgumentException("Orientation must be finite");
        }
        this.orientation = orientation;
    }

    /**
     * Retains the geometric radius in doubles; float bounds remain available to existing Engine APIs.
     *
     * @return full-precision geometric radius in meters, independent of the Engine's float bounds
     */
    public double getRadius() {
        return radius;
    }

    /**
     * Updates the radius while keeping the same camera and renderer target.
     *
     * @param radius positive finite surface radius in world meters
     * @throws IllegalArgumentException if the visual radius is nonpositive or nonfinite
     */
    public void setRadius(double radius) {
        if (!Double.isFinite(radius) || radius <= 0) {
            throw new IllegalArgumentException("Visual radius must be positive and finite");
        }
        this.radius = radius;
        float boundsRadius = (float) Math.min(radius, Float.MAX_VALUE / 2d);
        renderBounds.setOffsetX(-boundsRadius);
        renderBounds.setOffsetY(-boundsRadius);
        renderBounds.setWidth(boundsRadius * 2);
        renderBounds.setHeight(boundsRadius * 2);
    }

    /**
     * Returns the default rendering palette for celestial bodies.
     *
     * @param kind celestial classification used to select the default palette entry
     * @return the default rendering palette for celestial bodies
     */
    public static Color defaultColor(CelestialBody.Kind kind) {
        return switch (kind) {
            case STAR -> Color.YELLOW;
            case PLANET -> Color.BLUE;
            case ASTEROID -> Color.GRAY;
            case MOON -> Color.LIGHT_GRAY;
        };
    }

    @Override
    public Bounds getRenderBounds() {
        return renderBounds;
    }

    /**
     * Reads the base color currently used to paint the body.
     *
     * @return base disk color
     */
    public Color getColor() {
        return color;
    }

    /**
     * Replaces the body color used in subsequent frames.
     *
     * @param color base color of the celestial disk
     */
    public void setColor(Color color) {
        this.color = Objects.requireNonNull(color, "color cannot be null");
    }
}
