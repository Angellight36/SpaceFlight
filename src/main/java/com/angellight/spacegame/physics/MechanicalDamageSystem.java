package com.angellight.spacegame.physics;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Objects;

/** Converts resolved impulses and independent continuous loads into structural integrity changes. */
public final class MechanicalDamageSystem {
    private final PhysicsRegistry physics;

    public MechanicalDamageSystem(PhysicsRegistry physics) {
        this.physics = Objects.requireNonNull(physics, "physics");
    }

    /**
     * Evaluates one simulated interval. Impacts are consumed individually and in event order;
     * continuous load magnitudes are summed by source so opposing forces cannot cancel as a net
     * resultant. Damage changes integrity only and never applies physical momentum.
     */
    public List<StructuralFailure> applyInterval(double simulationStartSeconds, double elapsedSeconds, List<MechanicalImpact> impacts, List<StructuralLoad> loads) {
        if (!Double.isFinite(simulationStartSeconds) || simulationStartSeconds < 0 || !Double.isFinite(elapsedSeconds) || elapsedSeconds <= 0) {
            throw new IllegalArgumentException("Structural damage interval must have a finite nonnegative start and positive duration");
        }
        Objects.requireNonNull(impacts, "impacts");
        Objects.requireNonNull(loads, "loads");
        IdentityHashMap<PhysicalBody, LoadAccumulator> loadByBody = collectLoads(loads);
        IdentityHashMap<PhysicalBody, List<MechanicalImpact>> impactsByBody = collectImpacts(impacts, elapsedSeconds);
        List<StructuralFailure> failures = new ArrayList<>();
        for (PhysicalBody body : physics.bodies) {
            StructuralIntegrity integrity = body.getStructuralIntegrity();
            if (integrity == null) {
                continue;
            }
            LoadAccumulator load = loadByBody.get(body);
            double stress = load == null ? 0 : continuousStress(body, load, integrity.material());
            String source = load == null ? "unloaded" : load.source;
            List<MechanicalImpact> bodyImpacts = impactsByBody.get(body);
            double cursor = 0;
            if (bodyImpacts != null) {
                for (MechanicalImpact impact : bodyImpacts) {
                    double gap = impact.timeOffsetSeconds() - cursor;
                    StructuralIntegrity.DamageResult continuous = integrity.applyContinuousStress(stress, gap, source, simulationStartSeconds + impact.timeOffsetSeconds());
                    recordFailure(failures, body, integrity, continuous);
                    integrity.advanceAccumulationTime(gap);
                    PhysicalBody other = impact.a() == body ? impact.b() : impact.a();
                    StructuralIntegrity otherIntegrity = other.getStructuralIntegrity();
                    StructuralMaterial otherMaterial = otherIntegrity == null ? null : otherIntegrity.material();
                    ImpactStressEstimator.Estimate estimate = ImpactStressEstimator.estimate(integrity.material(), otherMaterial, impact.normalImpulseNewtonSeconds(), impact.tangentialImpulseNewtonSeconds());
                    StructuralIntegrity.DamageResult impactDamage = integrity.applyImpact(estimate, "impact with body #" + other.getID(), other.getID(), simulationStartSeconds + impact.timeOffsetSeconds());
                    recordFailure(failures, body, integrity, impactDamage);
                    cursor = impact.timeOffsetSeconds();
                }
            }
            double remainder = elapsedSeconds - cursor;
            StructuralIntegrity.DamageResult continuous = integrity.applyContinuousStress(stress, remainder, source, simulationStartSeconds + elapsedSeconds);
            recordFailure(failures, body, integrity, continuous);
            integrity.advanceAccumulationTime(remainder);
        }
        return List.copyOf(failures);
    }

    /** Converts non-cancelling force and moment magnitudes into an effective average stress. */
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

    private IdentityHashMap<PhysicalBody, LoadAccumulator> collectLoads(List<StructuralLoad> loads) {
        IdentityHashMap<PhysicalBody, LoadAccumulator> result = new IdentityHashMap<>();
        for (StructuralLoad load : loads) {
            if (load.body().getStructuralIntegrity() == null) {
                continue;
            }
            LoadAccumulator accumulator = result.get(load.body());
            if (accumulator == null) {
                accumulator = new LoadAccumulator();
                result.put(load.body(), accumulator);
            }
            accumulator.forceMagnitude += load.forceMagnitudeNewtons();
            accumulator.torqueMagnitude += load.torqueMagnitudeNewtonMeters();
            if (accumulator.source.equals("")) {
                accumulator.source = load.source();
            } else if (!accumulator.source.contains(load.source())) {
                accumulator.source += " + " + load.source();
            }
        }
        return result;
    }

    private IdentityHashMap<PhysicalBody, List<MechanicalImpact>> collectImpacts(List<MechanicalImpact> impacts, double elapsedSeconds) {
        IdentityHashMap<PhysicalBody, List<MechanicalImpact>> result = new IdentityHashMap<>();
        for (MechanicalImpact impact : impacts) {
            if (impact.timeOffsetSeconds() > elapsedSeconds) {
                throw new IllegalArgumentException("Impact time lies beyond its simulated interval");
            }
            addImpact(result, impact.a(), impact);
            addImpact(result, impact.b(), impact);
        }
        return result;
    }

    private static void addImpact(IdentityHashMap<PhysicalBody, List<MechanicalImpact>> impactsByBody, PhysicalBody body, MechanicalImpact impact) {
        if (body.getStructuralIntegrity() == null) {
            return;
        }
        List<MechanicalImpact> bodyImpacts = impactsByBody.get(body);
        if (bodyImpacts == null) {
            bodyImpacts = new ArrayList<>();
            impactsByBody.put(body, bodyImpacts);
        }
        bodyImpacts.add(impact);
    }

    private static double continuousStress(PhysicalBody body, LoadAccumulator load, StructuralMaterial material) {
        Collider collider = body.getCollider();
        double length = collider == null ? Math.sqrt(material.effectiveContactAreaSquareMeters()) : Math.max(collider.getRadius(), Math.sqrt(material.effectiveContactAreaSquareMeters()));
        return continuousStressPascals(load.forceMagnitude, load.torqueMagnitude, length, material.effectiveContactAreaSquareMeters());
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
        private String source = "";
    }
}
