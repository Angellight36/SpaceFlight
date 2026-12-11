package com.angellight.spacegame.physics;

// TODO [DAMAGE-REWORK] Review this code when reworking damage and collision results.

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Objects;
import java.util.TreeSet;

/** Converts resolved impulses and independent continuous loads into structural integrity changes. */
public final class MechanicalDamageSystem {
    private final PhysicsRegistry physics;

    /**
     * Binds structural damage evaluation to the registry that owns the affected bodies.
     *
     * @param physics authoritative body registry the operation reads or advances
     */
    public MechanicalDamageSystem(PhysicsRegistry physics) {
        this.physics = Objects.requireNonNull(physics, "physics");
    }

    /**
     * Evaluates each continuous-load segment and impact at its event time. Independent load
     * magnitudes are summed so opposing forces cannot cancel as a net resultant. Damage changes
     * integrity only and never applies physical momentum.
     *
     * @param simulationStartSeconds simulated time at the start of the interval, in seconds
     * @param elapsedSeconds positive finite duration in simulated seconds
     * @param impacts resolved impulses with time offsets measured from the start of this interval
     * @param loads independent load magnitudes and their active spans within the interval
     * @return immutable list of first-time structural failures detected during the interval
     * @throws IllegalArgumentException if the start or duration is invalid or an impact is beyond the end of the
     *     interval
     */
    public List<StructuralFailure> applyInterval(double simulationStartSeconds, double elapsedSeconds, List<MechanicalImpact> impacts, List<StructuralLoad> loads) {
        if (!Double.isFinite(simulationStartSeconds) || simulationStartSeconds < 0 || !Double.isFinite(elapsedSeconds) || elapsedSeconds <= 0) {
            throw new IllegalArgumentException("Structural damage interval must have a finite nonnegative start and positive duration");
        }
        Objects.requireNonNull(impacts, "impacts");
        Objects.requireNonNull(loads, "loads");
        IdentityHashMap<PhysicalBody, List<StructuralLoad>> loadsByBody = collectLoads(loads);
        List<StructuralFailure> failures = new ArrayList<>();
        TreeSet<Double> eventTimes = new TreeSet<>();
        eventTimes.add(0.0);
        eventTimes.add(elapsedSeconds);
        for (StructuralLoad load : loads) {
            if (load.startOffsetSeconds() <= elapsedSeconds) {
                eventTimes.add(load.startOffsetSeconds());
            }
            if (Double.isFinite(load.endOffsetSeconds()) && load.endOffsetSeconds() <= elapsedSeconds) {
                eventTimes.add(load.endOffsetSeconds());
            }
        }
        for (MechanicalImpact impact : impacts) {
            if (impact.timeOffsetSeconds() > elapsedSeconds) {
                throw new IllegalArgumentException("Impact time lies beyond its simulated interval");
            }
            eventTimes.add(impact.timeOffsetSeconds());
        }
        double cursor = 0;
        for (double eventTime : eventTimes) {
            if (eventTime > cursor) {
                applyContinuousSegment(simulationStartSeconds, cursor, eventTime, loadsByBody, failures, null, -1, -1, -1);
            }
            applyImpactsAtTime(simulationStartSeconds, eventTime, impacts, failures, null, -1, -1, -1);
            cursor = eventTime;
        }
        return List.copyOf(failures);
    }

