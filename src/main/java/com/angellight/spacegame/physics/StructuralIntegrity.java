package com.angellight.spacegame.physics;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

import com.angellight.spacegame.serialization.DataNode;
import com.angellight.spacegame.serialization.SerializationBuffer;

/**
 * Raw integrity and fixed-size simulated-time stress history for one structural component.
 * The FIFO divides its exposure window into 100 time buckets, so a contribution expires within
 * one bucket duration (one percent of the configured window). Capacity consumption removes the
 * newest retained exposure first; each bucket remains an aggregate rather than an event log.
 */
public final class StructuralIntegrity {
    private static final int STRESS_BUCKET_COUNT = 100;

    private final StructuralMaterial material;
    private final double maxIntegrity;
    private final double[] stressBuckets = new double[STRESS_BUCKET_COUNT];
    private final double[] stressBucketCorrections = new double[STRESS_BUCKET_COUNT];
    private double integrity;
    private double accumulatedStressPascals;
    private double bucketElapsedSeconds;
    private int currentBucket;
    private double previousContinuousStressPascals;
    private double continuousExcursionBaselinePascals;
    private boolean continuousExcursionQualified;
    private double recentDamage;
    private String recentDamageSource = "none";
    private double recentDamageSimulationSeconds = -1;
    private long recentDamageOtherBodyId = -1;
    private double estimatedImpactForceNewtons;
    private double estimatedImpactStressPascals;
    private double lastImpactSimulationSeconds = -1;
    private String lastImpactSource = "none";
    private long lastImpactOtherBodyId = -1;
    private boolean failed;
    private boolean catastrophicFailure;
    private String failureSource = "none";
    private long failureOtherBodyId = -1;
    private double failureSimulationSeconds = -1;

    public StructuralIntegrity(StructuralMaterial material, double maxIntegrity) {
        this(material, maxIntegrity, maxIntegrity);
    }

    private StructuralIntegrity(StructuralMaterial material, double maxIntegrity, double integrity) {
        this.material = Objects.requireNonNull(material, "material");
        if (!Double.isFinite(maxIntegrity) || maxIntegrity <= 0 || !Double.isFinite(integrity) || integrity < 0 || integrity > maxIntegrity) {
            throw new IllegalArgumentException("Integrity and maximum integrity must be finite, with 0 <= integrity <= maximum");
        }
        this.maxIntegrity = maxIntegrity;
        this.integrity = integrity;
        if (material.stressAccumulationWindowSeconds() / STRESS_BUCKET_COUNT == 0) {
            throw new IllegalArgumentException("Stress accumulation window is too small for its fixed bucket count");
        }
    }

    public StructuralMaterial material() { return material; }
    public double integrity() { return integrity; }
    public double maxIntegrity() { return maxIntegrity; }
    public double normalizedIntegrity() { return integrity / maxIntegrity; }
    public double accumulatedStressPascals() { return accumulatedStressPascals; }
    public double stressCapacityPascals() { return material.accumulatedStressCapacityPascals(); }
    public double previousContinuousStressPascals() { return previousContinuousStressPascals; }
    public double recentDamage() { return recentDamage; }
    public String recentDamageSource() { return recentDamageSource; }
    public double recentDamageSimulationSeconds() { return recentDamageSimulationSeconds; }
    public long recentDamageOtherBodyId() { return recentDamageOtherBodyId; }
    public double estimatedImpactForceNewtons() { return estimatedImpactForceNewtons; }
    public double estimatedImpactStressPascals() { return estimatedImpactStressPascals; }
    public double lastImpactSimulationSeconds() { return lastImpactSimulationSeconds; }
    public String lastImpactSource() { return lastImpactSource; }
    public long lastImpactOtherBodyId() { return lastImpactOtherBodyId; }
    public boolean failed() { return failed; }
    public boolean catastrophicFailure() { return catastrophicFailure; }
    public String failureSource() { return failureSource; }
    public long failureOtherBodyId() { return failureOtherBodyId; }
    public double failureSimulationSeconds() { return failureSimulationSeconds; }

    /** Returns the remaining-strength multiplier defined by quadratic integrity weakening. */
    public double strengthMultiplier() {
        double integrityRatio = integrity / maxIntegrity;
        return integrityRatio * (2.0 - integrityRatio);
    }

    public double effectiveYieldStrengthPascals() { return material.yieldStrengthPascals() * strengthMultiplier(); }
    public double effectiveUltimateStrengthPascals() { return material.ultimateStrengthPascals() * strengthMultiplier(); }

