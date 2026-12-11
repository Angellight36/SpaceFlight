package com.angellight.spacegame.client.render;

// TODO [DAMAGE-REWORK] Review this code when reworking damage and collision results.

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Rectangle2D;
import java.util.Objects;
import java.util.function.Supplier;

import com.angellight.engine.render.primitive.CircleRenderer;
import com.angellight.engine.render.transform.WorldScale;
import com.angellight.spacegame.snapshot.ColliderGeometrySnapshot;
import com.angellight.spacegame.snapshot.CollisionSnapshot;
import com.angellight.spacegame.snapshot.EntitySnapshot;
import com.angellight.spacegame.snapshot.SnapshotVector;
import com.angellight.spacegame.client.ui.UIComponent;

/** Draws the inspected collider and contact measurements using only the server's snapshot. */
public final class ContactOverlay implements UIComponent {
    private static final Color COLLIDER = new Color(255, 167, 64, 115);
    private static final Color NORMAL = new Color(238, 227, 155);
    private static final Color FORCE = new Color(119, 255, 152);
    private final Supplier<EntitySnapshot> source;
    private boolean visible;

    /**
     * Draws contact diagnostics for whichever immutable observation the supplier provides.
     *
     * @param source supplier of the current frozen inspection observation, which may be absent
     */
    public ContactOverlay(Supplier<EntitySnapshot> source) {
        this.source = Objects.requireNonNull(source, "source");
    }

    /** Toggles collider shapes and vectors without affecting inspection or simulation. */
    public void toggle() { visible = !visible; }

    @Override
    public void drawWorldAnnotations(Graphics2D graphics, double cameraX, double cameraY, WorldScale scale) {
        if (!visible || graphics.getClip() == null) {
            return;
        }
        EntitySnapshot entity = source.get();
        if (entity == null) {
            return;
        }
        CollisionSnapshot collider = entity.component(CollisionSnapshot.class).orElse(null);
        if (collider == null) {
            return;
        }
        ColliderGeometrySnapshot shape = entity.component(ColliderGeometrySnapshot.class).orElse(null);

        SnapshotVector position = entity.physics().position();
        double x = position.x() - cameraX;
        double y = position.y() - cameraY;
        Rectangle2D bounds = graphics.getClip().getBounds2D();
        Graphics2D drawing = (Graphics2D) graphics.create();
        try {
            drawing.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            drawing.setColor(COLLIDER);
            drawShape(drawing, x, y, entity.physics().heading(), collider.boundingRadius(), shape);
            double pixel = scale.pixelsToWorld(1);
            drawing.setStroke(new BasicStroke((float) (1.5 * pixel)));
            for (CollisionSnapshot.Contact contact : collider.contacts()) {
                double px = x + contact.pointOffset().x();
                double py = y + contact.pointOffset().y();
                if (!bounds.intersects(px - 64 * pixel, py - 64 * pixel, 128 * pixel, 128 * pixel)) {
                    continue;
                }
                drawing.setColor(NORMAL);
                drawing.fill(new Ellipse2D.Double(px - 2 * pixel, py - 2 * pixel, 4 * pixel, 4 * pixel));
                drawArrow(drawing, px, py, contact.normal(), 20, pixel);
                drawing.setColor(FORCE);
                drawArrow(drawing, px, py, contact.force(), magnitudePixels(contact.force()), pixel);
            }
        } finally {
            drawing.dispose();
        }
    }

    /** Draws the captured collider geometry, using its bounding circle when no shape is published. */
    private static void drawShape(Graphics2D graphics, double x, double y, double heading, double boundingRadius, ColliderGeometrySnapshot shape) {
        if (shape == null) {
            CircleRenderer.fill(graphics, x, y, boundingRadius);
            return;
        }
        double cos = Math.cos(heading);
        double sin = Math.sin(heading);
        var center = shape.centerOfMass();
        GeometryPainter.fill(graphics, shape.geometry(), x - center.x() * cos + center.y() * sin, y - center.x() * sin - center.y() * cos, cos, sin);
    }

    /** Converts a world-space vector magnitude using the current camera scale. */
    private static double magnitudePixels(SnapshotVector vector) {
        return Math.min(52, 12 * Math.log1p(vector.length()));
    }

    /** Draws a screen-sized arrow whose direction comes from a double-precision world vector. */
    private static void drawArrow(Graphics2D graphics, double x, double y, SnapshotVector vector, double pixels, double pixel) {
        double length = vector.length();
        if (length == 0 || !Double.isFinite(length) || pixels < 1) {
            return;
        }
        double dx = vector.x() / length;
        double dy = vector.y() / length;
        double endX = x + pixels * pixel * dx;
        double endY = y + pixels * pixel * dy;
        double head = Math.min(4, pixels / 2) * pixel;
        graphics.draw(new Line2D.Double(x, y, endX, endY));
        graphics.draw(new Line2D.Double(endX, endY, endX - head * (dx + dy * 0.5), endY - head * (dy - dx * 0.5)));
        graphics.draw(new Line2D.Double(endX, endY, endX - head * (dx - dy * 0.5), endY - head * (dy + dx * 0.5)));
    }
}