    /**
     * Predicts the earliest constant-load failure within this solver segment without mutation; infinity means none.
     *
     * @param maximumSeconds positive finite duration of the proposed constant-load segment, in seconds
     * @param loads structural loads active in the proposed segment
     * @return earliest offset in seconds, or positive infinity if no body would fail
     * @throws IllegalArgumentException if the proposed duration is not positive and finite
     */
    public double earliestContinuousFailureSeconds(double maximumSeconds, List<StructuralLoad> loads) {
        if (!Double.isFinite(maximumSeconds) || maximumSeconds <= 0) {
            throw new IllegalArgumentException("Failure preview duration must be positive and finite");
        }
        Objects.requireNonNull(loads, "loads");
        IdentityHashMap<PhysicalBody, List<StructuralLoad>> loadsByBody = collectLoads(loads);
        double earliest = Double.POSITIVE_INFINITY;
        for (PhysicalBody body : physics.bodies) {
            StructuralIntegrity integrity = body.getStructuralIntegrity();
            if (integrity == null) {
                continue;
            }
            LoadAccumulator load = activeLoad(body, loadsByBody.get(body), 0, maximumSeconds);
            double stress = load == null ? 0 : continuousStress(body, load, integrity.material());
            double failureOffset = integrity.predictContinuousFailureOffsetSeconds(stress, maximumSeconds);
            earliest = Math.min(earliest, failureOffset);
        }
        return earliest;
    }

    /**
     * Applies continuous damage and history for one completed constant-load solver segment.
     *
     * @param simulationStartSeconds simulated time at the start of the interval, in seconds
     * @param elapsedSeconds positive finite duration of the completed segment, in seconds
     * @param loads independent load magnitudes and their active spans within the segment
     * @return immutable list of bodies that failed during the segment
     * @throws IllegalArgumentException if the start is negative or nonfinite, or the duration is not positive and
     *     finite
     */
    public List<StructuralFailure> applyContinuousLoads(double simulationStartSeconds, double elapsedSeconds, List<StructuralLoad> loads) {
        return applyContinuousLoads(simulationStartSeconds, elapsedSeconds, loads, null, -1, -1, -1);
    }

    /**
     * Applies one continuous interval and optionally records values from the same structural calculation.
     *
     * @param simulationStartSeconds simulated time at the start of the interval, in seconds
     * @param elapsedSeconds positive finite duration of the completed segment, in seconds
     * @param loads independent load magnitudes and their active spans within the segment
     * @param trace optional observer for exact structural calculation inputs and results
     * @param tick outer simulation update index used to associate adjacent trace rows
     * @param subdivision physics subdivision index within the outer update
     * @param segment internal solver segment index within the subdivision
     * @return immutable list of bodies that failed during the segment
     * @throws IllegalArgumentException if the start is negative or nonfinite, or the duration is not positive and
     *     finite
     */
    public List<StructuralFailure> applyContinuousLoads(double simulationStartSeconds, double elapsedSeconds, List<StructuralLoad> loads, StructuralDamageTrace trace, long tick, int subdivision, int segment) {
        if (!Double.isFinite(simulationStartSeconds) || simulationStartSeconds < 0 || !Double.isFinite(elapsedSeconds) || elapsedSeconds <= 0) {
            throw new IllegalArgumentException("Structural segment must have a finite nonnegative start and positive duration");
        }
        Objects.requireNonNull(loads, "loads");
        List<StructuralFailure> failures = new ArrayList<>();
        applyContinuousSegment(simulationStartSeconds, 0, elapsedSeconds, collectLoads(loads), failures, trace, tick, subdivision, segment);
        return List.copyOf(failures);
    }

    /**
     * Applies resolved impulses in timestamp order, evaluating coincident impacts against the same pre-impact strength.
     *
     * @param simulationStartSeconds simulated time at the start of the interval, in seconds
     * @param impacts resolved contact impulses with offsets from {@code simulationStartSeconds}
     * @return immutable list of first-time failures caused by the impact events
     * @throws IllegalArgumentException if the start or an impact offset is negative or nonfinite
     */
    public List<StructuralFailure> applyImpactBatch(double simulationStartSeconds, List<MechanicalImpact> impacts) {
        return applyImpactBatch(simulationStartSeconds, impacts, null, -1, -1, -1);
    }

