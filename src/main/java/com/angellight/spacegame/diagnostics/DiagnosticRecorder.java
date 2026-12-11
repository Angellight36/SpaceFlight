package com.angellight.spacegame.diagnostics;

// TODO [DAMAGE-REWORK] Review this code when reworking damage and collision results.

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import com.angellight.spacegame.GameState;
import com.angellight.spacegame.network.DiagnosticCapturePacket;
import com.angellight.spacegame.physics.PhysicalBody;
import com.angellight.spacegame.physics.RigidContactTrace;
import com.angellight.spacegame.physics.StructuralDamageTrace;
import com.angellight.spacegame.physics.StructuralIntegrity;
import com.angellight.spacegame.physics.StructuralLoad;
import com.angellight.spacegame.ship.SpaceShip;

/** Owns a filtered, buffered, machine-readable capture of one authoritative physical body. */
public final class DiagnosticRecorder implements AutoCloseable, StructuralDamageTrace {
    private static final Path ROOT = Path.of("build", "investigations", "diagnostic-recordings");
    private static final DateTimeFormatter DIRECTORY_TIME = DateTimeFormatter.ofPattern("uuuuMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC);
    private static final AtomicLong NEXT_DIRECTORY = new AtomicLong();

    private final DiagnosticCapturePacket.Target target;
    private final long ownerPlayerId;
    private final int categoryMask;
    private final Path directory;
    private final String relativePath;
    private final BufferedWriter events;
    private final BufferedWriter kinematics;
    private final BufferedWriter forces;
    private final BufferedWriter structures;
    private final BufferedWriter loads;
    private final RigidContactTrace contacts;
    private long trackedBodyId;
    private long updateIndex;
    private long eventIndex;
    private long structureIndex;
    private int rowsSinceFlush;
    private IOException failure;
    private boolean closed;

    private DiagnosticRecorder(DiagnosticCapturePacket request, long ownerPlayerId, long initialBodyId, Path outputRoot) throws IOException {
        target = request.target();
        this.ownerPlayerId = ownerPlayerId;
        categoryMask = request.categoryMask();
        trackedBodyId = initialBodyId;
        directory = createDirectory(outputRoot);
        Path displayedDirectory = ROOT.equals(outputRoot) ? ROOT.resolve(directory.getFileName()) : directory;
        relativePath = displayedDirectory.toString().replace('\\', '/');
        BufferedWriter openedEvents = null;
        BufferedWriter openedKinematics = null;
        BufferedWriter openedForces = null;
        BufferedWriter openedStructures = null;
        BufferedWriter openedLoads = null;
        RigidContactTrace openedContacts = null;
        try {
            openedEvents = openCsv("events.csv", "event_id,wall_time_utc,update_index,simulation_seconds,event,player_id,old_body_id,new_body_id,reason,detail");
            openedKinematics = selected(DiagnosticCapturePacket.KINEMATICS) ? openCsv("kinematics.csv", "update_index,wall_time_nanos,simulation_seconds,simulation_paused,body_id,present,is_spacecraft,is_wreck,x_m,y_m,heading_rad,vx_mps,vy_mps,omega_radps,mass_kg,inertia_kg_m2,integrity,max_integrity,accumulated_stress_pa,previous_sustained_stress_pa,excursion_baseline_pa,excursion_qualified,failed,failure_source,failure_seconds") : null;
            openedForces = selected(DiagnosticCapturePacket.FORCES) ? openCsv("forces.csv", "update_index,simulation_seconds,body_id,force_x_n,force_y_n,torque_nm") : null;
            openedStructures = selected(DiagnosticCapturePacket.STRUCTURE) ? openCsv("structure.csv", "event_id,tick,subdivision,solver_segment,event,body_id,simulation_seconds,elapsed_seconds,source,applied_sustained_stress_pa,previous_stress_before_pa,previous_stress_after_pa,excursion_baseline_before_pa,excursion_baseline_after_pa,excursion_qualified_before,excursion_qualified_after,new_stress_pa,expired_stress_pa,total_stress_before_pa,candidate_total_stress_pa,total_stress_after_damage_pa,total_stress_after_expiry_pa,fatigue_damage,sustained_overload_damage,instantaneous_impact_damage,damage_applied,integrity_before,integrity_after,yield_strength_used_pa,ultimate_strength_used_pa,yield_strength_after_pa,ultimate_strength_after_pa,force_magnitude_n,torque_magnitude_nm,characteristic_length_m,effective_area_m2,failure_mechanism,failure_simulation_seconds") : null;
            openedLoads = selected(DiagnosticCapturePacket.STRUCTURE) ? openCsv("load_contributions.csv", "event_id,body_id,kind,source,other_body_id,force_magnitude_n,torque_magnitude_nm,normal_force_n,tangential_force_n,stress_pa,impact_duration_s,contact_area_m2,load_start_offset_s,load_end_offset_s") : null;
            openedContacts = selected(DiagnosticCapturePacket.CONTACTS) ? RigidContactTrace.open(directory.resolve("contacts.csv"), true) : null;
            Files.writeString(directory.resolve("metadata.json"), metadata(request, ownerPlayerId, initialBodyId, Instant.now()), StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
        } catch (IOException | RuntimeException failure) {
            closeQuietly(openedContacts);
            closeQuietly(openedLoads);
            closeQuietly(openedStructures);
            closeQuietly(openedForces);
            closeQuietly(openedKinematics);
            closeQuietly(openedEvents);
            throw failure;
        }
        events = openedEvents;
        kinematics = openedKinematics;
        forces = openedForces;
        structures = openedStructures;
        loads = openedLoads;
        contacts = openedContacts;
        if (contacts != null) contacts.setBodyFilter(trackedBodyId);
        recordEvent("CAPTURE_STARTED", Instant.now(), 0, 0, -1, trackedBodyId, "request", "");
    }

    /** Creates a new capture directory and refuses to append to earlier recordings. */
    public static DiagnosticRecorder open(DiagnosticCapturePacket request, long ownerPlayerId, long initialBodyId) throws IOException {
        return open(request, ownerPlayerId, initialBodyId, ROOT);
    }

    static DiagnosticRecorder open(DiagnosticCapturePacket request, long ownerPlayerId, long initialBodyId, Path outputRoot) throws IOException {
        if (request.action() != DiagnosticCapturePacket.Action.START) {
            throw new IllegalArgumentException("A recorder can only open from a start request");
        }
        return new DiagnosticRecorder(request, ownerPlayerId, initialBodyId, java.util.Objects.requireNonNull(outputRoot, "outputRoot"));
    }

    /** {@return output folder relative to the SpaceFlight project directory} */
    public String relativePath() { return relativePath; }

    /** {@return a message describing a writer failure, or {@code null} while collection is healthy} */
    public String failureMessage() {
        if (failure != null) return failure.getMessage();
        return contacts == null ? null : contacts.failureMessage();
    }

    /** {@return the currently selected body ID, or -1 while a followed assignment is unavailable} */
    public long trackedBodyId() { return trackedBodyId; }

    /** {@return persistent player identity followed by this recording, or the fixed body's owner} */
    public long ownerPlayerId() { return ownerPlayerId; }

    /** {@return true when the session follows a player's spacecraft instead of one fixed body} */
    public boolean followsControlledSpacecraft() { return target == DiagnosticCapturePacket.Target.CONTROLLED_SPACECRAFT; }

    /** Advances a following capture to a replacement ship and records the identity change. */
    public void transitionTarget(long newBodyId, String reason, double simulationSeconds) {
        if (!followsControlledSpacecraft() || newBodyId == trackedBodyId) return;
        long previousBodyId = trackedBodyId;
        trackedBodyId = newBodyId;
        if (contacts != null) contacts.setBodyFilter(newBodyId);
        String detail = "respawn".equals(reason) ? "new ship" : "";
        recordEvent("IDENTITY_TRANSITION", Instant.now(), updateIndex, simulationSeconds, previousBodyId, newBodyId, reason, detail);
    }

    /** Records spacecraft destruction without ending the capture, leaving respawn following active. */
    public void recordShipDestroyed(long bodyId, long spacecraftId, double simulationSeconds) {
        recordEvent("SHIP_DESTROYED", Instant.now(), updateIndex, simulationSeconds, bodyId, bodyId, "wrecked", "spacecraft_id=" + spacecraftId);
    }

    /** Captures the selected body's authoritative state once at the end of each server update. */
    public void recordUpdate(double simulationSeconds, boolean paused, PhysicalBody body, GameState state) {
        if (!closed && kinematics != null) {
            if (body == null) {
                writeRow(kinematics, updateIndex, System.nanoTime(), simulationSeconds, paused, trackedBodyId, false, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null);
            } else {
                StructuralIntegrity integrity = body.getStructuralIntegrity();
                SpaceShip ship = spacecraftFor(state, body);
                com.angellight.spacegame.math.Vec2 position = body.getUniversePosition();
                com.angellight.spacegame.math.Vec2 velocity = body.getUniverseVelocity();
                writeRow(kinematics, updateIndex, System.nanoTime(), simulationSeconds, paused, body.getID(), true, ship != null, ship != null && ship.isWreck(), position.x, position.y, body.getUniverseHeading().getTheta(), velocity.x, velocity.y, body.getAngularVelocity(), body.getMass(), body.getMomentOfInertia(), integrity == null ? null : integrity.integrity(), integrity == null ? null : integrity.maxIntegrity(), integrity == null ? null : integrity.accumulatedStressPascals(), integrity == null ? null : integrity.previousContinuousStressPascals(), integrity == null ? null : integrity.continuousExcursionBaselinePascals(), integrity == null ? null : integrity.continuousExcursionQualified(), integrity == null ? null : integrity.failed(), integrity == null ? null : integrity.failureSource(), integrity == null ? null : integrity.failureSimulationSeconds());
            }
        }
        updateIndex++;
    }

    /** Captures the prepared net force and torque once per outer update when selected. */
    public void recordPreparedForces(double simulationSeconds, PhysicalBody body) {
        if (closed || forces == null || body == null) return;
        com.angellight.spacegame.math.Vec2 force = body.getAccumulatedForceRef();
        writeRow(forces, updateIndex, simulationSeconds, body.getID(), force.x, force.y, body.getAccumulatedTorque());
    }

    @Override
    public boolean recordsBody(long bodyId) {
        return !closed && selected(DiagnosticCapturePacket.STRUCTURE) && trackedBodyId == bodyId;
    }

    @Override
    public void recordContinuous(long tick, int subdivision, int segment, PhysicalBody body, double forceMagnitudeNewtons, double torqueMagnitudeNewtonMeters, double characteristicLengthMeters, double effectiveAreaSquareMeters, List<StructuralLoad> activeLoads, StructuralIntegrity.ContinuousTrace damage) {
        if (!recordsBody(body.getID())) return;
        long id = ++structureIndex;
        writeRow(structures, id, tick, subdivision, segment, "CONTINUOUS", body.getID(), damage.simulationSeconds(), damage.elapsedSeconds(), damage.source(), damage.appliedSustainedStressPascals(), damage.previousSustainedStressBeforePascals(), damage.previousSustainedStressAfterPascals(), damage.excursionBaselineBeforePascals(), damage.excursionBaselineAfterPascals(), damage.excursionQualifiedBefore(), damage.excursionQualifiedAfter(), damage.newlyAccumulatedStressPascals(), damage.expiredStressPascals(), damage.accumulatedStressBeforePascals(), damage.candidateAccumulatedStressPascals(), damage.accumulatedStressAfterDamagePascals(), damage.accumulatedStressAfterExpiryPascals(), damage.fatigueDamage(), damage.sustainedOverloadDamage(), 0, damage.damageApplied(), damage.integrityBefore(), damage.integrityAfter(), damage.effectiveYieldStrengthUsedPascals(), damage.effectiveUltimateStrengthUsedPascals(), damage.effectiveYieldStrengthAfterPascals(), damage.effectiveUltimateStrengthAfterPascals(), forceMagnitudeNewtons, torqueMagnitudeNewtonMeters, characteristicLengthMeters, effectiveAreaSquareMeters, damage.failureMechanism(), damage.failureSimulationSeconds());
        for (StructuralLoad load : activeLoads) {
            writeRow(loads, id, body.getID(), "CONTINUOUS", load.source(), null, load.forceMagnitudeNewtons(), load.torqueMagnitudeNewtonMeters(), null, null, null, null, null, load.startOffsetSeconds(), load.endOffsetSeconds());
        }
    }

    @Override
    public void recordImpacts(long tick, int subdivision, int segment, PhysicalBody body, StructuralIntegrity.ImpactTrace damage) {
        if (!recordsBody(body.getID())) return;
        long id = ++structureIndex;
        writeRow(structures, id, tick, subdivision, segment, "IMPACT", body.getID(), damage.simulationSeconds(), 0, "impact batch", null, null, null, null, null, null, null, damage.newlyAccumulatedStressPascals(), 0, damage.accumulatedStressBeforePascals(), damage.candidateAccumulatedStressPascals(), damage.accumulatedStressAfterPascals(), damage.accumulatedStressAfterPascals(), damage.fatigueDamage(), 0, damage.instantaneousImpactDamage(), damage.damageApplied(), damage.integrityBefore(), damage.integrityAfter(), damage.effectiveYieldStrengthUsedPascals(), damage.effectiveUltimateStrengthUsedPascals(), damage.effectiveYieldStrengthAfterPascals(), damage.effectiveUltimateStrengthAfterPascals(), null, null, null, null, damage.failureMechanism(), damage.failureSimulationSeconds());
        for (StructuralIntegrity.ImpactContribution contribution : damage.contributions()) {
            com.angellight.spacegame.physics.ImpactStressEstimator.Estimate estimate = contribution.estimate();
            writeRow(loads, id, body.getID(), "IMPACT", contribution.source(), contribution.otherBodyId(), Math.hypot(estimate.normalForceNewtons(), estimate.tangentialForceNewtons()), 0, estimate.normalForceNewtons(), estimate.tangentialForceNewtons(), estimate.stressPascals(), estimate.durationSeconds(), estimate.effectiveContactAreaSquareMeters(), null, null);
        }
    }

    /** {@return the opt-in solver trace, or null when contact recording was not selected} */
    public RigidContactTrace contactTrace() { return contacts; }

    /** Flushes and closes all active category files, preserving the first I/O failure. */
    @Override
    public void close() throws IOException {
        close("requested");
    }

    /** Flushes the capture and marks why collection ended. */
    public void close(String reason) throws IOException {
        if (closed) return;
        recordEvent("CAPTURE_STOPPED", Instant.now(), updateIndex, 0, trackedBodyId, trackedBodyId, reason, "");
        closed = true;
        IOException closeFailure = failure;
        closeFailure = closeOne(contacts, closeFailure);
        closeFailure = closeOne(loads, closeFailure);
        closeFailure = closeOne(structures, closeFailure);
        closeFailure = closeOne(forces, closeFailure);
        closeFailure = closeOne(kinematics, closeFailure);
        closeFailure = closeOne(events, closeFailure);
        if (closeFailure != null) throw closeFailure;
    }

    private void recordEvent(String event, Instant wallTime, long update, double simulationSeconds, long oldBodyId, long newBodyId, String reason, String detail) {
        writeRow(events, ++eventIndex, wallTime.toString(), update, simulationSeconds, event, ownerPlayerId, oldBodyId, newBodyId, reason, detail);
    }

    private boolean selected(int category) {
        return (categoryMask & category) != 0;
    }

    private BufferedWriter openCsv(String filename, String header) throws IOException {
        BufferedWriter writer = Files.newBufferedWriter(directory.resolve(filename), StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
        writer.write(header);
        writer.newLine();
        writer.flush();
        return writer;
    }

    private void writeRow(BufferedWriter writer, Object... values) {
        if (writer == null || closed || failure != null) return;
        StringBuilder line = new StringBuilder(512);
        for (int index = 0; index < values.length; index++) {
            if (index > 0) line.append(',');
            appendCsv(line, values[index]);
        }
        try {
            writer.write(line.toString());
            writer.newLine();
            rowsSinceFlush++;
            if (rowsSinceFlush >= 256) {
                flushWriters();
            }
        } catch (IOException exception) {
            failure = exception;
        }
    }

    private void flushWriters() throws IOException {
        if (events != null) events.flush();
        if (kinematics != null) kinematics.flush();
        if (forces != null) forces.flush();
        if (structures != null) structures.flush();
        if (loads != null) loads.flush();
        if (contacts != null) {
            rowsSinceFlush = 0;
            return;
        }
        rowsSinceFlush = 0;
    }

    private static void appendCsv(StringBuilder line, Object value) {
        if (value == null) return;
        String text = value.toString();
        if (text.indexOf(',') >= 0 || text.indexOf('"') >= 0 || text.indexOf('\n') >= 0 || text.indexOf('\r') >= 0) {
            line.append('"').append(text.replace("\"", "\"\"")).append('"');
        } else {
            line.append(text);
        }
    }

    private static Path createDirectory(Path outputRoot) throws IOException {
        Files.createDirectories(outputRoot);
        String timestamp = DIRECTORY_TIME.format(Instant.now());
        while (true) {
            Path candidate = outputRoot.resolve(timestamp + "-" + NEXT_DIRECTORY.incrementAndGet());
            try {
                return Files.createDirectory(candidate);
            } catch (java.nio.file.FileAlreadyExistsException duplicate) {
                // The monotonic suffix selects another new capture directory.
            }
        }
    }

    private static String metadata(DiagnosticCapturePacket request, long ownerPlayerId, long initialBodyId, Instant created) {
        return "{\n  \"created_utc\": \"" + created + "\",\n  \"target\": \"" + request.target() + "\",\n  \"target_entity_id\": " + request.targetEntityId() + ",\n  \"initial_physical_body_id\": " + initialBodyId + ",\n  \"owner_player_id\": " + ownerPlayerId + ",\n  \"category_mask\": " + request.categoryMask() + "\n}\n";
    }

    private static SpaceShip spacecraftFor(GameState state, PhysicalBody body) {
        for (SpaceShip ship : state.spacecraft) {
            if (ship.physicalBody == body) return ship;
        }
        return null;
    }

    private static void closeQuietly(AutoCloseable closeable) {
        if (closeable == null) return;
        try {
            closeable.close();
        } catch (Exception ignored) {
            // Preserve the original opening failure.
        }
    }

    private static IOException closeOne(AutoCloseable closeable, IOException failure) {
        if (closeable == null) return failure;
        try {
            closeable.close();
        } catch (Exception exception) {
            IOException io = exception instanceof IOException value ? value : new IOException(exception);
            if (failure == null) return io;
            failure.addSuppressed(io);
        }
        return failure;
    }
}