    /**
     * Applies one resolved impact. Qualifying impact stress is added once to the FIFO history;
     * instantaneous and accumulated damage are calculated against the same pre-impact strength.
     */
    public DamageResult applyImpact(ImpactStressEstimator.Estimate estimate, String source, long otherBodyId, double simulationSeconds) {
        return applyImpactBatch(List.of(new ImpactInput(estimate, source, otherBodyId, simulationSeconds)));
    }

    /** Evaluates coincident impacts against one pre-batch strength state, then applies damage once. */
    public DamageResult applyImpactBatch(List<ImpactInput> impacts) {
        Objects.requireNonNull(impacts, "impacts");
        if (impacts.isEmpty()) {
            return DamageResult.NONE;
        }
        double batchTime = impacts.get(0).simulationSeconds();
        double preBatchYield = effectiveYieldStrengthPascals();
        double preBatchUltimate = effectiveUltimateStrengthPascals();
        List<Double> exposureContributions = new ArrayList<>();
        List<Double> damageContributions = new ArrayList<>();
        boolean catastrophic = false;
        ImpactInput diagnosticImpact = null;
        ImpactInput failureImpact = null;
        double diagnosticForce = 0;
        double diagnosticStress = 0;
        double failureStress = -1;
        for (ImpactInput impact : impacts) {
            validateImpactInput(impact);
            if (impact.simulationSeconds() != batchTime) {
                throw new IllegalArgumentException("A simultaneous impact batch must share one event time");
            }
            double stress = impact.estimate().stressPascals();
            double force = Math.hypot(impact.estimate().normalForceNewtons(), impact.estimate().tangentialForceNewtons());
            if (!Double.isFinite(force)) {
                throw new IllegalArgumentException("Estimated impact force is outside the finite numeric range");
            }
            if (diagnosticImpact == null || moreRecentDiagnosticImpact(impact, stress, diagnosticImpact, diagnosticStress)) {
                diagnosticImpact = impact;
                diagnosticForce = force;
                diagnosticStress = stress;
            }
            if (stress >= material.minStressToCountTowardsAccumulation()) {
                exposureContributions.add(stress);
            }
            double instantaneousDamage = Math.max(0, stress - preBatchYield) / material.instantaneousDamageResistance();
            if (!Double.isFinite(instantaneousDamage)) {
                throw new IllegalArgumentException("Derived impact damage is outside the finite numeric range");
            }
            damageContributions.add(instantaneousDamage);
            if (stress >= preBatchUltimate) {
                catastrophic = true;
            }
            if (failureImpact == null || moreSevereFailureImpact(impact, stress, failureImpact, failureStress)) {
                failureImpact = impact;
                failureStress = stress;
            }
        }
        Collections.sort(exposureContributions);
        Collections.sort(damageContributions);
        double exposureAddition = compensatedSum(exposureContributions);
        double instantaneousDamage = compensatedSum(damageContributions);
        double candidateExposure = sumStressBuckets() + exposureAddition;
        if (!Double.isFinite(candidateExposure)) {
            throw new IllegalArgumentException("Accumulated structural stress is outside the finite numeric range");
        }
        double fatigueDamage = Math.max(0, candidateExposure - material.accumulatedStressCapacityPascals()) / material.accumulatedStressDamageResistance();
        double totalDamage = instantaneousDamage + fatigueDamage;
        if (!Double.isFinite(fatigueDamage) || !Double.isFinite(totalDamage)) {
            throw new IllegalArgumentException("Derived impact damage is outside the finite numeric range");
        }
        if (failed) {
            estimatedImpactForceNewtons = diagnosticForce;
            estimatedImpactStressPascals = diagnosticStress;
            lastImpactSimulationSeconds = diagnosticImpact.simulationSeconds();
            lastImpactSource = diagnosticImpact.source();
            lastImpactOtherBodyId = diagnosticImpact.otherBodyId();
            return DamageResult.NONE;
        }
        if (exposureAddition > 0) {
            addAccumulatedStress(exposureAddition);
        }
        consumeAccumulatedExcess();
        estimatedImpactForceNewtons = diagnosticForce;
        estimatedImpactStressPascals = diagnosticStress;
        lastImpactSimulationSeconds = diagnosticImpact.simulationSeconds();
        lastImpactSource = diagnosticImpact.source();
        lastImpactOtherBodyId = diagnosticImpact.otherBodyId();
        long otherBodyId = failureImpact.otherBodyId();
        return applyDamage(totalDamage, failureImpact.source(), otherBodyId, batchTime, catastrophic);
    }

