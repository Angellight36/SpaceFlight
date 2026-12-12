package com.angellight.spacegame.client.render;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.Shape;
import java.awt.RenderingHints;
import java.awt.font.FontRenderContext;
import java.awt.geom.Line2D;
import java.awt.geom.AffineTransform;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Supplier;
import com.angellight.engine.render.transform.WorldScale;
import com.angellight.spacegame.orbit.OrbitalElements;
import com.angellight.spacegame.orbit.OrbitType;
import com.angellight.spacegame.orbit.TrajectoryClass;
import com.angellight.spacegame.snapshot.EntitySnapshot;
import com.angellight.spacegame.snapshot.OrbitSnapshot;
import com.angellight.spacegame.snapshot.SnapshotVector;
import com.angellight.spacegame.client.ui.UIComponent;

/** Rendering-only osculating prediction in the inspected entity's selected frozen reference frame. */
public final class OrbitOverlay implements UIComponent {
    private static final Font LABEL_FONT = new Font(Font.MONOSPACED, Font.PLAIN, 12);
    private static final FontRenderContext LABEL_CONTEXT = new FontRenderContext(null, true, true);
    private final Supplier<EntitySnapshot> source;
    private boolean visible = true;
    private boolean detailLimited;

    /**
     * Creates an overlay that reads the current immutable inspection observation.
     *
     * @param source supplier of the current frozen inspection observation, which may be absent
     */
    public OrbitOverlay(Supplier<EntitySnapshot> source) {
        this.source = Objects.requireNonNull(source, "source");
    }

    /** {@return whether orbit rendering is enabled} */
    public boolean isVisible() {
        return visible;
    }

    /** Switches orbit overlay visibility. */
    public void toggle() {
        visible = !visible;
    }

    /** Borrows Engine's double camera-relative, Y-up world graphics and finite visible clip. */
    @Override
    public void drawWorld(Graphics2D graphics, double cameraX, double cameraY, WorldScale scale) {
        detailLimited = false;
        OrbitSnapshot orbit = getOrbit();
        if (orbit == null || graphics.getClip() == null) {
            return;
        }
        Graphics2D drawing = referenceGraphics(graphics, orbit, cameraX, cameraY);
        try {
            AffineTransform transform = drawing.getTransform();
            double deviceScale = (Math.hypot(transform.getScaleX() + transform.getScaleY(), transform.getShearY() - transform.getShearX()) + Math.hypot(transform.getScaleX() - transform.getScaleY(), transform.getShearY() + transform.getShearX())) / 2;
            Rectangle2D bounds = drawing.getClip().getBounds2D();
            OrbitGeometry.Geometry geometry = OrbitGeometry.build(orbit.prediction(), SnapshotVector.ZERO, bounds, deviceScale);
            detailLimited = geometry.limited();
            drawing.setColor(color(orbit));
            drawing.setStroke(new BasicStroke((float) scale.pixelsToWorld(1.5)));
            drawing.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            Path2D.Double path = new Path2D.Double();
            SnapshotVector previous = null;
            for (OrbitGeometry.Segment segment : geometry.segments()) {
                if (!segment.start().equals(previous)) {
                    path.moveTo(segment.start().x(), segment.start().y());
                }
                path.lineTo(segment.end().x(), segment.end().y());
                previous = segment.end();
            }
            drawing.draw(path);
        } finally {
            drawing.dispose();
        }
    }

    /** Draws visible periapsis and apoapsis markers and their altitude labels when available. */
    @Override
    public void drawWorldAnnotations(Graphics2D graphics, double cameraX, double cameraY, WorldScale scale) {
        OrbitSnapshot orbit = getOrbit();
        if (orbit == null || graphics.getClip() == null || orbit.prediction().type() == OrbitType.CIRCULAR || orbit.prediction().elements().isEmpty()) {
            return;
        }
        Graphics2D drawing = referenceGraphics(graphics, orbit, cameraX, cameraY);
        try {
            Rectangle2D bounds = drawing.getClip().getBounds2D();
            drawing.setColor(color(orbit));
            drawing.setStroke(new BasicStroke((float) scale.pixelsToWorld(1.5)));
            drawing.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            OrbitalElements elements = orbit.prediction().elements().get();
            marker(drawing, bounds, elements.periapsisDirection(), elements.periapsis(), scale, "Pe", elements.periapsisAltitude());
            if (elements.apoapsis().isPresent() && elements.apoapsisAltitude().isPresent()) {
                marker(drawing, bounds, elements.periapsisDirection(), -elements.apoapsis().getAsDouble(), scale, "Ap", elements.apoapsisAltitude().getAsDouble());
            }
        } finally {
            drawing.dispose();
        }
    }

