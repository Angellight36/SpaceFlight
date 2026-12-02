package com.angellight.spacegame.render;

import java.awt.Color;
import java.util.Objects;

import com.angellight.engine.geometry.Bounds;
import com.angellight.engine.geometry.PositionView;
import com.angellight.engine.render.RenderBounds;
import com.angellight.engine.render.Renderable;

/** Circular body visual whose bounds observe a live physical position in meters. */
public final class BodyRenderable implements Renderable {
    private final RenderBounds renderBounds;
    private final double radius;
    private Color color;

    /** Retains the original constructor for existing callers; new geometry can supply a double radius. */
    public BodyRenderable(PositionView position, float radius, Color color) {
        this(position, (double) radius, color);
    }

    /** Centers the visual on the supplied position using a radius in meters. */
    public BodyRenderable(PositionView position, double radius, Color color) {
        this.radius = radius;
        float boundsRadius = (float) radius;
        renderBounds = new RenderBounds(Objects.requireNonNull(position, "position cannot be null"), -boundsRadius, -boundsRadius, boundsRadius * 2, boundsRadius * 2);
        setColor(color);
    }

    /** Retains the geometric radius in doubles; float bounds remain available to existing Engine APIs. */
    public double getRadius() {
        return radius;
    }

    @Override
    public Bounds getRenderBounds() {
        return renderBounds;
    }

    public Color getColor() {
        return color;
    }

    public void setColor(Color color) {
        this.color = Objects.requireNonNull(color, "color cannot be null");
    }
}