    private static void validateImpactInput(ImpactInput impact) {
        Objects.requireNonNull(impact, "impact");
        ImpactStressEstimator.Estimate estimate = Objects.requireNonNull(impact.estimate(), "estimate");
        Objects.requireNonNull(impact.source(), "source");
        if (impact.otherBodyId() < -1 || !Double.isFinite(impact.simulationSeconds()) || impact.simulationSeconds() < 0 || !Double.isFinite(estimate.durationSeconds()) || estimate.durationSeconds() <= 0 || !Double.isFinite(estimate.effectiveContactAreaSquareMeters()) || estimate.effectiveContactAreaSquareMeters() <= 0 || !Double.isFinite(estimate.normalForceNewtons()) || estimate.normalForceNewtons() < 0 || !Double.isFinite(estimate.tangentialForceNewtons()) || estimate.tangentialForceNewtons() < 0 || !Double.isFinite(estimate.stressPascals()) || estimate.stressPascals() < 0) {
            throw new IllegalArgumentException("Impact estimate and event values must be finite and valid");
        }
    }

    private static boolean moreRecentDiagnosticImpact(ImpactInput candidate, double candidateStress, ImpactInput current, double currentStress) {
        if (candidate.simulationSeconds() != current.simulationSeconds()) {
            return candidate.simulationSeconds() > current.simulationSeconds();
        }
        if (candidateStress != currentStress) {
            return candidateStress > currentStress;
        }
        if (candidate.otherBodyId() != current.otherBodyId()) {
            return candidate.otherBodyId() < current.otherBodyId();
        }
        return candidate.source().compareTo(current.source()) < 0;
    }

    private static boolean moreSevereFailureImpact(ImpactInput candidate, double candidateStress, ImpactInput current, double currentStress) {
        if (candidateStress != currentStress) {
            return candidateStress > currentStress;
        }
        if (candidate.otherBodyId() != current.otherBodyId()) {
            return candidate.otherBodyId() < current.otherBodyId();
        }
        return candidate.source().compareTo(current.source()) < 0;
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
        return sum;
    }

    /** Applies a continuous load and records each threshold-qualified rising excursion once. */
    public DamageResult applyContinuousStress(double stressPascals, double elapsedSeconds, String source, double simulationSeconds) {
        requireStress(stressPascals);
        requireElapsedTime(elapsedSeconds);
        Objects.requireNonNull(source, "source");
        requireSimulationTime(simulationSeconds);
        if (failed) {
            return DamageResult.NONE;
        }
        double intervalStartSeconds = Math.max(0, simulationSeconds - elapsedSeconds);
        ContinuousExcursion excursion = nextContinuousExcursion(stressPascals);
        double candidateExposure = sumStressBuckets() + excursion.exposurePascals();
        if (!Double.isFinite(candidateExposure)) {
            throw new IllegalArgumentException("Accumulated structural stress is outside the finite numeric range");
        }
        double fatigueDamage = Math.max(0, candidateExposure - material.accumulatedStressCapacityPascals()) / material.accumulatedStressDamageResistance();
        if (!Double.isFinite(fatigueDamage)) {
            throw new IllegalArgumentException("Derived fatigue damage is outside the finite numeric range");
        }
        double integrityAfterFatigue = Math.max(0, integrity - fatigueDamage);
        SustainedPlan sustained = integrityAfterFatigue == 0 ? SustainedPlan.NONE : planSustainedDamage(stressPascals, elapsedSeconds, integrityAfterFatigue);
        double totalDamage = fatigueDamage + sustained.damage();
        if (!Double.isFinite(totalDamage)) {
            throw new IllegalArgumentException("Derived sustained structural damage is outside the finite numeric range");
        }
        if (excursion.exposurePascals() > 0) {
            addAccumulatedStress(excursion.exposurePascals());
        }
        consumeAccumulatedExcess();
        previousContinuousStressPascals = stressPascals;
        continuousExcursionBaselinePascals = excursion.nextBaselinePascals();
        continuousExcursionQualified = excursion.nextQualified();
        if (integrityAfterFatigue == 0) {
            return applyDamage(fatigueDamage, source, -1, intervalStartSeconds, false);
        }
        double failureTime = sustained.catastrophic() ? intervalStartSeconds + sustained.failureOffsetSeconds() : simulationSeconds;
        return applyDamage(totalDamage, source, -1, failureTime, sustained.catastrophic());
    }

