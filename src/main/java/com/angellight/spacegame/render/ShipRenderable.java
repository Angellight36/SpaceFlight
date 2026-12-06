package com.angellight.spacegame.render;

import java.awt.Color;
import java.util.Objects;

import com.angellight.engine.geometry.PositionView;
import com.angellight.engine.render.primitive.Square;
import com.angellight.spacegame.math.Angle2D;
import com.angellight.spacegame.physics.PhysicalBody;
import com.angellight.spacegame.camera.CameraOrientationTarget;

/** Keeps the prototype square centered on the ship while observing its live heading for drawing. */
public final class ShipRenderable extends Square implements CameraOrientationTarget {
    private final Angle2D heading;
    private final PhysicalBody physicalBody;

    public ShipRenderable(PositionView position, Angle2D heading) {
        super(position, 1, Color.ORANGE);
        this.heading = Objects.requireNonNull(heading, "heading");
        physicalBody = null;
        getRenderBounds().setOffsetX(-0.5f);
        getRenderBounds().setOffsetY(-0.5f);
    }

    /** Tracks a live authoritative body's inertial heading, including parent rotation. */
    public ShipRenderable(PositionView position, PhysicalBody physicalBody) {
        super(position, 1, Color.ORANGE);
        this.physicalBody = Objects.requireNonNull(physicalBody, "physicalBody");
        heading = null;
        getRenderBounds().setOffsetX(-0.5f);
        getRenderBounds().setOffsetY(-0.5f);
    }

    public double getHeadingCos() {
        return physicalBody == null ? heading.getCos() : physicalBody.getHeading().getCos();
    }

    public double getHeadingSin() {
        return physicalBody == null ? heading.getSin() : physicalBody.getHeading().getSin();
    }

    @Override
    public double getCameraOrientationRadians() {
        return physicalBody == null ? heading.getTheta() : physicalBody.getHeading().getTheta();
    }

}
