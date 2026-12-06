package com.angellight.spacegame.render;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.geom.Line2D;
import java.awt.geom.Rectangle2D;
import java.util.Objects;

import com.angellight.engine.geometry.Bounds;
import com.angellight.engine.geometry.PositionView;
import com.angellight.engine.render.RenderBounds;
import com.angellight.engine.render.Renderable;
import com.angellight.engine.render.transform.WorldScale;
import com.angellight.spacegame.math.Angle2D;
import com.angellight.spacegame.snapshot.VisualSnapshot;
import com.angellight.spacegame.camera.CameraOrientationTarget;

/** Stable renderer target for local shape data and effects supplied by the authoritative snapshot. */
public final class GeometryRenderable implements Renderable, CameraOrientationTarget {
    private final RenderBounds bounds;
    private final Angle2D heading;
    private VisualSnapshot visual;
    private Color color;
    private double radius;

    public GeometryRenderable(PositionView position, Angle2D heading, VisualSnapshot visual) {
        bounds = new RenderBounds(Objects.requireNonNull(position, "position"), 0, 0, 0, 0);
        this.heading = Objects.requireNonNull(heading, "heading");
        update(visual);
    }

    @Override
    public double getCameraOrientationRadians() { return heading.getTheta(); }

    /** Replaces the visual observation while keeping the existing camera target and position. */
    public void update(VisualSnapshot replacement) {
        Objects.requireNonNull(replacement, "visual");
        if (visual == null || !visual.geometry().equals(replacement.geometry()) || !visual.centerOfMass().equals(replacement.centerOfMass())) {
            radius = replacement.geometry().boundingRadius() + Math.hypot(replacement.centerOfMass().x(), replacement.centerOfMass().y());
            float size = (float) Math.min(radius, Float.MAX_VALUE / 2d);
            bounds.setOffsetX(-size);
            bounds.setOffsetY(-size);
            bounds.setWidth(size * 2);
            bounds.setHeight(size * 2);
        }
        if (visual == null || visual.argb() != replacement.argb()) {
            color = new Color(replacement.argb(), true);
        }
        visual = replacement;
    }

    public boolean isForeground() { return visual.foreground(); }

    @Override public Bounds getRenderBounds() { return bounds; }

    /** Draws using double camera-relative coordinates and screen-sized distant markers. */
    public void draw(Graphics2D graphics, double cameraX, double cameraY, WorldScale scale) {
        double x = bounds.getPositionView().getXDouble() - cameraX;
        double y = bounds.getPositionView().getYDouble() - cameraY;
        double cos = heading.getCos();
        double sin = heading.getSin();
        double pixel = scale.pixelsToWorld(1d);
        double marker = visual.minimumPixels() * pixel;
        boolean distant = marker > 2 * radius;
        graphics.setColor(color);
        if (distant) {
            graphics.fill(new Rectangle2D.Double(x - marker / 2, y - marker / 2, marker, marker));
            if (visual.foreground()) {
                graphics.setColor(Color.WHITE);
                graphics.setStroke(new BasicStroke((float) pixel));
                graphics.draw(new Line2D.Double(x, y, x + cos * marker / 2, y + sin * marker / 2));
            }
        } else {
            var center = visual.centerOfMass();
            GeometryPainter.fill(graphics, visual.geometry(), x - center.x() * cos + center.y() * sin, y - center.x() * sin - center.y() * cos, cos, sin);
        }

        if (visual.emitters().isEmpty()) {
            return;
        }
        graphics.setColor(Color.YELLOW);
        graphics.setStroke(new BasicStroke((float) (1.5 * pixel)));
        double mountScale = distant ? marker / (2 * radius) : 1;
        for (VisualSnapshot.Emitter emitter : visual.emitters()) {
            if (emitter.throttle() == 0) {
                continue;
            }
            double mountX = mountScale * (emitter.mount().x() * cos - emitter.mount().y() * sin);
            double mountY = mountScale * (emitter.mount().x() * sin + emitter.mount().y() * cos);
            double directionX = emitter.direction().x() * cos - emitter.direction().y() * sin;
            double directionY = emitter.direction().x() * sin + emitter.direction().y() * cos;
            double plume = emitter.throttle() * Math.max(0.4, 6 * pixel);
            graphics.draw(new Line2D.Double(x + mountX, y + mountY, x + mountX - plume * directionX, y + mountY - plume * directionY));
        }
    }
}
