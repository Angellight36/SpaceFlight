package com.angellight.spacegame;

import java.util.IdentityHashMap;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.DoubleConsumer;
import com.angellight.spacegame.physics.CollisionSolver;
import com.angellight.spacegame.physics.GravitySolver;
import com.angellight.spacegame.physics.MaterialFailure;
import com.angellight.spacegame.physics.MechanicalDamageSystem;
import com.angellight.spacegame.physics.RigidCollisionAdvancer;
import com.angellight.spacegame.physics.RigidContactTrace;
import com.angellight.spacegame.physics.StructuralFailure;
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
    private long updateSequence;
    private RigidCollisionAdvancer.AdvanceResult rigidAdvanceResult = new RigidCollisionAdvancer.AdvanceResult(0, RigidCollisionAdvancer.LimitReason.NONE, 0);

    /** Adopts state without initialization, registration, placement or clock changes. */
    public GameSimulation(GameState state) {
        this.state = Objects.requireNonNull(state, "state");
        gravity = new GravitySolver(state.physics);
        rigidCollisions = new RigidCollisionAdvancer(state.physics);
        mechanicalDamage = new MechanicalDamageSystem(state.physics);
    }

    /** Returns the authoritative state advanced by this simulation. */
    public GameState getState() { return state; }

    /** Returns material failures; the active rigid-impact path does not estimate structural failure. */
    public List<MaterialFailure> drainMaterialFailures() { return List.of(); }

    /** Enables read-only rigid-contact snapshots for inspection and network publication. */
    public void enableCollisionDiagnostics() {
        collisionDiagnosticsEnabled = true;
    }

    /** Enables opt-in contact tracing; the caller owns and must close the trace. */
    public void enableRigidContactTrace(RigidContactTrace trace) {
        rigidCollisions.setDiagnosticTrace(Objects.requireNonNull(trace, "trace"));
    }

    /** Stops writing observations while leaving ownership of the trace with its caller. */
    public void disableRigidContactTrace() {
        rigidCollisions.setDiagnosticTrace(null);
    }

    /** Reads active rigid contacts and solved support forces without invoking the compliant solver. */
    public Map<Long, CollisionSnapshot> collisionDiagnostics() { return collisionDiagnosticsEnabled ? rigidCollisions.captureDiagnostics() : Map.of(); }

    /** Returns legacy-shaped work counters populated from active rigid collision processing. */
    public CollisionSolver.Work collisionWork() {
        RigidCollisionAdvancer.Work work = rigidCollisions.work();
        return new CollisionSolver.Work(work.trajectoryChecks(), work.impactEvents(), 0, work.integrationSegments(), 0, 0, work.searchLimitHits(), work.constraintIterations(), work.frictionIterations(), 0, 0, 0, 0, 0);
    }

    /** Returns impact-search completion for the latest fully completed advance call. */
    public RigidCollisionAdvancer.AdvanceResult rigidCollisionAdvance() { return rigidAdvanceResult; }

    /** Returns active rigid solver searches, constraints, corrections and failures for the latest advance call. */
    public RigidCollisionAdvancer.Work rigidCollisionWork() { return rigidCollisions.work(); }

    /** Returns immutable structural impacts resolved during the latest caller-sized advance. */
    public List<ResolvedStructuralImpact> resolvedStructuralImpacts() { return List.copyOf(resolvedStructuralImpacts); }

    /** Advances one caller-sized physics interval; missing player intents mean no thrust. */
    public void step(double seconds, Map<Long, SpaceShipIntent> playerIntents) {
        advance(seconds, 1, playerIntents);
    }

    /** Advances an explicit duration using the caller's subdivision. */
    public void advance(double seconds, int physicsSteps, Map<Long, SpaceShipIntent> playerIntents) {
        advance(seconds, physicsSteps, playerIntents, null);
    }

    /**
     * Optional read-only observer samples prepared forces once, before the final
     * interval integrates velocities. Its argument is that preparation's simulation
     * time. This is an observation boundary, not mandatory snapshot generation.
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
        double uncheckedCollisionSeconds = 0;
        RigidCollisionAdvancer.LimitReason limitReason = RigidCollisionAdvancer.LimitReason.NONE;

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
            RigidCollisionAdvancer.AdvanceResult intervalResult = rigidCollisions.advance(dt, new StructuralBoundaryHandler(intervalStart));
            for (SpaceShip ship : state.spacecraft) {
                ship.clearPreparedPropulsionTracking();
            }
            impactsApplied += intervalResult.impactsApplied();
            uncheckedCollisionSeconds += intervalResult.uncheckedCollisionSeconds();
            if (intervalResult.limitReason() != RigidCollisionAdvancer.LimitReason.NONE) {
                if (limitReason == RigidCollisionAdvancer.LimitReason.NONE) {
                    limitReason = intervalResult.limitReason();
                } else if (limitReason != intervalResult.limitReason()) {
                    limitReason = RigidCollisionAdvancer.LimitReason.MULTIPLE;
                }
            }
            state.completePhysicsStep(step == physicsSteps - 1 ? end : start + (step + 1) * dt);
        }
        rigidAdvanceResult = new RigidCollisionAdvancer.AdvanceResult(impactsApplied, limitReason, uncheckedCollisionSeconds);
    }

    private final class StructuralBoundaryHandler implements RigidCollisionAdvancer.StructuralEventHandler {
        private final double simulationStartSeconds;

        private StructuralBoundaryHandler(double simulationStartSeconds) {
            this.simulationStartSeconds = simulationStartSeconds;
        }

        @Override
        public double limitSegmentSeconds(double elapsedOffsetSeconds, double proposedSeconds, List<StructuralLoad> contactLoads) {
            List<StructuralLoad> loads = activeStructuralLoads(contactLoads);
            double failureOffset = mechanicalDamage.earliestContinuousFailureSeconds(proposedSeconds, loads);
            return failureOffset < proposedSeconds ? failureOffset : proposedSeconds;
        }

        @Override
        public void completeEvent(double startOffsetSeconds, double endOffsetSeconds, List<StructuralLoad> contactLoads, List<com.angellight.spacegame.physics.MechanicalImpact> impacts) {
            List<StructuralLoad> loads = activeStructuralLoads(contactLoads);
            List<StructuralFailure> failures = new ArrayList<>();
            double elapsedSeconds = endOffsetSeconds - startOffsetSeconds;
            if (elapsedSeconds > 0) {
                failures.addAll(mechanicalDamage.applyContinuousLoads(simulationStartSeconds + startOffsetSeconds, elapsedSeconds, loads));
            }
            for (com.angellight.spacegame.physics.MechanicalImpact impact : impacts) {
                resolvedStructuralImpacts.add(new ResolvedStructuralImpact(impact.a().getID(), impact.b().getID(), impact.normalImpulseNewtonSeconds(), impact.tangentialImpulseNewtonSeconds(), impact.normalSpeedBeforeMetersPerSecond(), impact.tangentialSpeedBeforeMetersPerSecond(), impact.normalSpeedAfterMetersPerSecond(), impact.normalEffectiveMassKilograms(), simulationStartSeconds + impact.timeOffsetSeconds()));
            }
            if (!impacts.isEmpty()) {
                failures.addAll(mechanicalDamage.applyImpactBatch(simulationStartSeconds, impacts));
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

    /** One read-only record of a resolved structural impact consumed by the damage system. */
    public record ResolvedStructuralImpact(long firstBodyId, long secondBodyId, double normalImpulseNewtonSeconds, double tangentialImpulseNewtonSeconds, double normalSpeedBeforeMetersPerSecond, double tangentialSpeedBeforeMetersPerSecond, double normalSpeedAfterMetersPerSecond, double normalEffectiveMassKilograms, double simulationSeconds) {
        public ResolvedStructuralImpact {
            if (firstBodyId < 0 || secondBodyId < 0 || firstBodyId == secondBodyId || !Double.isFinite(normalImpulseNewtonSeconds) || normalImpulseNewtonSeconds < 0 || !Double.isFinite(tangentialImpulseNewtonSeconds) || tangentialImpulseNewtonSeconds < 0 || !Double.isFinite(normalSpeedBeforeMetersPerSecond) || !Double.isFinite(tangentialSpeedBeforeMetersPerSecond) || !Double.isFinite(normalSpeedAfterMetersPerSecond) || !Double.isFinite(normalEffectiveMassKilograms) || normalEffectiveMassKilograms <= 0 || !Double.isFinite(simulationSeconds) || simulationSeconds < 0) {
                throw new IllegalArgumentException("Resolved structural impact details must be finite and valid");
            }
        }
    }
}
