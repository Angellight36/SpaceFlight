package com.angellight.spacegame.physics;

// TODO [DAMAGE-REWORK] Review this code when reworking damage and collision results.

import java.util.HashSet;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.Map;

import com.angellight.spacegame.snapshot.CollisionSnapshot;
    /** Advances prepared motion through swept rigid impacts and persistent contact forces. */
public final class RigidCollisionAdvancer {
    private static final int MAX_CONTACT_EVENTS_PER_INTERVAL = 4096;

    private final PhysicsRegistry physics;
    private final RigidCollisionWork work = new RigidCollisionWork();
    private final RigidCollisionDetector detector;
    private RigidCollisionDetector traceDetector;
    private final RigidCollisionResponse response = new RigidCollisionResponse();
    private final RigidContactSolver contactSolver;
    private final Set<RigidCollisionDetector.BodyPair> persistentPairs = new HashSet<>();
    private final List<MechanicalImpact> mechanicalImpacts = new ArrayList<>();
    private final List<StructuralLoad> structuralLoads = new ArrayList<>();
    private RigidContactTrace trace;
    private RigidContactTrace.Context diagnosticContext;

    /**
     * Impact events applied while one prepared interval was fully advanced.
     *
     * @param impactsApplied number of contact responses that applied an impact impulse in the interval
     */
    public record AdvanceResult(int impactsApplied) { }

    /** Receives safe event boundaries after temporary contact forces have been restored. */
    public interface StructuralEventHandler {
        /**
         * Limits one proposed solver segment to the earliest predicted continuous structural failure.
         * The solver can preview alternative loads before selecting the segment to advance.
         * Only {@link #completeEvent} commits damage.
         *
         * @param elapsedOffsetSeconds simulated seconds already advanced within this caller-sized interval
         * @param proposedSeconds duration of the proposed segment in simulated seconds
         * @param contactLoads solved persistent-contact load magnitudes for the segment
         * @return permitted duration in seconds, at most the proposed duration
         */
        double limitSegmentSeconds(double elapsedOffsetSeconds, double proposedSeconds, List<StructuralLoad> contactLoads);
        /**
         * Applies damage and consequences after a completed segment and any impact at its end.
         *
         * @param startOffsetSeconds completed segment start in simulated seconds from the caller interval start
         * @param endOffsetSeconds completed segment end in simulated seconds from the caller interval start
         * @param contactLoads solved persistent-contact load magnitudes for the segment
         * @param impacts resolved impulses at the boundary, empty when no impact occurred there
         */
        void completeEvent(double startOffsetSeconds, double endOffsetSeconds, List<StructuralLoad> contactLoads, List<MechanicalImpact> impacts);
    }

    /**
     * Work performed by the active rigid solver during one outer simulation update.
     *
     * @param trajectoryChecks swept pair trajectories examined for contact
     * @param sweepIterations iterations spent searching for swept contacts
     * @param impactEvents contact responses that applied an impact impulse
     * @param constraintIterations iterations in the contact constraint solves
     * @param frictionIterations iterations spent settling friction constraints
     * @param overlapCorrections overlap corrections applied to body positions
     * @param convergenceFailures detected failures of the solver to converge
     * @param searchLimitHits swept searches that exhausted their iteration budget
     * @param integrationSegments pieces of simulated time advanced between solver events
     */
    public record Work(long trajectoryChecks, long sweepIterations, long impactEvents, long constraintIterations, long frictionIterations, long overlapCorrections, long convergenceFailures, long searchLimitHits, long integrationSegments) { }

    /**
     * Creates an event advancer for one authoritative physical registry.
     *
     * @param physics authoritative body registry the operation reads or advances
     */
    public RigidCollisionAdvancer(PhysicsRegistry physics) {
        this.physics = Objects.requireNonNull(physics, "physics");
        detector = new RigidCollisionDetector(work);
        contactSolver = new RigidContactSolver(work);
    }

    /**
     * Enables or disables diagnostic CSV output without changing collision queries or solver decisions.
     *
     * @param trace open diagnostic trace to receive events, or {@code null} to disable tracing
     */
    public void setDiagnosticTrace(RigidContactTrace trace) {
        this.trace = trace;
        traceDetector = trace == null ? null : new RigidCollisionDetector();
        contactSolver.setDiagnosticTrace(trace);
    }

