package com.angellight.spacegame.render;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Line2D;
import java.util.Locale;
import java.util.Objects;
import java.util.OptionalDouble;
import java.util.function.Supplier;
import com.angellight.spacegame.GameLoop;
import com.angellight.spacegame.orbit.OrbitalElements;
import com.angellight.spacegame.snapshot.EntitySnapshot;
import com.angellight.spacegame.snapshot.OrbitSnapshot;
import com.angellight.spacegame.snapshot.PhysicsSnapshot;
import com.angellight.spacegame.snapshot.ShipSnapshot;
import com.angellight.spacegame.snapshot.SnapshotVector;
import com.angellight.spacegame.snapshot.InspectionSnapshot;
import com.angellight.spacegame.inspection.EntityInspection;

/** Draws immutable observations in fixed screen pixels; the source can later select any inspected entity. */
public final class PhysicsHud {
    private static final int WIDTH = 346;
    private static final int HEIGHT = 378;
    private final Supplier<EntitySnapshot> source;

    public PhysicsHud(GameLoop simulation) {
        this(new EntityInspection(Objects.requireNonNull(simulation, "simulation")));
    }

    public PhysicsHud(Supplier<EntitySnapshot> source) {
        this.source = Objects.requireNonNull(source, "source");
    }

    /** Frame samples once and passes this same immutable observation to both presentation consumers. */
    public EntitySnapshot snapshot() {
        return source.get();
    }

    public void draw(Graphics2D graphics, int width, int height) {
        draw(graphics, width, height, snapshot());
    }

    /** Draws the supplied update without reading or calculating live physical state. */
    public void draw(Graphics2D graphics, int width, int height, EntitySnapshot entity) {
        if (entity == null || width <= 24 || height <= 24) return;
        PhysicsSnapshot body = entity.physics();
        OrbitSnapshot orbit = entity.inspectedOrbit().orElse(null);
        InspectionSnapshot inspection = entity.component(InspectionSnapshot.class).orElse(null);
        OrbitalElements elements = orbit == null ? null : orbit.prediction().elements().orElse(null);
        String referenceName = "none";
        SnapshotVector relativeVelocity = null;
        OptionalDouble separation = OptionalDouble.empty();
        String unavailable = "Prediction: no celestial reference";
        if (orbit != null) {
            referenceName = orbit.reference().identity().name();
            relativeVelocity = orbit.prediction().relativeVelocity();
            separation = orbit.surfaceSeparation();
        }
        if (inspection != null) {
            referenceName = inspection.referenceName();
            relativeVelocity = inspection.velocity();
            separation = inspection.surfaceSeparation();
            unavailable = inspection.reference().isPresent() ? "SELF REFERENCE / NO ORBIT" : "UNIVERSE / NO TWO-BODY ORBIT";
        }
        Graphics2D hud = (Graphics2D) graphics.create();
        try {
            double scale = Math.min(1, Math.min((width - 24d) / WIDTH, (height - 24d) / HEIGHT));
            hud.translate(width - 12 - WIDTH * scale, height - 12 - HEIGHT * scale);
            hud.scale(scale, scale);
            hud.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            hud.setColor(new Color(14, 18, 27, 235));
            hud.fillRoundRect(0, 0, WIDTH, HEIGHT, 14, 14);
            hud.setColor(new Color(95, 110, 130));
            hud.drawRoundRect(0, 0, WIDTH - 1, HEIGHT - 1, 14, 14);
            hud.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 12));
            hud.setColor(Color.WHITE);
            hud.drawString(String.format(Locale.ROOT, "%s · %s · %.3gx", entity.identity().name(), entity.context().environment(), entity.context().timeAcceleration()), 14, 23);
            SnapshotVector force = body.appliedForce();
            double magnitude = force.length();
            double range = Math.max(0.5, magnitude);
            double originX = 76;
            double originY = 75;
            hud.setStroke(new BasicStroke(1));
            hud.setColor(new Color(85, 100, 120));
            hud.draw(new Line2D.Double(originX - 50, originY, originX + 50, originY));
            hud.draw(new Line2D.Double(originX, originY - 44, originX, originY + 50));
            hud.setColor(Color.ORANGE);
            hud.setStroke(new BasicStroke(2));
            double endX = originX + force.x() / range * 50;
            double endY = originY - force.y() / range * 50;
            hud.draw(new Line2D.Double(originX, originY, endX, endY));
            hud.fillOval((int) originX - 2, (int) originY - 2, 4, 4);
            if (magnitude > 0) {
                double direction = Math.atan2(endY - originY, endX - originX);
                for (double side : new double[] {-1, 1}) hud.draw(new Line2D.Double(endX, endY, endX - 8 * Math.cos(direction + side * 0.5), endY - 8 * Math.sin(direction + side * 0.5)));
            }
            hud.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
            hud.setColor(new Color(225, 232, 240));
            hud.drawString("Total applied force", 145, 58);
            hud.drawString("+X right / +Y up", 145, 78);
            hud.drawString(String.format(Locale.ROOT, "50 px = %.3g N", range), 145, 98);
            hud.drawString("F before contact N: " + vector(force), 14, 142);
            ShipSnapshot ship = entity.component(ShipSnapshot.class).orElse(null);
            hud.drawString("Thrust N: " + (ship == null ? "N/A" : vector(ship.appliedThrust())), 14, 159);
            hud.drawString("a (forces) m/s²: " + vector(body.acceleration()), 14, 176);
            hud.drawString("v m/s: " + vector(body.velocity()), 14, 193);
            hud.drawString("a rel m/s²: " + (inspection == null ? "N/A" : vector(inspection.acceleration())), 14, 210);
            hud.drawString("v rel " + referenceName + ": " + (relativeVelocity == null ? "N/A" : vector(relativeVelocity)), 14, 227);
            hud.drawString("Surface separation m: " + number(separation), 14, 244);
            hud.drawString(String.format(Locale.ROOT, "p m: (%+.9g, %+.9g)", body.position().x(), body.position().y()), 14, 261);
            hud.drawString("p rel m: " + (inspection == null ? "N/A" : vector(inspection.position())), 14, 278);
            hud.drawString(String.format(Locale.ROOT, "Angular velocity: %+.4g rad/s", body.angularVelocity()), 14, 295);
            hud.drawString("Periapsis altitude m: " + (elements == null ? "N/A" : number(OptionalDouble.of(elements.periapsisAltitude()))), 14, 312);
            hud.drawString("Apoapsis altitude m: " + (elements == null ? "N/A" : number(elements.apoapsisAltitude())), 14, 329);
            hud.drawString("Eccentricity: " + (elements == null ? "N/A" : String.format(Locale.ROOT, "%.7g", elements.eccentricity())), 14, 346);
            hud.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 11));
            hud.drawString(orbit == null ? unavailable : orbit.prediction().classification() + " / " + orbit.prediction().type(), 14, 363);
        } finally {
            hud.dispose();
        }
    }

    private static String vector(SnapshotVector vector) {
        return String.format(Locale.ROOT, "(%+.4g, %+.4g)", vector.x(), vector.y());
    }

    private static String number(OptionalDouble value) {
        return value.isPresent() ? String.format(Locale.ROOT, "%+.6g", value.getAsDouble()) : "N/A";
    }

}
