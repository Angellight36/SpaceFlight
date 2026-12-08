package com.angellight.spacegame.physics;

import java.util.Objects;

import com.angellight.spacegame.serialization.DataNode;
import com.angellight.spacegame.serialization.SerializationBuffer;

/** Raw integrity and fixed-size simulated-time stress history for one structural component. */
public final class StructuralIntegrity {
    private static final int STRESS_BUCKET_COUNT = 100;

    private final StructuralMaterial material;
    private final double maxIntegrity;
    private final double[] stressBuckets = new double[STRESS_BUCKET_COUNT];
    private double integrity;
    private double accumulatedStressPascals;
    private double bucketElapsedSeconds;
    private int currentBucket;
    private double previousContinuousStressPascals;
    private double recentDamage;
    private String recentDamageSource = "none";
    private double estimatedImpactForceNewtons;
    private double estimatedImpactStressPascals;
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
    public double estimatedImpactForceNewtons() { return estimatedImpactForceNewtons; }
    public double estimatedImpactStressPascals() { return estimatedImpactStressPascals; }
    public boolean failed() { return failed; }
    public boolean catastrophicFailure() { return catastrophicFailure; }
    public String failureSource() { return failureSource; }
    public long failureOtherBodyId() { return failureOtherBodyId; }
    public double failureSimulationSeconds() { return failureSimulationSeconds; }

    /** Returns the remaining-strength multiplier defined by quadratic integrity weakening. */
    public double strengthMultiplier() {
        double integrityRatio = integrity / maxIntegrity;
        double damageRatio = 1.0 - integrityRatio;
        return 1.0 - damageRatio * damageRatio;
    }

    public double effectiveYieldStrengthPascals() { return material.yieldStrengthPascals() * strengthMultiplier(); }
    public double effectiveUltimateStrengthPascals() { return material.ultimateStrengthPascals() * strengthMultiplier(); }

    /**
     * Applies one resolved impact. Qualifying impact stress is added once to the FIFO history;
     * instantaneous and accumulated damage are calculated against the same pre-impact strength.
     */
    public DamageResult applyImpact(ImpactStressEstimator.Estimate estimate, String source, long otherBodyId, double simulationSeconds) {
        Objects.requireNonNull(estimate, "estimate");
        Objects.requireNonNull(source, "source");
        requireSimulationTime(simulationSeconds);
        estimatedImpactForceNewtons = Math.hypot(estimate.normalForceNewtons(), estimate.tangentialForceNewtons());
        estimatedImpactStressPascals = estimate.stressPascals();
        if (failed) {
            return DamageResult.NONE;
        }
        double effectiveYield = effectiveYieldStrengthPascals();
        double effectiveUltimate = effectiveUltimateStrengthPascals();
        double impactStress = estimate.stressPascals();
        if (impactStress >= material.minStressToCountTowardsAccumulation()) {
            addAccumulatedStress(impactStress);
        }
        double fatigueDamage = consumeAccumulatedExcess() / material.accumulatedStressDamageResistance();
        double instantaneousDamage = Math.max(0, impactStress - effectiveYield) / material.instantaneousDamageResistance();
        boolean catastrophic = impactStress >= effectiveUltimate;
        return applyDamage(instantaneousDamage + fatigueDamage, source, otherBodyId, simulationSeconds, catastrophic);
    }

    /**
     * Applies sustained overload damage for elapsed simulated seconds. Only positive stress
     * changes enter the fatigue history; an unchanged safe load therefore stops accumulating.
     */
    public DamageResult applyContinuousStress(double stressPascals, double elapsedSeconds, String source, double simulationSeconds) {
        requireStress(stressPascals);
        requireElapsedTime(elapsedSeconds);
        Objects.requireNonNull(source, "source");
        requireSimulationTime(simulationSeconds);
        if (failed) {
            return DamageResult.NONE;
        }
        double effectiveYield = effectiveYieldStrengthPascals();
        double effectiveUltimate = effectiveUltimateStrengthPascals();
        double stressIncrease = Math.max(0, stressPascals - previousContinuousStressPascals);
        if (stressIncrease >= material.minStressToCountTowardsAccumulation()) {
            addAccumulatedStress(stressIncrease);
        }
        previousContinuousStressPascals = stressPascals;
        double fatigueDamage = consumeAccumulatedExcess() / material.accumulatedStressDamageResistance();
        double overload = Math.max(0, stressPascals - effectiveYield);
        double sustainedDamage = overload * elapsedSeconds / material.sustainedDamageResistance();
        boolean catastrophic = stressPascals >= effectiveUltimate;
        return applyDamage(fatigueDamage + sustainedDamage, source, -1, simulationSeconds, catastrophic);
    }

