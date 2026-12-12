package com.angellight.spacegame.client.render;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.geom.Line2D;
import java.awt.geom.Rectangle2D;
import java.util.Objects;

import com.angellight.engine.RenderFrameSupplier;
import com.angellight.engine.geometry.Bounds;
import com.angellight.engine.render.RenderDispatch;
import com.angellight.engine.render.RenderFrame;
import com.angellight.engine.render.Renderable;
import com.angellight.engine.render.transform.WorldScale;
import com.angellight.engine.render.primitive.Square;

import com.angellight.spacegame.client.camera.Camera;
import com.angellight.spacegame.client.ui.UIRegistry;

/** Supplies camera setup and draws the registered visuals without advancing physics. */
public final class Frame implements RenderFrameSupplier, RenderFrame {
    private final RenderableRegistry renderables;
    private final Camera camera;
    private final RenderDispatch renderDispatch = new RenderDispatch();
    private final UIRegistry uiElements;

    /**
     * Composes the world renderer, camera and UI into the Engine's frame supplier.
     *
     * @param renderables live registry of world visuals to draw
     * @param uiElements client UI registry supplying world and screen overlay components
     * @param camera camera supplying the current center, scale and orientation
     */
    public Frame(RenderableRegistry renderables, UIRegistry uiElements, Camera camera) {
        this.renderables = renderables;
        this.camera = camera;
        this.uiElements = Objects.requireNonNull(uiElements, "uiElements");
        renderDispatch.register(new BodyRenderer());
    }

    /** Supplies stable bounds because the engine retains this object at startup. */
    @Override
    public Bounds getFollowTarget() {
        return camera.getFollowBounds();
    }

    @Override
    public WorldScale getWorldScale() {
        return camera.getWorldScale();
    }

    @Override
    public RenderFrame getFrame() {
        uiElements.prepareFrame();
        return this;
    }

    @Override
    public void drawOverlay(Graphics2D graphics, int width, int height) {
        uiElements.drawScreen(graphics, width, height);
    }

    @Override
    public void draw(Graphics2D graphics) {
        draw(graphics, 0, 0);
    }

    /** Draws relative to the engine's current camera origin, retaining double precision through scaling. */
    @Override
    public void draw(Graphics2D graphics, double cameraX, double cameraY) {
        WorldScale scale = getWorldScale();
        Graphics2D drawing = (Graphics2D) graphics.create();
        try {
            drawing.rotate(-camera.getOrientationRadians());
        // Draw celestial and other background visuals.
        for (Renderable renderable : renderables) {
            if (renderable instanceof GeometryRenderable shape) {
                if (!shape.isForeground()) {
                    drawGeometry(drawing, shape, cameraX, cameraY, scale);
                }
            } else if (!(renderable instanceof Square)) {
                renderDispatch.dispatch(drawing, renderable, cameraX, cameraY);
            }
        }

        uiElements.drawWorld(drawing, cameraX, cameraY, scale);

        // Keep ship markers above the world UI.
        for (Renderable renderable : renderables) {
            if (renderable instanceof GeometryRenderable shape) {
                if (shape.isForeground()) {
                    drawGeometry(drawing, shape, cameraX, cameraY, scale);
                }
            } else if (renderable instanceof Square square) {
                // Keep the starter ship visible at orbital zoom without changing its geometry.
                Bounds bounds = square.getRenderBounds();
                double size = Math.max(bounds.getWidth(), scale.pixelsToWorld(8d));
                drawing.setColor(square.getColor());
                double centerX = bounds.getRelativeX(cameraX) + bounds.getWidth() / 2d;
                double centerY = bounds.getRelativeY(cameraY) + bounds.getHeight() / 2d;
                drawing.fill(new Rectangle2D.Double(centerX - size / 2, centerY - size / 2, size, size));
                if (square instanceof ShipRenderable ship) {
                    drawHeading(drawing, ship, centerX, centerY, size / 2, scale);
                }
            }
        }
        uiElements.drawWorldAnnotations(drawing, cameraX, cameraY, scale);
        } finally {
            drawing.dispose();
        }
    }

    private static void drawGeometry(Graphics2D graphics, GeometryRenderable shape, double cameraX, double cameraY, WorldScale scale) {
        Graphics2D drawing = (Graphics2D) graphics.create();
        try {
            shape.draw(drawing, cameraX, cameraY, scale);
        } finally {
            drawing.dispose();
        }
    }

    private void drawHeading(Graphics2D graphics, ShipRenderable ship, double centerX, double centerY, double radius, WorldScale scale) {
        Graphics2D headingGraphics = (Graphics2D) graphics.create();
        try {
            headingGraphics.setColor(Color.WHITE);
            headingGraphics.setStroke(new BasicStroke((float) scale.pixelsToWorld(1d)));
            double endX = centerX + radius * ship.getHeadingCos();
            double endY = centerY + radius * ship.getHeadingSin();
            headingGraphics.draw(new Line2D.Double(centerX, centerY, endX, endY));
        } finally {
            headingGraphics.dispose();
        }
    }

}
