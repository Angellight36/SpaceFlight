package com.angellight.spacegame.client.render;

// TODO [DAMAGE-REWORK] Review this code when reworking damage and collision results.

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Line2D;
import java.util.Locale;
import java.util.Objects;
import java.util.OptionalDouble;
import java.util.function.DoubleSupplier;
import java.util.function.Supplier;
import com.angellight.spacegame.orbit.OrbitalElements;
import com.angellight.spacegame.snapshot.EntitySnapshot;
import com.angellight.spacegame.snapshot.OrbitSnapshot;
import com.angellight.spacegame.snapshot.PhysicsSnapshot;
import com.angellight.spacegame.snapshot.ShipSnapshot;
import com.angellight.spacegame.snapshot.StructuralSnapshot;
import com.angellight.spacegame.snapshot.SnapshotVector;
import com.angellight.spacegame.client.ui.UIComponent;
import com.angellight.spacegame.snapshot.InspectionSnapshot;
import com.angellight.spacegame.navigation.NavigationCalculator;
import com.angellight.spacegame.navigation.NavigationReadout;
import com.angellight.spacegame.navigation.VelocityRepresentation;

/** Draws immutable observations in fixed screen pixels; the source can later select any inspected entity. */
public final class PhysicsHud implements UIComponent {
    private static final int WIDTH = 346;
    private static final int HEIGHT = 414;
    private static final int INTEGRITY_LABEL_X = 145;
    private static final int INTEGRITY_LABEL_Y = 115;
    private static final int INTEGRITY_BAR_WIDTH = 112;
    private static final int INTEGRITY_BAR_HEIGHT = 6;
    private static final int INTEGRITY_BAR_Y = 120;
    private static final double DAMAGE_FEEDBACK_SECONDS = 5;
    private static final Color INTEGRITY_HEALTHY = new Color(105, 215, 140);
    private static final Color INTEGRITY_WARNING = new Color(255, 190, 75);
    private static final Color INTEGRITY_DAMAGED = new Color(255, 105, 85);
    private static final Color INTEGRITY_BAR_BACKGROUND = new Color(43, 51, 62);
    private static final Color INTEGRITY_BAR_BORDER = new Color(105, 120, 140);
    private final Supplier<EntitySnapshot> source;
    private final DoubleSupplier requestedAcceleration;
    private final Supplier<EntitySnapshot> controlledShip;

    /**
     * Creates the physics display using published observation and time data.
     *
     * @param source supplier of the current frozen inspection observation, which may be absent
     */
    public PhysicsHud(Supplier<EntitySnapshot> source) {
        this(source, null, null);
    }

    /**
     * Displays the client's time request alongside the server rate from the observation.
     *
     * @param source supplier of the current frozen inspection observation, which may be absent
     * @param requestedAcceleration supplier of the client's requested simulation rate multiplier
     */
    public PhysicsHud(Supplier<EntitySnapshot> source, DoubleSupplier requestedAcceleration) {
        this(source, requestedAcceleration, null);
    }

    /**
     * Displays the inspection observation and the currently assigned spacecraft's authoritative integrity.
     *
     * @param source supplier of the current frozen inspection observation, which may be absent
     * @param requestedAcceleration supplier of the client's requested simulation rate multiplier
     * @param controlledShip supplier of the currently assigned spacecraft snapshot, or null when this HUD has no
     *     separate controlled ship
     */
    public PhysicsHud(Supplier<EntitySnapshot> source, DoubleSupplier requestedAcceleration, Supplier<EntitySnapshot> controlledShip) {
        this.source = Objects.requireNonNull(source, "source");
        this.requestedAcceleration = requestedAcceleration;
        this.controlledShip = controlledShip;
    }

    @Override
    public void drawScreen(Graphics2D graphics, int width, int height) {
        draw(graphics, width, height, source.get(), controlledShip == null ? null : controlledShip.get());
    }