    /** Predicts the earliest failure offset for a constant load without changing integrity or history; infinity means no failure within the interval. */
    public double predictContinuousFailureOffsetSeconds(double stressPascals, double elapsedSeconds) {
        requireStress(stressPascals);
        requireElapsedTime(elapsedSeconds);
        if (failed || elapsedSeconds == 0) {
            return Double.POSITIVE_INFINITY;
        }
        ContinuousExcursion excursion = nextContinuousExcursion(stressPascals);
        double candidateExposure = sumStressBuckets() + excursion.exposurePascals();
        if (!Double.isFinite(candidateExposure)) {
            throw new IllegalArgumentException("Accumulated structural stress is outside the finite numeric range");
        }
        double fatigueDamage = Math.max(0, candidateExposure - material.accumulatedStressCapacityPascals()) / material.accumulatedStressDamageResistance();
        if (!Double.isFinite(fatigueDamage)) {
            throw new IllegalArgumentException("Derived fatigue damage is outside the finite numeric range");
        }
        double integrityAfterFatigue = Math.max(0, integrity - fatigueDamage);
        if (integrityAfterFatigue == 0) {
            return 0;
        }
        SustainedPlan sustained = planSustainedDamage(stressPascals, elapsedSeconds, integrityAfterFatigue);
        return sustained.catastrophic() ? sustained.failureOffsetSeconds() : Double.POSITIVE_INFINITY;
    }

    private ContinuousExcursion nextContinuousExcursion(double stressPascals) {
        double baseline = continuousExcursionBaselinePascals;
        double nextBaseline = baseline;
        boolean nextQualified = continuousExcursionQualified;
        double exposure = 0;
        if (stressPascals < previousContinuousStressPascals) {
            nextBaseline = nextQualified ? stressPascals : Math.min(baseline, stressPascals);
            nextQualified = false;
        } else if (stressPascals > previousContinuousStressPascals) {
            double numericNoiseFloor = Math.ulp(Math.max(stressPascals, baseline)) * 8;
            double rise = stressPascals - previousContinuousStressPascals;
            if (nextQualified) {
                if (rise >= numericNoiseFloor) {
                    exposure = rise;
                }
            } else {
                double excursion = stressPascals - baseline;
                double qualificationThreshold = Math.max(material.minStressToCountTowardsAccumulation(), numericNoiseFloor);
                if (excursion >= qualificationThreshold) {
                    exposure = excursion;
                    nextBaseline = stressPascals;
                    nextQualified = rise < qualificationThreshold;
                }
            }
        }
        return new ContinuousExcursion(exposure, nextBaseline, nextQualified);
    }

    /** Advances the FIFO by simulated time, expiring each old bucket once from the cached sum. */
    public void advanceAccumulationTime(double elapsedSeconds) {
        requireElapsedTime(elapsedSeconds);
        double bucketSeconds = material.stressAccumulationWindowSeconds() / STRESS_BUCKET_COUNT;
        double total = bucketElapsedSeconds + elapsedSeconds;
        double completeBuckets = Math.floor(total / bucketSeconds);
        if (!Double.isFinite(total) || !Double.isFinite(completeBuckets)) {
            throw new IllegalArgumentException("Stress-history time advance exceeds the finite numeric range");
        }
        bucketElapsedSeconds = total - completeBuckets * bucketSeconds;
        if (bucketElapsedSeconds < 0) {
            bucketElapsedSeconds = 0;
        } else if (bucketElapsedSeconds >= bucketSeconds) {
            bucketElapsedSeconds = 0;
            completeBuckets++;
        }
        if (completeBuckets >= STRESS_BUCKET_COUNT) {
            for (int index = 0; index < stressBuckets.length; index++) {
                stressBuckets[index] = 0;
                stressBucketCorrections[index] = 0;
            }
            accumulatedStressPascals = 0;
            currentBucket = (currentBucket + (int) (completeBuckets % STRESS_BUCKET_COUNT)) % STRESS_BUCKET_COUNT;
            return;
        }
        int steps = (int) completeBuckets;
        for (int step = 0; step < steps; step++) {
            currentBucket = (currentBucket + 1) % STRESS_BUCKET_COUNT;
            stressBuckets[currentBucket] = 0;
            stressBucketCorrections[currentBucket] = 0;
        }
        accumulatedStressPascals = sumStressBuckets();
    }