    /**
     * Supplies the outer tick and subdivision context used by opt-in contact observations.
     *
     * @param tick outer simulation tick number recorded in the trace
     * @param subdivision zero-based physics subdivision index within the tick
     * @param subdivisionCount number of subdivisions in the outer simulation tick
     * @param simulationSeconds simulated seconds at the start of this subdivision
     */
    public void beginDiagnosticStep(long tick, int subdivision, int subdivisionCount, double simulationSeconds) {
        if (trace == null) {
            diagnosticContext = null;
            contactSolver.setDiagnosticContext(null);
            return;
        }
        diagnosticContext = new RigidContactTrace.Context(tick, subdivision, simulationSeconds, subdivision == subdivisionCount - 1 || trace.sampleEverySubdivision());
        contactSolver.setDiagnosticContext(diagnosticContext);
    }

    /** Starts a fresh telemetry window before the caller advances one authoritative outer update. */
    public void beginWorkWindow() {
        work.reset();
    }

    /** {@return active rigid-collision cost and resolution counts for the current telemetry window} */
    public Work work() {
        RigidCollisionWork.Snapshot snapshot = work.snapshot();
        return new Work(snapshot.trajectoryChecks(), snapshot.sweepIterations(), snapshot.impactEvents(), snapshot.constraintIterations(), snapshot.frictionIterations(), snapshot.overlapCorrections(), snapshot.convergenceFailures(), snapshot.searchLimitHits(), snapshot.integrationSegments());
    }

    /**
     * Captures active rigid contacts and the last solved support forces for authoritative snapshots.
     *
     * @return collision snapshots indexed by physical-body ID
     */
    public Map<Long, CollisionSnapshot> captureDiagnostics() {
        return contactSolver.captureDiagnostics(physics);
    }

    /** {@return the damageable bodies' most recently solved persistent-contact load magnitudes} */
    public List<StructuralLoad> structuralLoads() { return List.copyOf(structuralLoads); }

    /** {@return and clears each resolved, damage-relevant impact from the latest interval} */
    public List<MechanicalImpact> drainMechanicalImpacts() {
        List<MechanicalImpact> result = List.copyOf(mechanicalImpacts);
        mechanicalImpacts.clear();
        return result;
    }

    /**
     * Consumes the already prepared forces over the full interval, splitting motion at each
     * earliest closing impact while persistent contacts supply normal and Coulomb tangential
     * reactions. External loads remain unchanged across event segments and are cleared once the
     * interval completes. Simultaneous contacts use projected constraint iterations.
     *
     * <p>Initial overlaps receive relaxed position correction and zero-restitution velocity
     * constraints. New closing contacts use restitution once; contacts that remain touching use
     * nonnegative normal support forces, static friction while sticking, and kinetic friction while
     * sliding. Kinetic slip transitions split the trajectory at the predicted zero-slip instant.</p>
     *
     * @param duration positive finite amount of simulated time to advance, in seconds
     * @return applied impacts for a completely advanced interval
     * @throws IllegalArgumentException if the duration is not positive and finite
     * @throws EventLimitException if the event budget is reached before the remaining duration is processed
     * @throws RigidCollisionDetector.SearchLimitException if a swept query cannot converge
     * @throws CollisionResolutionException if a contact constraint cannot converge
     */
    public AdvanceResult advance(double duration) {
        return advance(duration, null);
    }

