package com.angellight.spacegame.physics;

// TODO [DAMAGE-REWORK] Review this code when reworking damage and collision results.

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

/** Writes opt-in, read-only contact and integration observations for deterministic physics investigations. */
public final class RigidContactTrace implements AutoCloseable {
    private static final String HEADER = "event,tick,subdivision,simulation_seconds,body_a,body_b,separation_m,separation_tolerance_m,normal_speed_mps,contact_x_m,contact_y_m,normal_x,normal_y,tangent_x,tangent_y,a_x_m,a_y_m,a_heading_rad,a_vx_mps,a_vy_mps,a_omega_radps,a_force_x_n,a_force_y_n,a_torque_nm,b_x_m,b_y_m,b_heading_rad,b_vx_mps,b_vy_mps,b_omega_radps,b_force_x_n,b_force_y_n,b_torque_nm,normal_reaction_n,friction_reaction_n,force_first_iterations,force_first_residual,velocity_iterations,velocity_residual,force_final_iterations,force_final_residual,overlap_iterations,overlap_residual,correction_lambda,correction_a_dx_m,correction_a_dy_m,correction_a_dheading_rad,correction_b_dx_m,correction_b_dy_m,correction_b_dheading_rad,separation_before_m,separation_after_m,segment_seconds,note";

    private final BufferedWriter writer;
    private final boolean sampleEverySubdivision;
    private IOException failure;
    private int rowsSinceFlush;
    private long bodyFilter = -1;
    private boolean bodyFilterEnabled;