    /** Draws the supplied update without reading or calculating live physical state. */
    private void draw(Graphics2D graphics, int width, int height, EntitySnapshot entity, EntitySnapshot controlledShip) {
        if (entity == null || width <= 24 || height <= 24) {
            return;
        }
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
            if (requestedAcceleration == null) {
                hud.drawString(String.format(Locale.ROOT, "%s · %s · %.3gx", entity.identity().name(), entity.context().environment(), entity.context().timeAcceleration()), 14, 23);
            } else {
                hud.drawString(entity.identity().name() + " · " + entity.context().environment(), 14, 23);
                hud.drawString(String.format(Locale.ROOT, "Requested %.3gx · Server %.3gx", requestedAcceleration.getAsDouble(), entity.context().timeAcceleration()), 145, 42);
            }
            if (entity.context().numericalFailurePaused()) {
                hud.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 9));
                hud.setColor(new Color(105, 30, 35));
                hud.fillRoundRect(WIDTH - 151, 7, 140, 20, 8, 8);
                hud.setColor(new Color(255, 225, 225));
                hud.drawString("NUMERICAL FAILURE PAUSE", WIDTH - 147, 21);
            }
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
                for (double side : new double[] { -1, 1 }) hud.draw(new Line2D.Double(endX, endY, endX - 8 * Math.cos(direction + side * 0.5), endY - 8 * Math.sin(direction + side * 0.5)));
            }
            hud.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
            hud.setColor(new Color(225, 232, 240));
            hud.drawString("Total applied force", 145, 58);
            hud.drawString("+X right / +Y up", 145, 78);
            hud.drawString(String.format(Locale.ROOT, "50 px = %.3g N", range), 145, 98);
            if (this.controlledShip != null) {
                drawIntegrity(hud, controlledShip);
            }
            hud.drawString("F before impulse N: " + vector(force), 14, 142);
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
            NavigationReadout navigation = inspection == null ? null : NavigationCalculator.calculate(entity.identity().id(), body, entity.component(ShipSnapshot.class), inspection.reference(), VelocityRepresentation.TARGET_UNIVERSE_AXES);
            hud.drawString("Closing m/s: " + (navigation == null ? "N/A" : number(navigation.closingSpeed())) + " | CPA m: " + (navigation == null ? "N/A" : number(navigation.closestApproachDistance())), 14, 382);
            hud.setColor(navigation != null && navigation.brakingWarning() ? new Color(255, 105, 85) : new Color(225, 232, 240));
            hud.drawString("Brake m: " + (navigation == null ? "N/A" : number(navigation.turnAndBrakeDistance())) + (navigation != null && navigation.brakingWarning() ? "  BRAKE NOW" : ""), 14, 401);
        } finally {
            hud.dispose();
        }
    }

    /** Formats integrity from the assigned ship snapshot, independent of the current inspection selection. */
    static String integrityLabel(EntitySnapshot controlledShip) {
        if (controlledShip == null) {
            return "NO CONTROLLED SHIP";
        }
        StructuralSnapshot integrity = controlledShip.component(StructuralSnapshot.class).orElse(null);
        ShipSnapshot ship = controlledShip.component(ShipSnapshot.class).orElse(null);
        if ((ship != null && ship.wreck()) || (integrity != null && integrity.failed())) {
            return "HULL DESTROYED";
        }
        if (integrity == null) {
            return "INTEGRITY DATA N/A";
        }
        if (hasRecentDamage(controlledShip, integrity)) {
            return String.format(Locale.ROOT, "HULL %.1f%% | HIT -%.1f pts", integrity.integrityPercent(), integrity.recentDamage());
        }
        return String.format(Locale.ROOT, "HULL %.1f%%", integrity.integrityPercent());
    }

    /** Draws a compact assigned-ship health bar and recent authoritative damage notice. */
    private static void drawIntegrity(Graphics2D hud, EntitySnapshot controlledShip) {
        StructuralSnapshot integrity = controlledShip == null ? null : controlledShip.component(StructuralSnapshot.class).orElse(null);
        ShipSnapshot ship = controlledShip == null ? null : controlledShip.component(ShipSnapshot.class).orElse(null);
        boolean destroyed = (ship != null && ship.wreck()) || (integrity != null && integrity.failed());
        hud.setFont(new Font(Font.MONOSPACED, Font.BOLD, 11));
        hud.setColor(integrityTextColor(controlledShip, integrity, destroyed));
        hud.drawString(integrityLabel(controlledShip), INTEGRITY_LABEL_X, INTEGRITY_LABEL_Y);
        if (integrity == null) {
            return;
        }
        hud.setColor(INTEGRITY_BAR_BACKGROUND);
        hud.fillRoundRect(INTEGRITY_LABEL_X, INTEGRITY_BAR_Y, INTEGRITY_BAR_WIDTH, INTEGRITY_BAR_HEIGHT, 4, 4);
        int filledWidth = (int) Math.round(INTEGRITY_BAR_WIDTH * integrity.integrityRatio());
        if (filledWidth > 0) {
            hud.setColor(integrityBarColor(controlledShip, integrity, destroyed));
            hud.fillRoundRect(INTEGRITY_LABEL_X, INTEGRITY_BAR_Y, filledWidth, INTEGRITY_BAR_HEIGHT, 4, 4);
        }
        hud.setColor(INTEGRITY_BAR_BORDER);
        hud.drawRoundRect(INTEGRITY_LABEL_X, INTEGRITY_BAR_Y, INTEGRITY_BAR_WIDTH, INTEGRITY_BAR_HEIGHT, 4, 4);
    }

    private static Color integrityTextColor(EntitySnapshot controlledShip, StructuralSnapshot integrity, boolean destroyed) {
        if (destroyed || (integrity != null && hasRecentDamage(controlledShip, integrity))) {
            return INTEGRITY_DAMAGED;
        }
        if (integrity != null && integrity.integrityRatio() < 0.5) {
            return INTEGRITY_WARNING;
        }
        return new Color(225, 232, 240);
    }

    private static Color integrityBarColor(EntitySnapshot controlledShip, StructuralSnapshot integrity, boolean destroyed) {
        if (destroyed || hasRecentDamage(controlledShip, integrity) || integrity.integrityRatio() < 0.25) {
            return INTEGRITY_DAMAGED;
        }
        if (integrity.integrityRatio() < 0.6) {
            return INTEGRITY_WARNING;
        }
        return INTEGRITY_HEALTHY;
    }

    private static boolean hasRecentDamage(EntitySnapshot controlledShip, StructuralSnapshot integrity) {
        if (integrity.recentDamage() <= 0 || integrity.recentDamageSimulationSeconds() < 0) {
            return false;
        }
        double age = controlledShip.context().simulationSeconds() - integrity.recentDamageSimulationSeconds();
        return age >= 0 && age <= DAMAGE_FEEDBACK_SECONDS;
    }

    private static String vector(SnapshotVector vector) {
        return String.format(Locale.ROOT, "(%+.4g, %+.4g)", vector.x(), vector.y());
    }

    private static String number(OptionalDouble value) {
        return value.isPresent() ? String.format(Locale.ROOT, "%+.6g", value.getAsDouble()) : "N/A";
    }

}