    /**
     * Advances while delivering structural work at solver-safe segment and impact boundaries.
     *
     * @param duration positive finite amount of simulated time to advance, in seconds
     * @param structuralEvents optional callbacks for structural load limits and completed events, or {@code null}
     *     to omit them
     * @return number of contact impulses applied while completing the requested interval
     * @throws IllegalArgumentException if the interval is nonpositive or nonfinite
     * @throws EventLimitException if the event budget is exhausted before the interval completes
     * @throws RigidCollisionDetector.SearchLimitException if a swept query exhausts its search budget
     * @throws CollisionResolutionException if a contact constraint cannot converge
     * @see #advance(double)
     */
    public AdvanceResult advance(double duration, StructuralEventHandler structuralEvents) {
        if (!Double.isFinite(duration) || duration <= 0) {
            throw new IllegalArgumentException("Rigid collision interval must be positive and finite");
        }
        mechanicalImpacts.clear();
        structuralLoads.clear();
        if (trace != null && diagnosticContext == null) {
            beginDiagnosticStep(0, 0, 1, 0);
        }
        double remaining = duration;
        int impacts = 0;
        int processedEvents = 0;
        double elapsed = 0;
        Set<RigidCollisionDetector.BodyPair> ignoredPairs = new HashSet<>();
        while (remaining > 0) {
            double segmentStart = elapsed;
            double segmentDuration = 0;
            List<StructuralLoad> completedContactLoads = List.of();
            List<MechanicalImpact> completedImpacts = List.of();
            boolean intervalComplete = false;
            if (diagnosticContext != null) {
                contactSolver.setDiagnosticContext(new RigidContactTrace.Context(diagnosticContext.tick(), diagnosticContext.subdivision(), diagnosticContext.simulationSeconds() + elapsed, diagnosticContext.sampleContact()));
            }
            try (RigidContactSolver.PreparedLoads contactLoads = contactSolver.prepare(physics, persistentPairs, remaining)) {
                Set<RigidCollisionDetector.BodyPair> currentPairs = new HashSet<>();
                for (RigidCollisionDetector.Contact current : detector.contactsAtCurrentState(physics)) {
                    currentPairs.add(new RigidCollisionDetector.BodyPair(current.a(), current.b()));
                }
                ignoredPairs.retainAll(currentPairs);

                List<RigidCollisionDetector.Contact> next = detector.earliestImpactBatch(physics, remaining, ignoredPairs, persistentPairs);
                double impactTime = next.isEmpty() ? Double.POSITIVE_INFINITY : next.get(0).time();
                if (!next.isEmpty() && (!Double.isFinite(impactTime) || impactTime < 0 || impactTime > remaining)) {
                    throw new IllegalStateException("Rigid collision detector returned an event outside the remaining interval");
                }
                double frictionTransition = contactLoads.nextKineticTransitionSeconds();
                boolean frictionFirst = frictionTransition < impactTime;
                double proposedTime = frictionFirst ? frictionTransition : next.isEmpty() ? remaining : impactTime;
                proposedTime = Math.min(proposedTime, remaining);
                if (!Double.isFinite(proposedTime) || proposedTime < 0) {
                    throw new IllegalStateException("Rigid solver returned an invalid segment duration");
                }
                double stepTime = proposedTime;
                boolean structuralCut = false;
                if (structuralEvents != null && proposedTime > 0) {
                    double predicted = limitStructuralSegment(structuralEvents, elapsed, proposedTime, contactLoads.structuralLoads());
                    stepTime = predicted;
                    structuralCut = predicted < proposedTime;
                    if (structuralCut && stepTime == 0) {
                        stepTime = Math.nextUp(0.0);
                    }
                }
                if (!structuralCut && frictionFirst) {
                    processedEvents++;
                    if (processedEvents > MAX_CONTACT_EVENTS_PER_INTERVAL) {
                        throw new EventLimitException(remaining, "Rigid friction transition limit reached before the remaining interval completed");
                    }
                } else if (!structuralCut && !next.isEmpty() && processedEvents + next.size() > MAX_CONTACT_EVENTS_PER_INTERVAL) {
                    RigidCollisionDetector.Contact candidate = next.get(0);
                    throw new EventLimitException(remaining, "Rigid collision event limit reached after " + processedEvents + " events with candidate " + candidate.a().getID() + "/" + candidate.b().getID() + " at t=" + candidate.time() + " vn=" + candidate.normalSpeed() + " kind=" + candidate.kind());
                }
                if (!structuralCut && frictionFirst && stepTime == 0 && remaining > 0) {
                    stepTime = remaining - Math.nextDown(remaining);
                }
                if (stepTime > 0) {
                    if (!structuralCut && stepTime == proposedTime && remaining - stepTime == remaining) {
                        stepTime = remaining - Math.nextDown(remaining);
                    }
                    List<StructuralLoad> segmentLoads = contactLoads.structuralLoads();
                    RigidContactSolver.EndpointCorrection correction = null;
                    if (!structuralCut && !frictionFirst && next.isEmpty()) {
                        correction = contactSolver.endpointCorrection(physics, contactLoads, stepTime);
                        // A correction spanning a new structural boundary would use the wrong end contact.
                        if (correction != null && structuralEvents != null && limitStructuralSegment(structuralEvents, elapsed, stepTime, correction.structuralLoads()) < stepTime) {
                            correction = null;
                        }
                        if (correction != null) segmentLoads = correction.structuralLoads();
                    }
                    work.integrationSegment();
                    integratePrepared(stepTime, !structuralCut && !frictionFirst && !next.isEmpty() ? next : List.of(), correction);
                    recordStructuralLoads(segmentLoads, elapsed, elapsed + stepTime);
                    remaining -= stepTime;
                    elapsed += stepTime;
                    segmentDuration = stepTime;
                    completedContactLoads = segmentLoads;
                    if (!structuralCut && !frictionFirst && !next.isEmpty()) {
                        ignoredPairs.clear();
                    }
                }
                if (!structuralCut && !frictionFirst) {
                    if (next.isEmpty()) {
                        intervalComplete = true;
                    } else {
                        List<RigidCollisionResponse.Result> results = response.resolveBatch(physics, next);
                        processedEvents += next.size();
                        List<MechanicalImpact> resolvedImpacts = new ArrayList<>();
                        for (int index = 0; index < next.size(); index++) {
                            RigidCollisionDetector.Contact contact = next.get(index);
                            RigidCollisionDetector.BodyPair pair = new RigidCollisionDetector.BodyPair(contact.a(), contact.b());
                            persistentPairs.add(pair);
                            if (trace != null) {
                                RigidCollisionDetector.Contact after = traceDetector.contactAtCurrentState(contact.a(), contact.b());
                                RigidContactTrace.Reaction reaction = contactSolver.reactionFor(contact);
                                trace.record("IMPACT", diagnosticContext, contact, traceDetector.spatialTolerance(contact.a(), contact.b()), RigidContactTrace.captureCurrentLoads(contact.a()), RigidContactTrace.captureCurrentLoads(contact.b()), RigidContactTrace.SolverStats.empty(), reaction.normal(), reaction.friction(), Double.NaN, null, null, contact.separation(), after == null ? Double.NaN : after.separation(), 0, "applied=" + results.get(index).applied());
                            }
                            if (results.get(index).applied()) {
                                impacts++;
                                work.impactEvent();
                                if (contact.a().getStructuralIntegrity() != null || contact.b().getStructuralIntegrity() != null) {
                                    RigidCollisionResponse.Result result = results.get(index);
                                    MechanicalImpact impact = new MechanicalImpact(contact.a(), contact.b(), result.impulseMagnitude(), result.tangentialImpulseMagnitude(), result.normalSpeedBefore(), result.tangentialSpeedBefore(), result.normalSpeedAfter(), result.normalEffectiveMassKilograms(), elapsed);
                                    mechanicalImpacts.add(impact);
                                    resolvedImpacts.add(impact);
                                }
                            } else {
                                ignoredPairs.add(pair);
                            }
                        }
                        completedImpacts = List.copyOf(resolvedImpacts);
                    }
                }
            }
            if (structuralEvents != null && (segmentDuration > 0 || !completedImpacts.isEmpty())) {
                structuralEvents.completeEvent(segmentStart, elapsed, completedContactLoads, completedImpacts);
            }
            if (intervalComplete) {
                break;
            }
        }
        physics.clearPreparedForces();
        return new AdvanceResult(impacts);
    }

