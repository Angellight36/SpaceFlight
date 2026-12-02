package com.angellight.spacegame.render;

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

import com.angellight.spacegame.camera.Camera;
import com.angellight.spacegame.snapshot.EntitySnapshot;

/** Supplies camera setup and draws the registered visuals without advancing physics. */
public final class Frame implements RenderFrameSupplier, RenderFrame {
    private final RenderableRegistry renderables;
    private final Camera camera;
    private final WorldGrid grid;
    private final PhysicsHud hud;
    private final OrbitOverlay orbit;
    private EntitySnapshot frameSnapshot;
    private double frameCameraX;
    private double frameCameraY;
    private WorldScale frameScale;
    private final RenderDispatch renderDispatch = new RenderDispatch();

    public Frame(RenderableRegistry renderables, Camera camera) {
        this(renderables, camera, new WorldGrid());
    }

    /** Retains the presentation grid shared with GridControls; all visuals remain in their existing registry. */
    public Frame(RenderableRegistry renderables, Camera camera, WorldGrid grid) {
        this(renderables, camera, grid, null);
    }

    /** Optional HUD draws after the world in Engine's view-relative overlay coordinates. */
    public Frame(RenderableRegistry renderables, Camera camera, WorldGrid grid, PhysicsHud hud) {
        this(renderables, camera, grid, hud, null);
    }

    /** HUD and prediction share one observation selected at the start of each paint. */
    public Frame(RenderableRegistry renderables, Camera camera, WorldGrid grid, PhysicsHud hud, OrbitOverlay orbit) {
        this.renderables = renderables;
        this.camera = camera;
        this.grid = Objects.requireNonNull(grid, "grid");
        this.hud = hud;
        this.orbit = orbit;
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
        frameSnapshot = hud == null ? null : hud.snapshot();
        return this;
    }

    @Override
    public void drawOverlay(Graphics2D graphics, int width, int height) {
        if (orbit != null && frameScale != null) {
            orbit.drawAnnotations(graphics, width, height, frameCameraX, frameCameraY, frameScale, frameSnapshot);
        }
        if (hud != null) {
            hud.draw(graphics, width, height, frameSnapshot);
        }
    }

    @Override
    public void draw(Graphics2D graphics) {
        draw(graphics, 0, 0);
    }

    /** Draws relative to the engine's current camera origin, retaining double precision through scaling. */
    @Override
    public void draw(Graphics2D graphics, double cameraX, double cameraY) {
        frameCameraX = cameraX;
        frameCameraY = cameraY;
        frameScale = getWorldScale();
        // Draw celestial and other background visuals.
        for (Renderable renderable : renderables) {
            if (!(renderable instanceof Square)) {
                renderDispatch.dispatch(graphics, renderable, cameraX, cameraY);
            }
        }

        grid.draw(graphics, cameraX, cameraY, getWorldScale());
        if (orbit != null) {
            orbit.draw(graphics, cameraX, cameraY, frameScale, frameSnapshot);
        }

        // Keep the prototype ship markers above the grid.
        for (Renderable renderable : renderables) {
            if (renderable instanceof Square square) {
                // Keep the starter ship visible at orbital zoom without changing its geometry.
                Bounds bounds = square.getRenderBounds();
                double size = Math.max(bounds.getWidth(), getWorldScale().pixelsToWorld(8d));
                graphics.setColor(square.getColor());
                double centerX = bounds.getRelativeX(cameraX) + bounds.getWidth() / 2d;
                double centerY = bounds.getRelativeY(cameraY) + bounds.getHeight() / 2d;
                graphics.fill(new Rectangle2D.Double(centerX - size / 2, centerY - size / 2, size, size));
                if (square instanceof ShipRenderable ship) {
                    drawHeading(graphics, ship, centerX, centerY, size / 2);
                }
            }
        }
    }

    private void drawHeading(Graphics2D graphics, ShipRenderable ship, double centerX, double centerY, double radius) {
        Graphics2D headingGraphics = (Graphics2D) graphics.create();
        try {
            headingGraphics.setColor(Color.WHITE);
            headingGraphics.setStroke(new BasicStroke((float) getWorldScale().pixelsToWorld(1d)));
            double endX = centerX + radius * ship.getHeadingCos();
            double endY = centerY + radius * ship.getHeadingSin();
            headingGraphics.draw(new Line2D.Double(centerX, centerY, endX, endY));
        } finally {
            headingGraphics.dispose();
        }
    }

}
