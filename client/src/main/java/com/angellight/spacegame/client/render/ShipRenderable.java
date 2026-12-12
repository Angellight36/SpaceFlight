package com.angellight.spacegame.client.render;

import java.awt.Color;
import java.util.Objects;

import com.angellight.engine.geometry.PositionView;
import com.angellight.engine.render.primitive.Square;
import com.angellight.spacegame.math.Angle2D;
import com.angellight.spacegame.physics.PhysicalBody;
import com.angellight.spacegame.client.camera.CameraOrientationTarget;
//TODO: Needs significant changes
/** Keeps the prototype square centered on the ship while observing its live heading for drawing. */
public final class ShipRenderable extends Square implements CameraOrientationTarget {
    private final Angle2D heading;
    private final PhysicalBody physicalBody;

    /**
     * Creates a lightweight ship visual with the supplied live position and heading.
     *
     * @param position live read-only world position used by the visual bounds
     * @param heading live orientation the visual reads in universe axes
     */
    public ShipRenderable(PositionView position, Angle2D heading) {
        super(position, 1, Color.ORANGE);
        this.heading = Objects.requireNonNull(heading, "heading");
        physicalBody = null;
        getRenderBounds().setOffsetX(-0.5f);
        getRenderBounds().setOffsetY(-0.5f);
    }

    /**
     * Tracks a live authoritative body's inertial heading, including parent rotation.
     *
     * @param position live read-only world position used by the visual bounds
     * @param physicalBody live physical body supplying the ship's universe-facing heading
     */
    public ShipRenderable(PositionView position, PhysicalBody physicalBody) {
        super(position, 1, Color.ORANGE);
        this.physicalBody = Objects.requireNonNull(physicalBody, "physicalBody");
        heading = null;
        getRenderBounds().setOffsetX(-0.5f);
        getRenderBounds().setOffsetY(-0.5f);
    }

    /**
     * Reads the horizontal component of the visual's heading.
     *
     * @return cosine of the current heading in universe axes
     */
    public double getHeadingCos() {
        return physicalBody == null ? heading.getCos() : physicalBody.getOrientation().getCos();
    }

    /**
     * Reads the vertical component of the visual's heading.
     *
     * @return sine of the current heading in universe axes
     */
    public double getHeadingSin() {
        return physicalBody == null ? heading.getSin() : physicalBody.getOrientation().getSin();
    }

    @Override
    public double getCameraOrientationRadians() {
        return physicalBody == null ? heading.getTheta() : physicalBody.getOrientation().getTheta();
    }

}