    /**
     * Applies an event-time impact batch and optionally records values from the same damage calculation.
     *
     * @param simulationStartSeconds simulated time at the start of the interval, in seconds
     * @param impacts resolved contact impulses with offsets from {@code simulationStartSeconds}
     * @param trace optional observer for exact structural calculation inputs and results
     * @param tick outer simulation update index used to associate adjacent trace rows
     * @param subdivision physics subdivision index within the outer update
     * @param segment internal solver segment index within the subdivision
     * @return immutable list of first-time failures caused by the impact events
     * @throws IllegalArgumentException if the start or an impact offset is negative or nonfinite
     */
    public List<StructuralFailure> applyImpactBatch(double simulationStartSeconds, List<MechanicalImpact> impacts, StructuralDamageTrace trace, long tick, int subdivision, int segment) {
        if (!Double.isFinite(simulationStartSeconds) || simulationStartSeconds < 0) {
            throw new IllegalArgumentException("Structural impact start time must be finite and nonnegative");
        }
        Objects.requireNonNull(impacts, "impacts");
        List<StructuralFailure> failures = new ArrayList<>();
        TreeSet<Double> eventTimes = new TreeSet<>();
        for (MechanicalImpact impact : impacts) {
            if (!Double.isFinite(impact.timeOffsetSeconds()) || impact.timeOffsetSeconds() < 0) {
                throw new IllegalArgumentException("Impact time must be finite and nonnegative");
            }
            eventTimes.add(impact.timeOffsetSeconds());
        }
        for (double eventTime : eventTimes) {
            applyImpactsAtTime(simulationStartSeconds, eventTime, impacts, failures, trace, tick, subdivision, segment);
        }
        return List.copyOf(failures);
    }

    private void applyContinuousSegment(double simulationStartSeconds, double startOffsetSeconds, double endOffsetSeconds, IdentityHashMap<PhysicalBody, List<StructuralLoad>> loadsByBody, List<StructuralFailure> failures, StructuralDamageTrace trace, long tick, int subdivision, int segment) {
        double elapsedSeconds = endOffsetSeconds - startOffsetSeconds;
        for (PhysicalBody body : physics.bodies) {
            StructuralIntegrity integrity = body.getStructuralIntegrity();
            if (integrity == null) {
                continue;
            }
            LoadAccumulator load = activeLoad(body, loadsByBody.get(body), startOffsetSeconds, endOffsetSeconds);
            double length = load == null ? Double.NaN : characteristicLength(body, integrity.material());
            double area = integrity.material().effectiveContactAreaSquareMeters();
            double stress = load == null ? 0 : continuousStressPascals(load.forceMagnitude, load.torqueMagnitude, length, area);
            String source = load == null ? "unloaded" : load.source;
            boolean record = trace != null && trace.recordsBody(body.getID());
            StructuralIntegrity.DamageResult continuous;
            if (record) {
                List<StructuralLoad> activeLoads = activeLoads(loadsByBody.get(body), startOffsetSeconds, endOffsetSeconds);
                continuous = integrity.applyContinuousStressAndAdvance(stress, elapsedSeconds, source, simulationStartSeconds + endOffsetSeconds, new StructuralIntegrity.ContinuousTraceObserver() {
                    @Override
                    public void record(StructuralIntegrity.ContinuousTrace damage) {
                        trace.recordContinuous(tick, subdivision, segment, body, load == null ? 0 : load.forceMagnitude, load == null ? 0 : load.torqueMagnitude, length, area, activeLoads, damage);
                    }
                });
            } else {
                continuous = integrity.applyContinuousStress(stress, elapsedSeconds, source, simulationStartSeconds + endOffsetSeconds);
                integrity.advanceAccumulationTime(elapsedSeconds);
            }
            recordFailure(failures, body, integrity, continuous);
        }
    }

