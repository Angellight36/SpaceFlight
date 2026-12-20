package com.angellight.spacegame.client.render;

import java.awt.Graphics2D;

import com.angellight.engine.RenderFrameSupplier;
import com.angellight.engine.geometry.Bounds;
import com.angellight.engine.render.RenderFrame;
import com.angellight.engine.render.transform.WorldScale;
import com.angellight.spacegame.client.camera.Camera;
import com.angellight.spacegame.client.ui.UIRegistry;

/** Draws the CPU-rendered scene beneath the existing screen-space interface. */
public final class Frame implements RenderFrameSupplier, RenderFrame {
    private final RenderableRegistry renderables;
    private final Camera camera;
    private final UIRegistry ui;
    private final SceneRenderer renderer = new SceneRenderer();

    public Frame(RenderableRegistry renderables, UIRegistry ui, Camera camera) {
        this.renderables = renderables; this.ui = ui; this.camera = camera;
        renderables.setRenderer(renderer);
    }
    @Override public Bounds getFollowTarget() { return camera.getFollowBounds(); }
    @Override public WorldScale getWorldScale() { return camera.getWorldScale(); }
    @Override public RenderFrame getFrame() { ui.prepareFrame(); return this; }
    @Override public void draw(Graphics2D graphics) { }
    @Override public void draw(Graphics2D graphics, double cameraX, double cameraY) { }
    @Override public void drawOverlay(Graphics2D graphics, int width, int height) {
        renderer.render(renderables, camera, width, height);
        renderer.draw(graphics);
        ui.drawScreen(graphics, width, height);
    }
}
