package com.angellight.spacegame;

// TODO [DAMAGE-REWORK] Review this code when reworking damage and collision results.

import java.util.IdentityHashMap;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.DoubleConsumer;
import com.angellight.spacegame.physics.GravitySolver;
import com.angellight.spacegame.physics.MechanicalDamageSystem;
import com.angellight.spacegame.physics.RigidCollisionAdvancer;
import com.angellight.spacegame.physics.RigidContactTrace;
import com.angellight.spacegame.physics.StructuralFailure;
import com.angellight.spacegame.physics.StructuralDamageTrace;
import com.angellight.spacegame.physics.StructuralLoad;
import com.angellight.spacegame.ship.SpaceShip;
import com.angellight.spacegame.ship.SpaceShipIntent;
import com.angellight.spacegame.snapshot.CollisionSnapshot;

/** Executes ordered physics against existing authoritative state, independently of input devices, snapshots, rendering and engine scheduling. */
public final class GameSimulation {
    private final GameState state;
    private final GravitySolver gravity;
    private final RigidCollisionAdvancer rigidCollisions;
    private final MechanicalDamageSystem mechanicalDamage;
    private final List<ResolvedStructuralImpact> resolvedStructuralImpacts = new ArrayList<>();
    private boolean collisionDiagnosticsEnabled;
    private StructuralDamageTrace structuralDamageTrace;
    private long updateSequence;
    private RigidCollisionAdvancer.AdvanceResult rigidAdvanceResult = new RigidCollisionAdvancer.AdvanceResult(0);

    /**
     * Adopts state without initialization, registration, placement or clock changes.
     *
     * @param state authoritative game state used by the simulation
     */
    public GameSimulation(GameState state) {
        this.state = Objects.requireNonNull(state, "state");
        gravity = new GravitySolver(state.physics);
        rigidCollisions = new RigidCollisionAdvancer(state.physics);
        mechanicalDamage = new MechanicalDamageSystem(state.physics);
    }

    /** {@return the authoritative state advanced by this simulation} */
    public GameState getState() { return state; }

    /** Enables read-only rigid-contact snapshots for inspection and network publication. */
    public void enableCollisionDiagnostics() {
        collisionDiagnosticsEnabled = true;
    }

    /**
     * Enables opt-in contact tracing; the caller owns and must close the trace.
     *
     * @param trace caller-owned CSV trace writer that remains open while tracing
     */
    public void enableRigidContactTrace(RigidContactTrace trace) {
        rigidCollisions.setDiagnosticTrace(Objects.requireNonNull(trace, "trace"));
    }

    /** Stops writing observations while leaving ownership of the trace with its caller. */
    public void disableRigidContactTrace() {
        rigidCollisions.setDiagnosticTrace(null);
    }

    /** Enables optional structural observations at each internal damage calculation boundary. */
    public void setStructuralDamageTrace(StructuralDamageTrace trace) {
        structuralDamageTrace = trace;
    }

    /**
     * Reads active rigid contacts and solved support forces without advancing the simulation.
     *
     * @return contact and reaction snapshots keyed by physical-body ID, or an empty map when diagnostics are
     *     disabled
     */
    public Map<Long, CollisionSnapshot> collisionDiagnostics() { return collisionDiagnosticsEnabled ? rigidCollisions.captureDiagnostics() : Map.of(); }

    /** {@return impact-search completion for the latest fully completed advance call} */
    public RigidCollisionAdvancer.AdvanceResult rigidCollisionAdvance() { return rigidAdvanceResult; }

    /** {@return active rigid solver searches, constraints, corrections and failures for the latest advance call} */
    public RigidCollisionAdvancer.Work rigidCollisionWork() { return rigidCollisions.work(); }

    /** {@return immutable structural impacts resolved during the latest caller-sized advance} */
    public List<ResolvedStructuralImpact> resolvedStructuralImpacts() { return List.copyOf(resolvedStructuralImpacts); }

    /**
     * Advances one caller-sized physics interval; missing player intents mean no thrust.
     *
     * @param seconds positive finite length of the update in simulated seconds
     * @param playerIntents control commands keyed by state-local player control key, with absent entries treated
     *     as idle input
     * @throws IllegalArgumentException if time cannot form a representable interval or an intent names an
     *     unregistered player
     */
    public void step(double seconds, Map<Long, SpaceShipIntent> playerIntents) {
        advance(seconds, 1, playerIntents);
    }

    /**
     * Advances an explicit duration using the caller's subdivision.
     *
     * @param seconds positive finite length of the update in simulated seconds
     * @param physicsSteps positive number of physics subdivisions for this interval
     * @param playerIntents control commands keyed by state-local player control key, with absent entries treated
     *     as idle input
     * @throws IllegalArgumentException if time or subdivisions cannot form a representable interval, or an intent
     *     names an unregistered player
     */
    public void advance(double seconds, int physicsSteps, Map<Long, SpaceShipIntent> playerIntents) {
        advance(seconds, physicsSteps, playerIntents, null);
    }