    private void recordStructuralLoads(List<StructuralLoad> loads, double startOffsetSeconds, double endOffsetSeconds) {
        if (endOffsetSeconds <= startOffsetSeconds) {
            return;
        }
        for (StructuralLoad load : loads) {
            structuralLoads.add(new StructuralLoad(load.body(), load.forceMagnitudeNewtons(), load.torqueMagnitudeNewtonMeters(), load.source(), startOffsetSeconds, endOffsetSeconds));
        }
    }

    private static double limitStructuralSegment(StructuralEventHandler structuralEvents, double elapsed, double proposedSeconds, List<StructuralLoad> loads) {
        double predicted = structuralEvents.limitSegmentSeconds(elapsed, proposedSeconds, loads);
        if (!Double.isFinite(predicted) || predicted < 0 || predicted > proposedSeconds) {
            throw new IllegalStateException("Structural event handler returned a segment outside the proposed interval");
        }
        return predicted;
    }

    /** Integrates one already prepared segment and records exact signed gaps for observed pairs. */
    private void integratePrepared(double seconds, List<RigidCollisionDetector.Contact> eventCandidates, RigidContactSolver.EndpointCorrection correction) {
        boolean sampleIntegration = diagnosticContext != null && diagnosticContext.sampleContact() || !eventCandidates.isEmpty();
        if (trace == null || !sampleIntegration) {
            advanceWithEndpoint(seconds, correction);
            return;
        }
        Map<RigidCollisionDetector.BodyPair, RigidCollisionDetector.Contact> before = new java.util.LinkedHashMap<>();
        for (RigidCollisionDetector.Contact contact : traceDetector.contactsAtCurrentState(physics)) {
            before.put(new RigidCollisionDetector.BodyPair(contact.a(), contact.b()), contact);
        }
        for (RigidCollisionDetector.Contact candidate : eventCandidates) {
            RigidCollisionDetector.BodyPair pair = new RigidCollisionDetector.BodyPair(candidate.a(), candidate.b());
            if (!before.containsKey(pair)) {
                before.put(pair, traceDetector.contactAtCurrentState(candidate.a(), candidate.b()));
            }
        }
        advanceWithEndpoint(seconds, correction);
        RigidContactTrace.Context afterContext = contextAfter(seconds);
        String note = correction == null ? "prepared loads include temporary contact reactions" : "loads include start reactions and velocities include the endpoint correction";
        for (RigidCollisionDetector.Contact contactBefore : before.values()) {
            RigidCollisionDetector.Contact contactAfter = traceDetector.contactAtCurrentState(contactBefore.a(), contactBefore.b());
            double afterSeparation = contactAfter == null ? Double.NaN : contactAfter.separation();
            double tolerance = traceDetector.spatialTolerance(contactBefore.a(), contactBefore.b());
            RigidContactTrace.Reaction reaction = contactSolver.reactionFor(contactBefore);
            trace.record("INTEGRATION", afterContext, contactBefore, tolerance, RigidContactTrace.captureCurrentLoads(contactBefore.a()), RigidContactTrace.captureCurrentLoads(contactBefore.b()), RigidContactTrace.SolverStats.empty(), reaction.normal(), reaction.friction(), Double.NaN, null, null, contactBefore.separation(), afterSeparation, seconds, note);
        }
        diagnosticContext = afterContext;
        contactSolver.setDiagnosticContext(afterContext);
    }

