package com.angellight.spacegame.client.render;

import java.awt.Graphics2D;
import com.angellight.engine.geometry.Bounds;
import com.angellight.engine.render.RenderHandler;
import com.angellight.engine.render.Renderable;
import com.angellight.engine.render.primitive.CircleRenderer;

/** Draws celestial body visuals as filled circles without advancing physical state. */
public final class BodyRenderer implements RenderHandler {
    @Override
    public boolean tryRender(Graphics2D graphics, Renderable renderable) {
        return tryRender(graphics, renderable, 0, 0);
    }

    /** Subtracts the camera while positions are doubles; circle geometry and scaling stay double precision. */
    @Override
    public boolean tryRender(Graphics2D graphics, Renderable renderable, double cameraX, double cameraY) {
        if (!(renderable instanceof BodyRenderable body)) {
            return false;
        }

        Bounds bounds = body.getRenderBounds();
        graphics.setColor(body.getColor());
        double centerX = bounds.getPositionView().getXDouble() - cameraX;
        double centerY = bounds.getPositionView().getYDouble() - cameraY;
        CircleRenderer.fill(graphics, centerX, centerY, body.getRadius());
        PlanetTextureRenderer.draw(graphics, body, centerX, centerY);
        return true;
    }
}