    private OrbitSnapshot getOrbit() {
        if (!visible) {
            return null;
        }
        EntitySnapshot snapshot = source.get();
        return snapshot == null ? null : snapshot.inspectedOrbit().orElse(null);
    }

    /** Shows the prediction model and current surface gap so supported motion is not mistaken for a conic path. */
    @Override
    public void drawScreen(Graphics2D graphics, int width, int height) {
        if (!visible) {
            return;
        }
        List<String> messages = screenMessages();
        if (messages.isEmpty() && !detailLimited) {
            return;
        }
        Graphics2D notice = (Graphics2D) graphics.create();
        try {
            notice.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 12));
            int y = 20;
            for (String message : messages) {
                notice.setColor(message.startsWith("Near surface") ? new Color(255, 190, 100) : new Color(170, 220, 255));
                notice.drawString(message, 12, y);
                y += 18;
            }
            if (detailLimited) {
                notice.setColor(new Color(255, 190, 100));
                notice.drawString("Orbit detail limited at this scale", 12, y);
            }
        } finally {
            notice.dispose();
        }
    }

    /** Returns concise screen labels for the actual conic model and geometric surface separation. */
    List<String> screenMessages() {
        OrbitSnapshot orbit = getOrbit();
        if (orbit == null) {
            return List.of();
        }
        List<String> messages = new ArrayList<>();
        messages.add("BALLISTIC TWO-BODY PATH · ignores thrust and contact support");
        if (orbit.surfaceSeparation().isPresent()) {
            double separation = orbit.surfaceSeparation().getAsDouble();
            messages.add(String.format(Locale.ROOT, "Current surface separation: %+.5g m", separation));
            double nearSurfaceTolerance = Math.max(0.05, orbit.reference().surfaceRadius() * 1e-7);
            if (Math.abs(separation) <= nearSurfaceTolerance) {
                messages.add("Near surface: the ballistic path omits support forces");
            }
        }
        return List.copyOf(messages);
    }

    private void marker(Graphics2D graphics, Rectangle2D clip, SnapshotVector direction, double radius, WorldScale scale, String name, double altitude) {
        double x = radius * direction.x();
        double y = radius * direction.y();
        if (!Double.isFinite(x) || !Double.isFinite(y)) {
            return;
        }
        double unit = scale.pixelsToWorld(1d);
        double half = 3 * unit;
        String text = String.format(Locale.ROOT, "%s %+.5g m", name, altitude);
        Shape glyphs = LABEL_FONT.createGlyphVector(LABEL_CONTEXT, text).getOutline();
        var labelTransform = AffineTransform.getTranslateInstance(x, y);
        // Cancel reference and camera rotation for the glyphs and their screen offset.
        labelTransform.rotate(Math.atan2(graphics.getTransform().getShearY(), graphics.getTransform().getScaleX()));
        labelTransform.translate(8 * unit, 8 * unit);
        labelTransform.scale(unit, -unit);
        Shape label = labelTransform.createTransformedShape(glyphs);
        if (clip.intersects(x - 7 * unit, y - 4 * unit, 14 * unit, 8 * unit)) {
            graphics.draw(new Rectangle2D.Double(x - half, y - half, 2 * half, 2 * half));
            graphics.draw(new Line2D.Double(x - 6 * unit, y, x + 6 * unit, y));
        }
        if (clip.intersects(label.getBounds2D())) {
            graphics.fill(label);
        }
    }

    /** Restores captured reference axes before Frame's shared world-to-camera transform. */
    private static Graphics2D referenceGraphics(Graphics2D graphics, OrbitSnapshot orbit, double cameraX, double cameraY) {
        Graphics2D drawing = (Graphics2D) graphics.create();
        var reference = orbit.reference().physics();
        drawing.translate(reference.position().x() - cameraX, reference.position().y() - cameraY);
        drawing.rotate(reference.heading());
        return drawing;
    }

    private static Color color(OrbitSnapshot orbit) {
        return orbit.prediction().classification() == TrajectoryClass.SURFACE_INTERSECTING ? new Color(255, 100, 95) : orbit.prediction().classification() == TrajectoryClass.BOUND ? new Color(100, 235, 160) : new Color(100, 205, 255);
    }
}