    /**
     * Optional read-only observer samples prepared forces once, before the final
     * interval integrates velocities. Its argument is that preparation's simulation
     * time. This is an observation boundary, not mandatory snapshot generation.
     *
     * @param seconds positive finite length of the update in simulated seconds
     * @param physicsSteps positive number of physics subdivisions for this interval
     * @param playerIntents control commands keyed by state-local player control key, with absent entries treated
     *     as idle input
     * @param finalPreparedObserver optional callback receiving the simulated time of the final force preparation
     *     before velocity integration
     * @throws IllegalArgumentException if time or subdivisions cannot form a representable interval, or an intent
     *     names an unregistered player
     */
    public void advance(double seconds, int physicsSteps, Map<Long, SpaceShipIntent> playerIntents, DoubleConsumer finalPreparedObserver) {
        if (!Double.isFinite(seconds) || seconds <= 0 || physicsSteps < 1) {
            throw new IllegalArgumentException("Duration must be positive and finite, with at least one physics step");
        }
        double dt = seconds / physicsSteps;
        double start = state.getSimulationSeconds();
        double end = start + seconds;
        if (dt <= 0 || !Double.isFinite(end) || end <= start) {
            throw new IllegalArgumentException("Physics interval or resulting clock is not representable");
        }
        Map<Long, SpaceShipIntent> commands = Map.copyOf(Objects.requireNonNull(playerIntents, "playerIntents"));
        resolvedStructuralImpacts.clear();
        IdentityHashMap<SpaceShip, SpaceShipIntent> intents = new IdentityHashMap<>();
        for (var command : commands.entrySet()) intents.put(state.getPlayer(command.getKey()).spacecraft(), command.getValue());
        rigidCollisions.beginWorkWindow();
        long tick = updateSequence++;
        int impactsApplied = 0;

        // Prepare all spacecraft, then the hierarchy and pairwise gravity.
        for (int step = 0; step < physicsSteps; step++) {
            for (SpaceShip ship : state.spacecraft) {
                ship.updateForces(intents.getOrDefault(ship, SpaceShipIntent.NONE));
            }
            state.universe.updateForces();
            gravity.updateForces();
            rigidCollisions.beginDiagnosticStep(tick, step, physicsSteps, start + step * dt);
            if (step == physicsSteps - 1 && finalPreparedObserver != null) {
                finalPreparedObserver.accept(start + step * dt);
            }
            double intervalStart = start + step * dt;
            RigidCollisionAdvancer.AdvanceResult intervalResult = rigidCollisions.advance(dt, new StructuralBoundaryHandler(intervalStart, tick, step));
            for (SpaceShip ship : state.spacecraft) {
                ship.clearPreparedPropulsionTracking();
            }
            impactsApplied += intervalResult.impactsApplied();
            state.completePhysicsStep(step == physicsSteps - 1 ? end : start + (step + 1) * dt);
        }
        rigidAdvanceResult = new RigidCollisionAdvancer.AdvanceResult(impactsApplied);
    }

    private final class StructuralBoundaryHandler implements RigidCollisionAdvancer.StructuralEventHandler {
        private final double simulationStartSeconds;
        private final long tick;
        private final int subdivision;
        private int segment;

        private StructuralBoundaryHandler(double simulationStartSeconds, long tick, int subdivision) {
            this.simulationStartSeconds = simulationStartSeconds;
            this.tick = tick;
            this.subdivision = subdivision;
        }

        @Override
        public double limitSegmentSeconds(double elapsedOffsetSeconds, double proposedSeconds, List<StructuralLoad> contactLoads) {
            List<StructuralLoad> loads = activeStructuralLoads(contactLoads);
            double failureOffset = mechanicalDamage.earliestContinuousFailureSeconds(proposedSeconds, loads);
            return failureOffset < proposedSeconds ? failureOffset : proposedSeconds;
        }