    /**
     * Converts non-cancelling force and moment magnitudes into an effective average stress.
     *
     * @param forceMagnitudeNewtons nonnegative magnitude of the applied force in newtons
     * @param torqueMagnitudeNewtonMeters nonnegative magnitude of torque about the center of mass, in N·m
     * @param characteristicLengthMeters positive length in meters used to convert torque into equivalent force
     * @param effectiveAreaSquareMeters positive effective load-bearing area in m²
     * @return sum of the force and equivalent force from torque, divided by the area, in pascals
     * @throws IllegalArgumentException if a magnitude is negative, a length or area is nonpositive, or an input or
     *     result is nonfinite
     */
    public static double continuousStressPascals(double forceMagnitudeNewtons, double torqueMagnitudeNewtonMeters, double characteristicLengthMeters, double effectiveAreaSquareMeters) {
        if (!Double.isFinite(forceMagnitudeNewtons) || forceMagnitudeNewtons < 0 || !Double.isFinite(torqueMagnitudeNewtonMeters) || torqueMagnitudeNewtonMeters < 0 || !Double.isFinite(characteristicLengthMeters) || characteristicLengthMeters <= 0 || !Double.isFinite(effectiveAreaSquareMeters) || effectiveAreaSquareMeters <= 0) {
            throw new IllegalArgumentException("Continuous structural load inputs must be finite and nonnegative, with positive length and area");
        }
        double forceEquivalent = forceMagnitudeNewtons + torqueMagnitudeNewtonMeters / characteristicLengthMeters;
        double stress = forceEquivalent / effectiveAreaSquareMeters;
        if (!Double.isFinite(stress)) {
            throw new IllegalArgumentException("Estimated continuous stress is outside the finite numeric range");
        }
        return stress;
    }

    private IdentityHashMap<PhysicalBody, List<StructuralLoad>> collectLoads(List<StructuralLoad> loads) {
        IdentityHashMap<PhysicalBody, List<StructuralLoad>> result = new IdentityHashMap<>();
        for (StructuralLoad load : loads) {
            if (load.body().getStructuralIntegrity() == null) {
                continue;
            }
            List<StructuralLoad> bodyLoads = result.get(load.body());
            if (bodyLoads == null) {
                bodyLoads = new ArrayList<>();
                result.put(load.body(), bodyLoads);
            }
            bodyLoads.add(load);
        }
        return result;
    }

    private static LoadAccumulator activeLoad(PhysicalBody body, List<StructuralLoad> loads, double startOffsetSeconds, double endOffsetSeconds) {
        if (loads == null) {
            return null;
        }
        List<Double> forceMagnitudes = new ArrayList<>();
        List<Double> torqueMagnitudes = new ArrayList<>();
        TreeSet<String> sources = new TreeSet<>();
        for (StructuralLoad load : loads) {
            if (load.startOffsetSeconds() <= startOffsetSeconds && load.endOffsetSeconds() >= endOffsetSeconds) {
                forceMagnitudes.add(load.forceMagnitudeNewtons());
                torqueMagnitudes.add(load.torqueMagnitudeNewtonMeters());
                sources.add(load.source());
            }
        }
        if (forceMagnitudes.isEmpty()) {
            return null;
        }
        Collections.sort(forceMagnitudes);
        Collections.sort(torqueMagnitudes);
        LoadAccumulator result = new LoadAccumulator();
        result.forceMagnitude = compensatedSum(forceMagnitudes);
        result.torqueMagnitude = compensatedSum(torqueMagnitudes);
        result.source = String.join(" + ", sources);
        return result;
    }

    private static double compensatedSum(List<Double> values) {
        double sum = 0;
        double correction = 0;
        for (double value : values) {
            double adjusted = value - correction;
            double next = sum + adjusted;
            correction = (next - sum) - adjusted;
            sum = next;
        }
        if (!Double.isFinite(sum)) {
            throw new IllegalArgumentException("Combined structural load is outside the finite numeric range");
        }
        return sum;
    }