    /** Stores component state and the complete stress history inside its physical-body save. */
    public SerializationBuffer serialize() {
        SerializationBuffer data = new SerializationBuffer();
        data.put("DensityKilogramsPerCubicMeter", material.densityKilogramsPerCubicMeter());
        data.put("YieldStrengthPascals", material.yieldStrengthPascals());
        data.put("UltimateStrengthPascals", material.ultimateStrengthPascals());
        data.put("InstantaneousDamageResistance", material.instantaneousDamageResistance());
        data.put("SustainedDamageResistance", material.sustainedDamageResistance());
        data.put("MinStressToCountTowardsAccumulation", material.minStressToCountTowardsAccumulation());
        data.put("AccumulatedStressCapacityPascals", material.accumulatedStressCapacityPascals());
        data.put("AccumulatedStressDamageResistance", material.accumulatedStressDamageResistance());
        data.put("StressAccumulationWindowSeconds", material.stressAccumulationWindowSeconds());
        data.put("EstimatedImpactDurationSeconds", material.estimatedImpactDurationSeconds());
        data.put("EffectiveContactAreaSquareMeters", material.effectiveContactAreaSquareMeters());
        data.put("Integrity", integrity);
        data.put("MaxIntegrity", maxIntegrity);
        data.put("AccumulatedStressPascals", accumulatedStressPascals);
        data.put("BucketElapsedSeconds", bucketElapsedSeconds);
        data.put("CurrentBucket", currentBucket);
        data.put("PreviousContinuousStressPascals", previousContinuousStressPascals);
        data.put("ContinuousExcursionBaselinePascals", continuousExcursionBaselinePascals);
        data.put("ContinuousExcursionQualified", continuousExcursionQualified);
        data.put("RecentDamage", recentDamage);
        data.put("RecentDamageSource", recentDamageSource);
        data.put("RecentDamageSimulationSeconds", recentDamageSimulationSeconds);
        data.put("RecentDamageOtherBodyID", recentDamageOtherBodyId);
        data.put("EstimatedImpactForceNewtons", estimatedImpactForceNewtons);
        data.put("EstimatedImpactStressPascals", estimatedImpactStressPascals);
        data.put("LastImpactSimulationSeconds", lastImpactSimulationSeconds);
        data.put("LastImpactSource", lastImpactSource);
        data.put("LastImpactOtherBodyID", lastImpactOtherBodyId);
        data.put("Failed", failed);
        data.put("CatastrophicFailure", catastrophicFailure);
        data.put("FailureSource", failureSource);
        data.put("FailureOtherBodyID", failureOtherBodyId);
        data.put("FailureSimulationSeconds", failureSimulationSeconds);
        data.put("StressBucketCount", STRESS_BUCKET_COUNT);
        for (int index = 0; index < stressBuckets.length; index++) {
            data.put("StressBucket" + index, stressBuckets[index]);
            data.put("StressBucketCorrection" + index, stressBucketCorrections[index]);
        }
        return data;
    }