    private RigidContactTrace(Path path, boolean sampleEverySubdivision) throws IOException {
        this.sampleEverySubdivision = sampleEverySubdivision;
        Path absolutePath = path.toAbsolutePath();
        Path parent = absolutePath.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        writer = Files.newBufferedWriter(absolutePath, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
        writer.write(HEADER);
        writer.newLine();
        writer.flush();
    }

    /**
     * Opens a new CSV file and refuses to overwrite an earlier diagnostic trace.
     *
     * @param path path for the new CSV diagnostic trace
     * @return open diagnostic writer owned by the caller
     * @throws IOException if the output file already exists or the trace cannot be created or initialized
     */
    public static RigidContactTrace open(Path path) throws IOException {
        return open(path, false);
    }

    /**
     * Opens a new CSV file and optionally samples contact and integration state at every physics subdivision.
     *
     * @param path path for the new CSV diagnostic trace
     * @param sampleEverySubdivision whether to include subdivision samples in addition to diagnostic events
     * @return open diagnostic writer owned by the caller
     * @throws IOException if the output file already exists or the trace cannot be created or initialized
     */
    public static RigidContactTrace open(Path path, boolean sampleEverySubdivision) throws IOException {
        if (path == null) {
            throw new NullPointerException("path");
        }
        return new RigidContactTrace(path, sampleEverySubdivision);
    }

    boolean sampleEverySubdivision() { return sampleEverySubdivision; }

    /** Restricts subsequently written solver rows to one body, or suppresses them when a followed body is unavailable.
     *
     * @param bodyId selected body ID, or -1 when a followed assignment is temporarily unavailable
     */
    public void setBodyFilter(long bodyId) {
        if (bodyId < -1) {
            throw new IllegalArgumentException("Body filter must be nonnegative or -1 for no selected body");
        }
        bodyFilter = bodyId;
        bodyFilterEnabled = true;
    }

    /** {@return an I/O failure that disabled collection, or {@code null} if the trace is healthy} */
    public String failureMessage() {
        return failure == null ? null : failure.getMessage();
    }

    @Override
    public void close() throws IOException {
        IOException closeFailure = null;
        try {
            writer.close();
        } catch (IOException exception) {
            closeFailure = exception;
        }
        if (failure != null) {
            if (closeFailure != null) {
                failure.addSuppressed(closeFailure);
            }
            throw failure;
        }
        if (closeFailure != null) {
            throw closeFailure;
        }
    }

    /** Records one contact phase, correction or integration sample; null optional values become empty CSV cells. */
    void record(String event, Context context, RigidCollisionDetector.Contact contact, double tolerance, BodyState stateA, BodyState stateB, SolverStats stats, double normalReaction, double frictionReaction, double correctionLambda, PoseDelta correctionA, PoseDelta correctionB, double separationBefore, double separationAfter, double segmentSeconds, String note) {
        if (failure != null || (bodyFilterEnabled && (bodyFilter < 0 || bodyFilter != contact.a().getID() && bodyFilter != contact.b().getID()))) {
            return;
        }
        StringBuilder line = new StringBuilder(640);
        append(line, event);
        append(line, context.tick());
        append(line, context.subdivision());
        append(line, context.simulationSeconds());
        append(line, contact.a().getID());
        append(line, contact.b().getID());
        append(line, contact.separation());
        append(line, tolerance);
        append(line, contact.normalSpeed());
        append(line, contact.pointX());
        append(line, contact.pointY());
        append(line, contact.normalX());
        append(line, contact.normalY());
        append(line, -contact.normalY());
        append(line, contact.normalX());
        appendState(line, stateA);
        appendState(line, stateB);
        append(line, normalReaction);
        append(line, frictionReaction);
        appendStats(line, stats);
        append(line, correctionLambda);
        appendDelta(line, correctionA);
        appendDelta(line, correctionB);
        append(line, separationBefore);
        append(line, separationAfter);
        append(line, segmentSeconds);
        append(line, note);
        write(line);
    }

    private static void appendState(StringBuilder line, BodyState state) {
        append(line, state.x());
        append(line, state.y());
        append(line, state.heading());
        append(line, state.velocityX());
        append(line, state.velocityY());
        append(line, state.angularVelocity());
        append(line, state.forceX());
        append(line, state.forceY());
        append(line, state.torque());
    }

    private static void appendStats(StringBuilder line, SolverStats stats) {
        append(line, stats.forceFirstIterations());
        append(line, stats.forceFirstResidual());
        append(line, stats.velocityIterations());
        append(line, stats.velocityResidual());
        append(line, stats.forceFinalIterations());
        append(line, stats.forceFinalResidual());
        append(line, stats.overlapIterations());
        append(line, stats.overlapResidual());
    }

    private static void appendDelta(StringBuilder line, PoseDelta delta) {
        if (delta == null) {
            append(line, null);
            append(line, null);
            append(line, null);
            return;
        }
        append(line, delta.x());
        append(line, delta.y());
        append(line, delta.heading());
    }

    private static void append(StringBuilder line, Object value) {
        if (line.length() > 0) {
            line.append(',');
        }
        if (value == null) {
            return;
        }
        String text = value.toString();
        if (text.indexOf(',') >= 0 || text.indexOf('"') >= 0 || text.indexOf('\n') >= 0) {
            line.append('"').append(text.replace("\"", "\"\"")).append('"');
        } else {
            line.append(text);
        }
    }

    private void write(StringBuilder line) {
        try {
            writer.write(line.toString());
            writer.newLine();
            rowsSinceFlush++;
            if (rowsSinceFlush >= 256) {
                writer.flush();
                rowsSinceFlush = 0;
            }
        } catch (IOException exception) {
            failure = exception;
        }
    }

    record Context(long tick, int subdivision, double simulationSeconds, boolean sampleContact) { }

    record BodyState(double x, double y, double heading, double velocityX, double velocityY, double angularVelocity, double forceX, double forceY, double torque) { }

    static BodyState capture(PhysicalBody body, double forceX, double forceY, double torque) {
        com.angellight.spacegame.math.Vec2 position = body.getPosition();
        com.angellight.spacegame.math.Vec2 velocity = body.getVelocity();
        return new BodyState(position.x, position.y, body.getHeading().getTheta(), velocity.x, velocity.y, body.getAngularVelocity(), forceX, forceY, torque);
    }

    static BodyState captureCurrentLoads(PhysicalBody body) {
        com.angellight.spacegame.math.Vec2 force = body.getAccumulatedForceRef();
        return capture(body, force.x, force.y, body.getAccumulatedTorque());
    }

    record SolverStats(int forceFirstIterations, double forceFirstResidual, int velocityIterations, double velocityResidual, int forceFinalIterations, double forceFinalResidual, int overlapIterations, double overlapResidual) {
        static SolverStats empty() {
            return new SolverStats(0, 0, 0, 0, 0, 0, 0, 0);
        }
    }

    record PoseDelta(double x, double y, double heading) { }

    record Reaction(double normal, double friction) { }
}
