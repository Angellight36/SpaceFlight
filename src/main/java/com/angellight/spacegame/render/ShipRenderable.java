package com.angellight.spacegame.render;

import java.awt.Color;
import java.util.Objects;

import com.angellight.engine.geometry.PositionView;
import com.angellight.engine.render.primitive.Square;
import com.angellight.spacegame.math.Angle2D;

/** Keeps the prototype square centered on the ship while observing its live heading for drawing. */
public final class ShipRenderable extends Square {
    private final Angle2D heading;

    public ShipRenderable(PositionView position, Angle2D heading) {
        super(position, 1, Color.ORANGE);
        this.heading = Objects.requireNonNull(heading, "heading");
        getRenderBounds().setOffsetX(-0.5f);
        getRenderBounds().setOffsetY(-0.5f);
    }

    public double getHeadingCos() {
        return heading.getCos();
    }

    public double getHeadingSin() {
        return heading.getSin();
    }
}