    /** Restores saved strength, failure state, rolling exposure and previous-load tracking. */
    public static StructuralIntegrity deserialize(DataNode data) {
        StructuralMaterial material = new StructuralMaterial(data.get("DensityKilogramsPerCubicMeter").asDouble(), data.get("YieldStrengthPascals").asDouble(), data.get("UltimateStrengthPascals").asDouble(), data.get("InstantaneousDamageResistance").asDouble(), data.get("SustainedDamageResistance").asDouble(), data.get("MinStressToCountTowardsAccumulation").asDouble(), data.get("AccumulatedStressCapacityPascals").asDouble(), data.get("AccumulatedStressDamageResistance").asDouble(), data.get("StressAccumulationWindowSeconds").asDouble(), data.get("EstimatedImpactDurationSeconds").asDouble(), data.get("EffectiveContactAreaSquareMeters").asDouble());
        if (data.get("StressBucketCount").asDouble() != STRESS_BUCKET_COUNT) {
            throw new IllegalArgumentException("Saved structural stress history has an unsupported bucket count");
        }
        StructuralIntegrity result = new StructuralIntegrity(material, data.get("MaxIntegrity").asDouble(), data.get("Integrity").asDouble());
        for (int index = 0; index < result.stressBuckets.length; index++) {
            double bucket = data.get("StressBucket" + index).asDouble();
            if (!Double.isFinite(bucket) || bucket < 0) {
                throw new IllegalArgumentException("Saved structural stress history contains an invalid bucket");
            }
            result.stressBuckets[index] = bucket;
            String correctionKey = "StressBucketCorrection" + index;
            double correction = data.children().containsKey(correctionKey) ? data.get(correctionKey).asDouble() : 0;
            if (!Double.isFinite(correction) || Math.abs(correction) > bucket) {
                throw new IllegalArgumentException("Saved structural stress history contains an invalid bucket correction");
            }
            result.stressBucketCorrections[index] = correction;
        }
        double savedAccumulatedStress = data.get("AccumulatedStressPascals").asDouble();
        double calculatedSum = result.sumStressBuckets();
        if (!Double.isFinite(savedAccumulatedStress) || savedAccumulatedStress < 0 || !Double.isFinite(calculatedSum)) {
            throw new IllegalArgumentException("Saved structural stress history contains an invalid accumulated total");
        }
        result.accumulatedStressPascals = calculatedSum;
        result.bucketElapsedSeconds = data.get("BucketElapsedSeconds").asDouble();
        result.currentBucket = (int) data.get("CurrentBucket").asLong();
        if (!Double.isFinite(result.bucketElapsedSeconds) || result.bucketElapsedSeconds < 0 || result.bucketElapsedSeconds >= material.stressAccumulationWindowSeconds() / STRESS_BUCKET_COUNT || result.currentBucket < 0 || result.currentBucket >= STRESS_BUCKET_COUNT) {
            throw new IllegalArgumentException("Saved structural stress timing is invalid");
        }
        result.previousContinuousStressPascals = nonnegative(data, "PreviousContinuousStressPascals");
        result.continuousExcursionBaselinePascals = data.children().containsKey("ContinuousExcursionBaselinePascals") ? nonnegative(data, "ContinuousExcursionBaselinePascals") : result.previousContinuousStressPascals;
        result.continuousExcursionQualified = data.children().containsKey("ContinuousExcursionQualified") && data.get("ContinuousExcursionQualified").asBoolean();
        if (result.continuousExcursionBaselinePascals > result.previousContinuousStressPascals) {
            throw new IllegalArgumentException("Saved continuous stress excursion baseline exceeds the last sampled stress");
        }
        result.recentDamage = nonnegative(data, "RecentDamage");
        result.recentDamageSource = data.get("RecentDamageSource").asString();
        result.recentDamageSimulationSeconds = data.children().containsKey("RecentDamageSimulationSeconds") ? atLeastMinusOne(data, "RecentDamageSimulationSeconds") : -1;
        result.recentDamageOtherBodyId = data.children().containsKey("RecentDamageOtherBodyID") ? data.get("RecentDamageOtherBodyID").asLong() : -1;
        if (result.recentDamageOtherBodyId < -1) {
            throw new IllegalArgumentException("Saved recent damage source body is invalid");
        }
        result.estimatedImpactForceNewtons = nonnegative(data, "EstimatedImpactForceNewtons");
        result.estimatedImpactStressPascals = nonnegative(data, "EstimatedImpactStressPascals");
        result.lastImpactSimulationSeconds = data.children().containsKey("LastImpactSimulationSeconds") ? atLeastMinusOne(data, "LastImpactSimulationSeconds") : -1;
        result.lastImpactSource = data.children().containsKey("LastImpactSource") ? data.get("LastImpactSource").asString() : "none";
        result.lastImpactOtherBodyId = data.children().containsKey("LastImpactOtherBodyID") ? data.get("LastImpactOtherBodyID").asLong() : -1;
        if (result.lastImpactOtherBodyId < -1) {
            throw new IllegalArgumentException("Saved latest impact source body is invalid");
        }
        result.failed = data.get("Failed").asBoolean();
        result.catastrophicFailure = data.get("CatastrophicFailure").asBoolean();
        result.failureSource = data.get("FailureSource").asString();
        result.failureOtherBodyId = data.get("FailureOtherBodyID").asLong();
        result.failureSimulationSeconds = data.get("FailureSimulationSeconds").asDouble();
        if (result.failed != (result.integrity == 0)) {
            throw new IllegalArgumentException("Saved structural failure state must match raw integrity");
        }
        return result;
    }

    private double consumeAccumulatedExcess() {
        accumulatedStressPascals = sumStressBuckets();
        double excess = accumulatedStressPascals - material.accumulatedStressCapacityPascals();
        if (excess <= 0) {
            return 0;
        }
        double remaining = excess;
        for (int offset = 0; offset < STRESS_BUCKET_COUNT && remaining > 0; offset++) {
            int index = (currentBucket - offset + STRESS_BUCKET_COUNT) % STRESS_BUCKET_COUNT;
            double bucketAmount = stressBuckets[index] - stressBucketCorrections[index];
            double removed = Math.min(bucketAmount, remaining);
            if (removed >= bucketAmount) {
                stressBuckets[index] = 0;
                stressBucketCorrections[index] = 0;
            } else {
                addToStressBucket(index, -removed);
            }
            remaining -= removed;
        }
        accumulatedStressPascals = sumStressBuckets();
        return excess;
    }

