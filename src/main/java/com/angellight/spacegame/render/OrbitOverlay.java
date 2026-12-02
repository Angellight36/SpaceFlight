package com.angellight.spacegame.render;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.Shape;
import java.awt.RenderingHints;
import java.awt.geom.Line2D;
import java.awt.geom.AffineTransform;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.util.Locale;
import com.angellight.engine.render.transform.WorldScale;
import com.angellight.spacegame.orbit.OrbitalElements;
import com.angellight.spacegame.orbit.OrbitType;
import com.angellight.spacegame.orbit.TrajectoryClass;
import com.angellight.spacegame.snapshot.EntitySnapshot;
import com.angellight.spacegame.snapshot.OrbitSnapshot;
import com.angellight.spacegame.snapshot.SnapshotVector;

/** Rendering-only osculating prediction in the inspected entity's selected frozen reference frame. */
public final class OrbitOverlay {
    private boolean visible = true;
    private boolean detailLimited;

    public boolean isVisible() {
        return visible;
    }

    public void toggle() {
        visible = !visible;
    }

    /** Borrows Engine's double camera-relative, Y-up world graphics and finite visible clip. */
    public void draw(Graphics2D graphics, double cameraX, double cameraY, WorldScale scale, EntitySnapshot snapshot) {
        detailLimited = false;
        OrbitSnapshot orbit = nearest(snapshot);
        Shape clip = graphics.getClip();
        if (orbit == null || clip == null) return;
        SnapshotVector focus = focus(orbit, cameraX, cameraY);
        AffineTransform transform = graphics.getTransform();
        double deviceScale = (Math.hypot(transform.getScaleX() + transform.getScaleY(), transform.getShearY() - transform.getShearX()) + Math.hypot(transform.getScaleX() - transform.getScaleY(), transform.getShearY() + transform.getShearX())) / 2;
        OrbitGeometry.Geometry geometry = OrbitGeometry.build(orbit.prediction(), focus, clip.getBounds2D(), deviceScale);
        detailLimited = geometry.limited();
        Graphics2D drawing = (Graphics2D) graphics.create();
        try {
            drawing.setColor(color(orbit));
            drawing.setStroke(new BasicStroke((float) scale.pixelsToWorld(1.5)));
            drawing.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            Path2D.Double path = new Path2D.Double();
            SnapshotVector previous = null;
            for (OrbitGeometry.Segment segment : geometry.segments()) {
                if (!segment.start().equals(previous)) path.moveTo(segment.start().x(), segment.start().y());
                path.lineTo(segment.end().x(), segment.end().y());
                previous = segment.end();
            }
            drawing.draw(path);
        } finally {
            drawing.dispose();
        }
    }

    /** Draws apsis labels in screen pixels using exactly the observation used for the path and HUD. */
    public void drawAnnotations(Graphics2D graphics, int width, int height, double cameraX, double cameraY, WorldScale scale, EntitySnapshot snapshot) {
        OrbitSnapshot orbit = nearest(snapshot);
        if (orbit != null && detailLimited) {
            Graphics2D notice = (Graphics2D) graphics.create();
            notice.setColor(new Color(255, 190, 100));
            notice.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 12));
            notice.drawString("Orbit detail limited at this scale", 12, 20);
            notice.dispose();
        }
        if (orbit == null || orbit.prediction().elements().isEmpty() || orbit.prediction().type() == OrbitType.CIRCULAR) return;
        OrbitalElements e = orbit.prediction().elements().get();
        SnapshotVector focus = focus(orbit, cameraX, cameraY);
        Graphics2D drawing = (Graphics2D) graphics.create();
        try {
            drawing.setColor(color(orbit));
            drawing.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
            drawing.setStroke(new BasicStroke(1.5f));
            marker(drawing, width, height, focus, e.periapsisDirection(), e.periapsis(), scale, "Pe", e.periapsisAltitude());
            if (e.apoapsis().isPresent() && e.apoapsisAltitude().isPresent()) marker(drawing, width, height, focus, e.periapsisDirection(), -e.apoapsis().getAsDouble(), scale, "Ap", e.apoapsisAltitude().getAsDouble());
        } finally {
            drawing.dispose();
        }
    }

    private void marker(Graphics2D graphics, int width, int height, SnapshotVector focus, SnapshotVector direction, double radius, WorldScale scale, String name, double altitude) {
        double x = width / 2d + scale.worldToPixels(Math.fma(radius, direction.x(), focus.x()));
        double y = height / 2d - scale.worldToPixels(Math.fma(radius, direction.y(), focus.y()));
        if (!Double.isFinite(x) || !Double.isFinite(y) || x < 0 || y < 0 || x > width || y > height) return;
        graphics.draw(new Rectangle2D.Double(x - 3, y - 3, 6, 6));
        graphics.draw(new Line2D.Double(x - 6, y, x + 6, y));
        String text = String.format(Locale.ROOT, "%s %+.5g m", name, altitude);
        int textWidth = graphics.getFontMetrics().stringWidth(text);
        graphics.drawString(text, (float) Math.max(2, Math.min(width - textWidth - 2, x + 8)), (float) Math.max(14, y - 8));
    }

    private OrbitSnapshot nearest(EntitySnapshot snapshot) {
        return !visible || snapshot == null ? null : snapshot.inspectedOrbit().orElse(null);
    }

    private static SnapshotVector focus(OrbitSnapshot orbit, double cameraX, double cameraY) {
        return new SnapshotVector(orbit.reference().physics().position().x() - cameraX, orbit.reference().physics().position().y() - cameraY);
    }

    private static Color color(OrbitSnapshot orbit) {
        return orbit.prediction().classification() == TrajectoryClass.SURFACE_INTERSECTING ? new Color(255, 100, 95) : orbit.prediction().classification() == TrajectoryClass.BOUND ? new Color(100, 235, 160) : new Color(100, 205, 255);
    }
}