    private void applyImpactsAtTime(double simulationStartSeconds, double eventTimeSeconds, List<MechanicalImpact> impacts, List<StructuralFailure> failures, StructuralDamageTrace trace, long tick, int subdivision, int segment) {
        IdentityHashMap<PhysicalBody, List<StructuralIntegrity.ImpactInput>> impactInputs = new IdentityHashMap<>();
        for (MechanicalImpact impact : impacts) {
            if (impact.timeOffsetSeconds() != eventTimeSeconds) {
                continue;
            }
            addImpactInput(simulationStartSeconds, eventTimeSeconds, impact, impact.a(), impact.b(), impactInputs);
            addImpactInput(simulationStartSeconds, eventTimeSeconds, impact, impact.b(), impact.a(), impactInputs);
        }
        for (PhysicalBody body : physics.bodies) {
            List<StructuralIntegrity.ImpactInput> bodyImpacts = impactInputs.get(body);
            if (bodyImpacts == null) {
                continue;
            }
            StructuralIntegrity integrity = body.getStructuralIntegrity();
            boolean record = trace != null && trace.recordsBody(body.getID());
            StructuralIntegrity.DamageResult result;
            if (record) {
                result = integrity.applyImpactBatch(bodyImpacts, new StructuralIntegrity.ImpactTraceObserver() {
                    @Override
                    public void record(StructuralIntegrity.ImpactTrace damage) {
                        trace.recordImpacts(tick, subdivision, segment, body, damage);
                    }
                });
            } else {
                result = integrity.applyImpactBatch(bodyImpacts);
            }
            recordFailure(failures, body, integrity, result);
        }
    }

    private static void addImpactInput(double simulationStartSeconds, double eventTimeSeconds, MechanicalImpact impact, PhysicalBody body, PhysicalBody other, IdentityHashMap<PhysicalBody, List<StructuralIntegrity.ImpactInput>> impactInputs) {
        StructuralIntegrity integrity = body.getStructuralIntegrity();
        if (integrity == null) {
            return;
        }
        StructuralIntegrity otherIntegrity = other.getStructuralIntegrity();
        StructuralMaterial otherMaterial = otherIntegrity == null ? null : otherIntegrity.material();
        ImpactStressEstimator.Estimate estimate = ImpactStressEstimator.estimate(integrity.material(), otherMaterial, impact.normalImpulseNewtonSeconds(), impact.tangentialImpulseNewtonSeconds());
        List<StructuralIntegrity.ImpactInput> bodyImpacts = impactInputs.get(body);
        if (bodyImpacts == null) {
            bodyImpacts = new ArrayList<>();
            impactInputs.put(body, bodyImpacts);
        }
        bodyImpacts.add(new StructuralIntegrity.ImpactInput(estimate, "impact with body #" + other.getID(), other.getID(), simulationStartSeconds + eventTimeSeconds));
    }

    private static double continuousStress(PhysicalBody body, LoadAccumulator load, StructuralMaterial material) {
        double length = characteristicLength(body, material);
        return continuousStressPascals(load.forceMagnitude, load.torqueMagnitude, length, material.effectiveContactAreaSquareMeters());
    }

    private static double characteristicLength(PhysicalBody body, StructuralMaterial material) {
        Collider collider = body.getCollider();
        return collider == null ? Math.sqrt(material.effectiveContactAreaSquareMeters()) : Math.max(collider.getRadius(), Math.sqrt(material.effectiveContactAreaSquareMeters()));
    }

    private static List<StructuralLoad> activeLoads(List<StructuralLoad> loads, double startOffsetSeconds, double endOffsetSeconds) {
        if (loads == null) return List.of();
        List<StructuralLoad> active = new ArrayList<>();
        for (StructuralLoad load : loads) {
            if (load.startOffsetSeconds() <= startOffsetSeconds && load.endOffsetSeconds() >= endOffsetSeconds) {
                active.add(load);
            }
        }
        return List.copyOf(active);
    }

    private static void recordFailure(List<StructuralFailure> failures, PhysicalBody body, StructuralIntegrity integrity, StructuralIntegrity.DamageResult result) {
        if (!result.newlyFailed()) {
            return;
        }
        failures.add(new StructuralFailure(body.getID(), integrity.failureOtherBodyId(), integrity.failureSource(), integrity.failureSimulationSeconds(), result.damageApplied(), result.catastrophic()));
    }

    private static final class LoadAccumulator {
        private double forceMagnitude;
        private double torqueMagnitude;
        private String source = "unloaded";
    }
}