    private void addAccumulatedStress(double stressPascals) {
        double previousBucket = stressBuckets[currentBucket];
        double previousCorrection = stressBucketCorrections[currentBucket];
        addToStressBucket(currentBucket, stressPascals);
        double total = sumStressBuckets();
        if (!Double.isFinite(total)) {
            stressBuckets[currentBucket] = previousBucket;
            stressBucketCorrections[currentBucket] = previousCorrection;
            throw new IllegalArgumentException("Accumulated structural stress is outside the finite numeric range");
        }
        accumulatedStressPascals = total;
    }

    private void addToStressBucket(int index, double value) {
        double adjusted = value - stressBucketCorrections[index];
        double sum = stressBuckets[index] + adjusted;
        double correction = (sum - stressBuckets[index]) - adjusted;
        if (!Double.isFinite(sum) || !Double.isFinite(correction) || sum - correction < 0) {
            throw new IllegalArgumentException("Stress-history bucket is outside its valid numeric range");
        }
        stressBuckets[index] = sum;
        stressBucketCorrections[index] = correction;
    }

    private double sumStressBuckets() {
        double sum = 0;
        double correction = 0;
        for (int index = 0; index < stressBuckets.length; index++) {
            double adjustedBucket = stressBuckets[index] - correction;
            double nextBucket = sum + adjustedBucket;
            correction = (nextBucket - sum) - adjustedBucket;
            sum = nextBucket;
            double adjustedCorrection = -stressBucketCorrections[index] - correction;
            double nextCorrection = sum + adjustedCorrection;
            correction = (nextCorrection - sum) - adjustedCorrection;
            sum = nextCorrection;
        }
        return sum;
    }

    private SustainedPlan planSustainedDamage(double stressPascals, double elapsedSeconds, double startingIntegrity) {
        if (elapsedSeconds == 0 || stressPascals == 0) {
            return SustainedPlan.NONE;
        }
        double startRatio = startingIntegrity / maxIntegrity;
        double startMultiplier = startRatio * (2.0 - startRatio);
        double effectiveYield = material.yieldStrengthPascals() * startMultiplier;
        double effectiveUltimate = material.ultimateStrengthPascals() * startMultiplier;
        if (stressPascals >= effectiveUltimate) {
            return new SustainedPlan(startingIntegrity, true, 0);
        }
        if (stressPascals <= effectiveYield) {
            return SustainedPlan.NONE;
        }
        double catastrophicRatio = strengthRatioAtStress(stressPascals, material.ultimateStrengthPascals());
        if (catastrophicRatio >= startRatio) {
            return new SustainedPlan(startingIntegrity, true, 0);
        }
        double normalizedElapsed = elapsedSeconds / Math.max(maxIntegrity, material.sustainedDamageResistance()) / Math.min(maxIntegrity, material.sustainedDamageResistance());
        double integralToFailure = sustainedIntegral(startRatio, catastrophicRatio, stressPascals);
        if (integralToFailure <= normalizedElapsed) {
            double failureOffset = normalizedElapsed == 0 ? 0 : elapsedSeconds * (integralToFailure / normalizedElapsed);
            return new SustainedPlan(startingIntegrity, true, Math.min(elapsedSeconds, failureOffset));
        }
        double lower = catastrophicRatio;
        double upper = startRatio;
        for (int iteration = 0; iteration < 64; iteration++) {
            double middle = lower + (upper - lower) * 0.5;
            if (middle == lower || middle == upper) {
                break;
            }
            if (sustainedIntegral(startRatio, middle, stressPascals) > normalizedElapsed) {
                lower = middle;
            } else {
                upper = middle;
            }
        }
        double endRatio = lower + (upper - lower) * 0.5;
        double endIntegrity = Math.max(0, endRatio * maxIntegrity);
        double damage = startingIntegrity - endIntegrity;
        if (!Double.isFinite(damage) || damage < 0) {
            throw new IllegalArgumentException("Derived sustained structural damage is outside the finite numeric range");
        }
        return new SustainedPlan(damage, false, -1);
    }