    /** Advances the FIFO by simulated time, expiring each old bucket once from the cached sum. */
    public void advanceAccumulationTime(double elapsedSeconds) {
        requireElapsedTime(elapsedSeconds);
        double bucketSeconds = material.stressAccumulationWindowSeconds() / STRESS_BUCKET_COUNT;
        double total = bucketElapsedSeconds + elapsedSeconds;
        double completeBuckets = Math.floor(total / bucketSeconds);
        bucketElapsedSeconds = total - completeBuckets * bucketSeconds;
        if (bucketElapsedSeconds < 0) {
            bucketElapsedSeconds = 0;
        }
        if (completeBuckets >= STRESS_BUCKET_COUNT) {
            for (int index = 0; index < stressBuckets.length; index++) {
                stressBuckets[index] = 0;
            }
            accumulatedStressPascals = 0;
            currentBucket = (currentBucket + (int) (completeBuckets % STRESS_BUCKET_COUNT)) % STRESS_BUCKET_COUNT;
            return;
        }
        int steps = (int) completeBuckets;
        for (int step = 0; step < steps; step++) {
            currentBucket = (currentBucket + 1) % STRESS_BUCKET_COUNT;
            accumulatedStressPascals -= stressBuckets[currentBucket];
            stressBuckets[currentBucket] = 0;
        }
        if (accumulatedStressPascals < 1e-12) {
            accumulatedStressPascals = 0;
        }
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
        data.put("RecentDamage", recentDamage);
        data.put("RecentDamageSource", recentDamageSource);
        data.put("EstimatedImpactForceNewtons", estimatedImpactForceNewtons);
        data.put("EstimatedImpactStressPascals", estimatedImpactStressPascals);
        data.put("Failed", failed);
        data.put("CatastrophicFailure", catastrophicFailure);
        data.put("FailureSource", failureSource);
        data.put("FailureOtherBodyID", failureOtherBodyId);
        data.put("FailureSimulationSeconds", failureSimulationSeconds);
        data.put("StressBucketCount", STRESS_BUCKET_COUNT);
        for (int index = 0; index < stressBuckets.length; index++) {
            data.put("StressBucket" + index, stressBuckets[index]);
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
        double calculatedSum = 0;
        for (int index = 0; index < result.stressBuckets.length; index++) {
            double bucket = data.get("StressBucket" + index).asDouble();
            if (!Double.isFinite(bucket) || bucket < 0) {
                throw new IllegalArgumentException("Saved structural stress history contains an invalid bucket");
            }
            result.stressBuckets[index] = bucket;
            calculatedSum += bucket;
        }
        result.accumulatedStressPascals = data.get("AccumulatedStressPascals").asDouble();
        if (!Double.isFinite(result.accumulatedStressPascals) || result.accumulatedStressPascals < 0 || Math.abs(calculatedSum - result.accumulatedStressPascals) > Math.max(1, calculatedSum) * 1e-10) {
            throw new IllegalArgumentException("Saved structural stress sum does not match its FIFO buckets");
        }
        result.bucketElapsedSeconds = data.get("BucketElapsedSeconds").asDouble();
        result.currentBucket = (int) data.get("CurrentBucket").asLong();
        if (!Double.isFinite(result.bucketElapsedSeconds) || result.bucketElapsedSeconds < 0 || result.bucketElapsedSeconds >= material.stressAccumulationWindowSeconds() / STRESS_BUCKET_COUNT || result.currentBucket < 0 || result.currentBucket >= STRESS_BUCKET_COUNT) {
            throw new IllegalArgumentException("Saved structural stress timing is invalid");
        }
        result.previousContinuousStressPascals = nonnegative(data, "PreviousContinuousStressPascals");
        result.recentDamage = nonnegative(data, "RecentDamage");
        result.recentDamageSource = data.get("RecentDamageSource").asString();
        result.estimatedImpactForceNewtons = nonnegative(data, "EstimatedImpactForceNewtons");
        result.estimatedImpactStressPascals = nonnegative(data, "EstimatedImpactStressPascals");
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
        double excess = accumulatedStressPascals - material.accumulatedStressCapacityPascals();
        if (excess <= 0) {
            return 0;
        }
        double remaining = excess;
        for (int offset = 0; offset < STRESS_BUCKET_COUNT && remaining > 0; offset++) {
            int index = (currentBucket - offset + STRESS_BUCKET_COUNT) % STRESS_BUCKET_COUNT;
            double removed = Math.min(stressBuckets[index], remaining);
            stressBuckets[index] -= removed;
            accumulatedStressPascals -= removed;
            remaining -= removed;
        }
        if (accumulatedStressPascals < 0) {
            accumulatedStressPascals = 0;
        }
        return excess;
    }

    private void addAccumulatedStress(double stressPascals) {
        stressBuckets[currentBucket] += stressPascals;
        accumulatedStressPascals += stressPascals;
    }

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
}