        @Override
        public void completeEvent(double startOffsetSeconds, double endOffsetSeconds, List<StructuralLoad> contactLoads, List<com.angellight.spacegame.physics.MechanicalImpact> impacts) {
            int eventSegment = segment++;
            List<StructuralLoad> loads = activeStructuralLoads(contactLoads);
            List<StructuralFailure> failures = new ArrayList<>();
            double elapsedSeconds = endOffsetSeconds - startOffsetSeconds;
            if (elapsedSeconds > 0) {
                failures.addAll(mechanicalDamage.applyContinuousLoads(simulationStartSeconds + startOffsetSeconds, elapsedSeconds, loads, structuralDamageTrace, tick, subdivision, eventSegment));
            }
            for (com.angellight.spacegame.physics.MechanicalImpact impact : impacts) {
                resolvedStructuralImpacts.add(new ResolvedStructuralImpact(impact.a().getID(), impact.b().getID(), impact.normalImpulseNewtonSeconds(), impact.tangentialImpulseNewtonSeconds(), impact.normalSpeedBeforeMetersPerSecond(), impact.tangentialSpeedBeforeMetersPerSecond(), impact.normalSpeedAfterMetersPerSecond(), impact.normalEffectiveMassKilograms(), simulationStartSeconds + impact.timeOffsetSeconds()));
            }
            if (!impacts.isEmpty()) {
                failures.addAll(mechanicalDamage.applyImpactBatch(simulationStartSeconds, impacts, structuralDamageTrace, tick, subdivision, eventSegment));
            }
            state.applyStructuralFailures(failures);
            if (elapsedSeconds > 0) {
                state.advanceProjectiles(elapsedSeconds);
            }
        }

        private List<StructuralLoad> activeStructuralLoads(List<StructuralLoad> contactLoads) {
            List<StructuralLoad> loads = new ArrayList<>(contactLoads);
            for (SpaceShip ship : state.spacecraft) {
                StructuralLoad propulsion = ship.getPreparedStructuralLoad();
                if (propulsion != null) {
                    loads.add(propulsion);
                }
            }
            return loads;
        }
    }

    /**
     * One read-only record of a resolved structural impact consumed by the damage system.
     *
     * @param firstBodyId persistent physical-body ID of the first participant
     * @param secondBodyId persistent physical-body ID of the second participant
     * @param normalImpulseNewtonSeconds nonnegative magnitude of the impulse along the contact normal, in N·s
     * @param tangentialImpulseNewtonSeconds nonnegative magnitude of the friction impulse along the contact
     *     tangent, in N·s
     * @param normalSpeedBeforeMetersPerSecond signed pre-impact relative speed along the contact normal in m/s,
     *     negative when closing
     * @param tangentialSpeedBeforeMetersPerSecond signed pre-impact relative speed along the contact tangent, in
     *     m/s
     * @param normalSpeedAfterMetersPerSecond signed post-impact relative speed along the contact normal in m/s,
     *     positive when separating
     * @param normalEffectiveMassKilograms effective contact mass along the normal in kg, including rotational
     *     inertia
     * @param simulationSeconds absolute simulated time of the resolved collision, in seconds
     */
    public record ResolvedStructuralImpact(long firstBodyId, long secondBodyId, double normalImpulseNewtonSeconds, double tangentialImpulseNewtonSeconds, double normalSpeedBeforeMetersPerSecond, double tangentialSpeedBeforeMetersPerSecond, double normalSpeedAfterMetersPerSecond, double normalEffectiveMassKilograms, double simulationSeconds) {
        /**
         * Captures the identities and measured kinematics of one solver impact for diagnostics.
         *
         * @param firstBodyId persistent physical-body ID of the first participant
         * @param secondBodyId persistent physical-body ID of the second participant
         * @param normalImpulseNewtonSeconds nonnegative magnitude of the impulse along the contact normal, in N·s
         * @param tangentialImpulseNewtonSeconds nonnegative magnitude of the friction impulse along the contact
         *     tangent, in N·s
         * @param normalSpeedBeforeMetersPerSecond signed pre-impact relative speed along the contact normal in
         *     m/s, negative when closing
         * @param tangentialSpeedBeforeMetersPerSecond signed pre-impact relative speed along the contact tangent,
         *     in m/s
         * @param normalSpeedAfterMetersPerSecond signed post-impact relative speed along the contact normal in
         *     m/s, positive when separating
         * @param normalEffectiveMassKilograms effective contact mass along the normal in kg, including rotational
         *     inertia
         * @param simulationSeconds absolute simulated time of the resolved collision, in seconds
         */
        public ResolvedStructuralImpact {
            if (firstBodyId < 0 || secondBodyId < 0 || firstBodyId == secondBodyId || !Double.isFinite(normalImpulseNewtonSeconds) || normalImpulseNewtonSeconds < 0 || !Double.isFinite(tangentialImpulseNewtonSeconds) || tangentialImpulseNewtonSeconds < 0 || !Double.isFinite(normalSpeedBeforeMetersPerSecond) || !Double.isFinite(tangentialSpeedBeforeMetersPerSecond) || !Double.isFinite(normalSpeedAfterMetersPerSecond) || !Double.isFinite(normalEffectiveMassKilograms) || normalEffectiveMassKilograms <= 0 || !Double.isFinite(simulationSeconds) || simulationSeconds < 0) {
                throw new IllegalArgumentException("Resolved structural impact details must be finite and valid");
            }
        }
    }
}
