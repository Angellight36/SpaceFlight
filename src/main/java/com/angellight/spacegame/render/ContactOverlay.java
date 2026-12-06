package com.angellight.spacegame.render;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;

import com.angellight.engine.render.primitive.CircleRenderer;
import com.angellight.engine.render.transform.WorldScale;
import com.angellight.spacegame.snapshot.ColliderGeometrySnapshot;
import com.angellight.spacegame.snapshot.CollisionSnapshot;
import com.angellight.spacegame.snapshot.EntitySnapshot;
import com.angellight.spacegame.snapshot.SnapshotVector;
import com.angellight.spacegame.ui.UIComponent;

/** Draws the inspected collider and contact measurements using only the server's snapshot. */
public final class ContactOverlay implements UIComponent {
    private static final Color TRUE = new Color(255, 167, 64, 115);
    private static final Color EFFECTIVE = new Color(50, 212, 245, 95);
    private static final Color NORMAL = new Color(238, 227, 155);
    private static final Color FORCE = new Color(119, 255, 152);
    private static final Color IMPULSE = new Color(234, 133, 255);
    private final Supplier<EntitySnapshot> source;
    private boolean visible;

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
            drawing.setColor(TRUE);
            drawShape(drawing, x, y, entity.physics().heading(), collider, shape);
            if (!collider.failed()) {
                drawEffective(drawing, bounds, x, y, entity.physics().heading(), collider, shape);
            }
            double pixel = scale.pixelsToWorld(1);
            drawing.setStroke(new BasicStroke((float) (1.5 * pixel)));
            for (CollisionSnapshot.Contact contact : collider.contacts()) {
                double px = x + contact.pointOffset().x();
                double py = y + contact.pointOffset().y();
                if (!bounds.intersects(px - 64 * pixel, py - 64 * pixel, 128 * pixel, 128 * pixel)) {
                    continue;
                }
                drawing.setColor(contact.active() ? NORMAL : IMPULSE);
                drawing.fill(new Ellipse2D.Double(px - 2 * pixel, py - 2 * pixel, 4 * pixel, 4 * pixel));
                drawArrow(drawing, px, py, contact.normal(), 20, pixel);
                drawing.setColor(FORCE);
                drawArrow(drawing, px, py, contact.force(), magnitudePixels(contact.force()), pixel);
                drawing.setColor(IMPULSE);
                drawArrow(drawing, px, py, contact.rigidImpulse(), magnitudePixels(contact.rigidImpulse()), pixel);
            }
        } finally {
            drawing.dispose();
        }
    }

    /** Draws captured undeformed collider geometry and the current contact-derived outline. */
    private static void drawShape(Graphics2D graphics, double x, double y, double heading, CollisionSnapshot collider, ColliderGeometrySnapshot shape) {
        if (shape == null) {
            CircleRenderer.fill(graphics, x, y, collider.trueRadius());
            return;
        }
        double cos = Math.cos(heading);
        double sin = Math.sin(heading);
        var center = shape.centerOfMass();
        GeometryPainter.fill(graphics, shape.geometry(), x - center.x() * cos + center.y() * sin, y - center.x() * sin - center.y() * cos, cos, sin);
    }

    /** Draws the visible intersection of directional contact planes without simulating geometry client-side. */
    private static void drawEffective(Graphics2D graphics, Rectangle2D bounds, double x, double y, double heading, CollisionSnapshot collider, ColliderGeometrySnapshot shape) {
        List<SnapshotVector> polygon = List.of(new SnapshotVector(bounds.getMinX(), bounds.getMinY()), new SnapshotVector(bounds.getMaxX(), bounds.getMinY()), new SnapshotVector(bounds.getMaxX(), bounds.getMaxY()), new SnapshotVector(bounds.getMinX(), bounds.getMaxY()));
        for (CollisionSnapshot.Contact contact : collider.contacts()) {
            if (!contact.active() || contact.compression() <= 0) {
                continue;
            }
            double plane = collider.trueRadius() - contact.compression();
            if (shape != null) {
                plane = contact.pointOffset().x() * contact.normal().x() + contact.pointOffset().y() * contact.normal().y();
            }
            polygon = clip(polygon, x, y, contact.normal(), plane);
            if (polygon.isEmpty()) {
                return;
            }
        }

        Path2D.Double outline = new Path2D.Double();
        outline.moveTo(polygon.get(0).x(), polygon.get(0).y());
        for (int i = 1; i < polygon.size(); i++) outline.lineTo(polygon.get(i).x(), polygon.get(i).y());
        outline.closePath();
        Graphics2D drawing = (Graphics2D) graphics.create();
        try {
            drawing.clip(outline);
            drawing.setColor(EFFECTIVE);
            drawShape(drawing, x, y, heading, collider, shape);
        } finally {
            drawing.dispose();
        }
    }

    /** Clips a convex polygon to one half-plane using the supplied local plane equation. */
    private static List<SnapshotVector> clip(List<SnapshotVector> vertices, double centerX, double centerY, SnapshotVector normal, double plane) {
        List<SnapshotVector> result = new ArrayList<>();
        SnapshotVector from = vertices.get(vertices.size() - 1);
        double before = distance(from, centerX, centerY, normal, plane);
        for (SnapshotVector to : vertices) {
            double after = distance(to, centerX, centerY, normal, plane);
            if ((before <= 0) != (after <= 0)) {
                double fraction = before / (before - after);
                result.add(new SnapshotVector(from.x() + fraction * (to.x() - from.x()), from.y() + fraction * (to.y() - from.y())));
            }
            if (after <= 0) {
                result.add(to);
            }
            from = to;
            before = after;
        }
        return result;
    }

    /** Evaluates signed distance from a world-space point to the contact plane. */
    private static double distance(SnapshotVector point, double centerX, double centerY, SnapshotVector normal, double plane) {
        return (point.x() - centerX) * normal.x() + (point.y() - centerY) * normal.y() - plane;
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