    private void advanceWithEndpoint(double seconds, RigidContactSolver.EndpointCorrection correction) {
        physics.advancePrepared(seconds, false);
        // The frozen trajectory already used the start reaction for the whole interval.
        // Replacing its last half-kick leaves swept positions intact.
        if (correction != null) correction.apply(physics);
    }

    private RigidContactTrace.Context contextAfter(double seconds) {
        if (diagnosticContext == null) {
            return null;
        }
        return new RigidContactTrace.Context(diagnosticContext.tick(), diagnosticContext.subdivision(), diagnosticContext.simulationSeconds() + seconds, diagnosticContext.sampleContact());
    }

    /** Carries unresolved event time without advancing past a collision candidate. */
    public static final class EventLimitException extends IllegalStateException {
        private static final long serialVersionUID = 1L;
        /**
         * Stores the unadvanced portion of the interval when the event budget was exhausted.
         *
         * @serial remaining time in simulated seconds
         */
        private final double remainingSeconds;

        private EventLimitException(double remainingSeconds, String message) {
            super(message);
            this.remainingSeconds = remainingSeconds;
        }

        /**
         * Returns the interval duration that was not advanced.
         *
         * @return unadvanced portion of the caller-sized interval, in seconds
         */
        public double remainingSeconds() { return remainingSeconds; }
    }

}