    private double sustainedIntegral(double startRatio, double endRatio, double stressPascals) {
        if (endRatio >= startRatio) {
            return 0;
        }
        double yieldStrength = material.yieldStrengthPascals();
        double stressAboveYield = stressPascals - yieldStrength;
        if (stressAboveYield > 0) {
            double rootScale = Math.sqrt(yieldStrength / stressAboveYield);
            double denominator = Math.sqrt(yieldStrength) * Math.sqrt(stressAboveYield);
            return (Math.atan((startRatio - 1) * rootScale) - Math.atan((endRatio - 1) * rootScale)) / denominator;
        }
        if (stressAboveYield == 0) {
            return (1.0 / (yieldStrength * (1 - startRatio)) - 1.0 / (yieldStrength * (1 - endRatio)));
        }
        double subYieldRatio = stressPascals / yieldStrength;
        double root = Math.sqrt(1 - subYieldRatio);
        double startPrimitive = subYieldPrimitive(startRatio, root, yieldStrength);
        double endPrimitive = subYieldPrimitive(endRatio, root, yieldStrength);
        return startPrimitive - endPrimitive;
    }

    private static double subYieldPrimitive(double integrityRatio, double root, double yieldStrength) {
        double shifted = integrityRatio - 1;
        return Math.log((shifted - root) / (shifted + root)) / (2 * yieldStrength * root);
    }

    private static double strengthRatioAtStress(double stressPascals, double baseStrengthPascals) {
        double normalizedStress = stressPascals / baseStrengthPascals;
        if (normalizedStress >= 1) {
            return 1;
        }
        double root = Math.sqrt(1 - normalizedStress);
        return normalizedStress / (1 + root);
    }

    private record SustainedPlan(double damage, boolean catastrophic, double failureOffsetSeconds) {
        private static final SustainedPlan NONE = new SustainedPlan(0, false, -1);
    }

    private record ContinuousExcursion(double exposurePascals, double nextBaselinePascals, boolean nextQualified) { }

    private DamageResult applyDamage(double damage, String source, long otherBodyId, double simulationSeconds, boolean catastrophic) {
        if (!Double.isFinite(damage) || damage < 0) {
            throw new IllegalArgumentException("Structural damage must be finite and nonnegative");
        }
        if (failed) {
            return DamageResult.NONE;
        }
        double before = integrity;
        double applied = catastrophic ? before : Math.min(before, damage);
        integrity = Math.max(0, before - applied);
        if (applied > 0) {
            recentDamage = applied;
            recentDamageSource = source;
            recentDamageSimulationSeconds = simulationSeconds;
            recentDamageOtherBodyId = otherBodyId;
        }
        boolean newlyFailed = catastrophic || integrity == 0;
        if (newlyFailed) {
            integrity = 0;
            failed = true;
            catastrophicFailure = catastrophic;
            failureSource = source;
            failureOtherBodyId = otherBodyId;
            failureSimulationSeconds = simulationSeconds;
        }
        return new DamageResult(applied, newlyFailed, catastrophic);
    }

    private static double nonnegative(DataNode data, String key) {
        double value = data.get(key).asDouble();
        if (!Double.isFinite(value) || value < 0) {
            throw new IllegalArgumentException("Saved structural value must be finite and nonnegative: " + key);
        }
        return value;
    }

    private static double atLeastMinusOne(DataNode data, String key) {
        double value = data.get(key).asDouble();
        if (!Double.isFinite(value) || value < -1) {
            throw new IllegalArgumentException("Saved structural time must be finite and at least -1: " + key);
        }
        return value;
    }

    private static void requireStress(double stressPascals) {
        if (!Double.isFinite(stressPascals) || stressPascals < 0) {
            throw new IllegalArgumentException("Stress must be finite and nonnegative");
        }
    }

    private static void requireElapsedTime(double elapsedSeconds) {
        if (!Double.isFinite(elapsedSeconds) || elapsedSeconds < 0) {
            throw new IllegalArgumentException("Elapsed simulated time must be finite and nonnegative");
        }
    }

    private static void requireSimulationTime(double simulationSeconds) {
        if (!Double.isFinite(simulationSeconds) || simulationSeconds < 0) {
            throw new IllegalArgumentException("Simulation time must be finite and nonnegative");
        }
    }

    /** Result of one evaluation; newlyFailed is true only for the first authoritative failure. */
    public record DamageResult(double damageApplied, boolean newlyFailed, boolean catastrophic) {
        public static final DamageResult NONE = new DamageResult(0, false, false);
    }

    /** One impact evaluated as part of a shared event-time batch. */
    public record ImpactInput(ImpactStressEstimator.Estimate estimate, String source, long otherBodyId, double simulationSeconds) { }
}
