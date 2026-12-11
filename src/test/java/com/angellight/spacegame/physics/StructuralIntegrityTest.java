package com.angellight.spacegame.physics;

// TODO [DAMAGE-REWORK] Review this code when reworking damage and collision results.

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.angellight.spacegame.serialization.SerializationBuffer;
import com.angellight.spacegame.serialization.SerializationParser;

class StructuralIntegrityTest {
    @Test
    void appliesLinearImpactDamageAndQuadraticWeakeningAgainstRawIntegrity() {
        StructuralIntegrity integrity = new StructuralIntegrity(material(100, 1000, 10, 1_000_000, 1_000_000), 100);

        integrity.applyImpact(estimate(99), "test", 2, 0);
        assertEquals(100, integrity.integrity(), 0);
        StructuralIntegrity.DamageResult damage = integrity.applyImpact(estimate(300), "test", 2, 1);

        assertEquals(20, damage.damageApplied(), 1e-12);
        assertEquals(80, integrity.integrity(), 1e-12);
        assertEquals(0.96, integrity.strengthMultiplier(), 1e-12);
        assertEquals(96, integrity.effectiveYieldStrengthPascals(), 1e-12);
        assertEquals(960, integrity.effectiveUltimateStrengthPascals(), 1e-12);
    }

    @Test
    void countsEveryImpactAndConsumesOnlyExposureAboveCapacity() {
        StructuralIntegrity tenImpacts = fatigueIntegrity();
        StructuralIntegrity thousandImpacts = fatigueIntegrity();

        for (int index = 0; index < 10; index++) tenImpacts.applyImpact(estimate(20), "impact", 2, index * 0.001);
        for (int index = 0; index < 1000; index++) thousandImpacts.applyImpact(estimate(20), "impact", 2, index * 0.001);

        assertTrue(thousandImpacts.integrity() < tenImpacts.integrity());
        assertEquals(100, tenImpacts.accumulatedStressPascals(), 1e-9);
        assertEquals(100, thousandImpacts.accumulatedStressPascals(), 1e-6);
        double integrityAfterConsumption = thousandImpacts.integrity();
        thousandImpacts.advanceAccumulationTime(0);
        assertEquals(integrityAfterConsumption, thousandImpacts.integrity(), 0);
        StructuralIntegrity restored = StructuralIntegrity.deserialize(SerializationParser.parse(thousandImpacts.serialize().toString()));
        assertEquals(thousandImpacts.accumulatedStressPascals(), restored.accumulatedStressPascals(), 0);
    }

    @Test
    void expiresOldBucketsWithoutRestoringIntegrity() {
        StructuralIntegrity integrity = new StructuralIntegrity(material(100, 1000, 10, 100, 1000), 100);
        integrity.applyImpact(estimate(50), "impact", 2, 0);

        integrity.advanceAccumulationTime(10);

        assertEquals(0, integrity.accumulatedStressPascals(), 1e-9);
        assertEquals(100, integrity.integrity(), 0);
    }

    @Test
    void optInContinuousTraceCapturesDamageInputsAndExactStressExpiry() {
        StructuralIntegrity integrity = new StructuralIntegrity(material(1000, 2000, 1e9, 100, 10), 100);
        StructuralIntegrity.ContinuousTrace[] first = new StructuralIntegrity.ContinuousTrace[1];
        StructuralIntegrity.ContinuousTrace[] second = new StructuralIntegrity.ContinuousTrace[1];

        integrity.applyContinuousStressAndAdvance(500, 0.05, "propulsion", 0.05, new StructuralIntegrity.ContinuousTraceObserver() {
            @Override
            public void record(StructuralIntegrity.ContinuousTrace trace) {
                first[0] = trace;
            }
        });
        integrity.applyContinuousStressAndAdvance(500, 10, "propulsion", 10.05, new StructuralIntegrity.ContinuousTraceObserver() {
            @Override
            public void record(StructuralIntegrity.ContinuousTrace trace) {
                second[0] = trace;
            }
        });

        assertEquals(500, first[0].appliedSustainedStressPascals(), 0);
        assertEquals(0, first[0].previousSustainedStressBeforePascals(), 0);
        assertEquals(500, first[0].previousSustainedStressAfterPascals(), 0);
        assertFalse(first[0].excursionQualifiedBefore());
        assertFalse(first[0].excursionQualifiedAfter());
        assertEquals(500, first[0].newlyAccumulatedStressPascals(), 0);
        assertEquals(40, first[0].fatigueDamage(), 1e-12);
        assertEquals(840, first[0].effectiveYieldStrengthUsedPascals(), 1e-12);
        assertEquals(1680, first[0].effectiveUltimateStrengthUsedPascals(), 1e-12);
        assertEquals(100, first[0].integrityBefore(), 0);
        assertEquals(60, first[0].integrityAfter(), 1e-12);
        assertEquals(100, first[0].accumulatedStressAfterDamagePascals(), 1e-12);
        assertEquals(100, second[0].expiredStressPascals(), 1e-9);
        assertEquals(100, second[0].accumulatedStressAfterDamagePascals(), 1e-9);
        assertEquals(0, second[0].accumulatedStressAfterExpiryPascals(), 1e-9);
        assertEquals(integrity.accumulatedStressPascals(), second[0].accumulatedStressAfterExpiryPascals(), 0);
    }

    @Test
    void optInImpactTraceUsesTheCalculatedImpactDamageAndStrengths() {
        StructuralIntegrity integrity = new StructuralIntegrity(material(100, 1000, 10, 1e9, 1e9), 100);
        StructuralIntegrity.ImpactTrace[] captured = new StructuralIntegrity.ImpactTrace[1];

        integrity.applyImpactBatch(List.of(new StructuralIntegrity.ImpactInput(estimate(300), "contact", 7, 1)), new StructuralIntegrity.ImpactTraceObserver() {
            @Override
            public void record(StructuralIntegrity.ImpactTrace trace) {
                captured[0] = trace;
            }
        });

        assertEquals(300, captured[0].contributions().get(0).estimate().stressPascals(), 0);
        assertEquals(20, captured[0].contributions().get(0).instantaneousImpactDamage(), 1e-12);
        assertEquals(20, captured[0].instantaneousImpactDamage(), 1e-12);
        assertEquals(0, captured[0].fatigueDamage(), 0);
        assertEquals(100, captured[0].effectiveYieldStrengthUsedPascals(), 0);
        assertEquals(1000, captured[0].effectiveUltimateStrengthUsedPascals(), 0);
        assertEquals(100, captured[0].integrityBefore(), 0);
        assertEquals(80, captured[0].integrityAfter(), 1e-12);
        assertEquals(96, captured[0].effectiveYieldStrengthAfterPascals(), 1e-12);
        assertEquals(80, integrity.integrity(), 0);
        assertEquals("none", captured[0].failureMechanism());
    }

    @Test
    void optInImpactTraceDoesNotCallPostFailureExposureAccumulated() {
        StructuralIntegrity integrity = new StructuralIntegrity(material(100, 1000, 10, 1e9, 1e9), 100);
        integrity.applyImpact(estimate(1200), "fatal impact", 7, 1);
        assertTrue(integrity.failed());
        StructuralIntegrity.ImpactTrace[] captured = new StructuralIntegrity.ImpactTrace[1];

        integrity.applyImpactBatch(List.of(new StructuralIntegrity.ImpactInput(estimate(300), "wreck impact", 8, 2)), new StructuralIntegrity.ImpactTraceObserver() {
            @Override
            public void record(StructuralIntegrity.ImpactTrace trace) {
                captured[0] = trace;
            }
        });

        assertEquals(0, captured[0].newlyAccumulatedStressPascals(), 0);
        assertEquals(integrity.accumulatedStressPascals(), captured[0].accumulatedStressBeforePascals(), 0);
        assertEquals(captured[0].accumulatedStressBeforePascals(), captured[0].accumulatedStressAfterPascals(), 0);
        assertEquals(0, captured[0].damageApplied(), 0);
    }

    @Test
    void unchangedSafeLoadDoesNotAccumulateButOverloadDamagesWithElapsedTime() {
        StructuralIntegrity safe = new StructuralIntegrity(material(100, 1000, 10, 1000, 1000), 100);
        StructuralIntegrity overloaded = new StructuralIntegrity(material(100, 1000, 10, 1000, 1000), 100);

        for (int index = 0; index < 100; index++) safe.applyContinuousStress(50, 1, "safe", index);
        for (int index = 0; index < 100; index++) overloaded.applyContinuousStress(150, 0.1, "thrust", index * 0.1);

        assertEquals(100, safe.integrity(), 0);
        assertEquals(50, safe.accumulatedStressPascals(), 0);
        assertEquals(99.5, overloaded.integrity(), 1e-4);
    }

    @Test
    void sustainedDamageRemainsCloseAcrossDifferentPhysicsSubdivisionCounts() {
        StructuralMaterial material = new StructuralMaterial(2700, 1000, 2000, 1_000_000, 1000, 1, 10_000, 1_000_000, 10, 0.01, 1);
        StructuralIntegrity oneStep = new StructuralIntegrity(material, 100);
        StructuralIntegrity oneHundredSteps = new StructuralIntegrity(material, 100);

        oneStep.applyContinuousStress(1500, 1, "thrust", 1);
        for (int index = 0; index < 100; index++) oneHundredSteps.applyContinuousStress(1500, 0.01, "thrust", (index + 1) * 0.01);

        assertEquals(oneStep.integrity(), oneHundredSteps.integrity(), 1e-4);
    }

    @Test
    void progressiveWeakeningAndUltimateFailureTimeAreSubdivisionIndependent() {
        StructuralMaterial material = new StructuralMaterial(2700, 100, 200, 1_000_000, 1, 1000, 1_000_000, 1_000_000, 10, 0.01, 0.01);
        StructuralIntegrity oneStep = new StructuralIntegrity(material, 100);
        StructuralIntegrity oneHundredSteps = new StructuralIntegrity(material, 100);

        oneStep.applyContinuousStress(150, 1, "test overload", 1);
        for (int index = 0; index < 100; index++) oneHundredSteps.applyContinuousStress(150, 0.01, "test overload", (index + 1) * 0.01);

        assertTrue(oneStep.failed());
        assertTrue(oneHundredSteps.failed());
        assertEquals(0, oneStep.integrity(), 0);
        assertEquals(oneStep.failureSimulationSeconds(), oneHundredSteps.failureSimulationSeconds(), 1e-10);
        assertEquals(Math.sqrt(2) * Math.atan(1 / Math.sqrt(2)), oneStep.failureSimulationSeconds(), 1e-10);
    }

    @Test
    void coincidentImpactsUseOnePreBatchStrengthStateRegardlessOfOrder() {
        StructuralMaterial material = new StructuralMaterial(2700, 100, 1000, 20, 1000, 1000, 1e9, 1000, 10, 1, 1);
        StructuralIntegrity forward = new StructuralIntegrity(material, 100);
        StructuralIntegrity reverse = new StructuralIntegrity(material, 100);
        ImpactStressEstimator.Estimate heavy = estimate(990);
        ImpactStressEstimator.Estimate light = estimate(400);

        forward.applyImpactBatch(List.of(new StructuralIntegrity.ImpactInput(heavy, "heavy", 1, 0), new StructuralIntegrity.ImpactInput(light, "light", 2, 0)));
        reverse.applyImpactBatch(List.of(new StructuralIntegrity.ImpactInput(light, "light", 2, 0), new StructuralIntegrity.ImpactInput(heavy, "heavy", 1, 0)));

        assertEquals(40.5, forward.integrity(), 1e-12);
        assertEquals(forward.integrity(), reverse.integrity(), 0);
        assertFalse(forward.catastrophicFailure());
        assertFalse(reverse.catastrophicFailure());
    }

    @Test
    void continuousLoadRampAccumulatesEquivalentFatigueAcrossSamplingRates() {
        StructuralMaterial material = new StructuralMaterial(2700, 100, 200, 1e9, 1000, 1, 50, 10, 10, 0.01, 0.01);
        StructuralIntegrity oneSample = new StructuralIntegrity(material, 100);
        StructuralIntegrity oneHundredSamples = new StructuralIntegrity(material, 100);
        oneSample.applyContinuousStress(0, 0, "ramp", 0);
        oneSample.applyContinuousStress(80, 1, "ramp", 1);
        oneHundredSamples.applyContinuousStress(0, 0, "ramp", 0);
        for (int index = 1; index <= 100; index++) oneHundredSamples.applyContinuousStress(80.0 * index / 100, 0.01, "ramp", index * 0.01);

        assertEquals(50, oneSample.accumulatedStressPascals(), 1e-10);
        assertEquals(oneSample.accumulatedStressPascals(), oneHundredSamples.accumulatedStressPascals(), 1e-10);
        assertEquals(97, oneSample.integrity(), 1e-10);
        assertEquals(oneSample.integrity(), oneHundredSamples.integrity(), 1e-10);
    }

    @Test
    void meaningfulCyclesAccumulateWhileSubthresholdFluctuationsDoNot() {
        StructuralMaterial material = new StructuralMaterial(2700, 100, 200, 1e9, 1000, 1, 1e9, 1e9, 10, 0.01, 0.01);
        StructuralIntegrity cycles = new StructuralIntegrity(material, 100);
        for (int cycle = 0; cycle < 3; cycle++) {
            cycles.applyContinuousStress(80, 0.1, "cycle", cycle * 0.2 + 0.1);
            cycles.applyContinuousStress(0, 0.1, "cycle", cycle * 0.2 + 0.2);
        }
        assertEquals(240, cycles.accumulatedStressPascals(), 1e-10);

        StructuralIntegrity noise = new StructuralIntegrity(material, 100);
        noise.applyContinuousStress(50, 0.1, "noise", 0.1);
        for (int index = 0; index < 100; index++) {
            noise.applyContinuousStress(50.1, 0.01, "noise", 0.11 + index * 0.02);
            noise.applyContinuousStress(49.9, 0.01, "noise", 0.12 + index * 0.02);
        }
        assertEquals(50, noise.accumulatedStressPascals(), 1e-10);
    }

    @Test
    void subUlpContinuousNoiseDoesNotCreateFatigueExposureWhenConfiguredThresholdIsZero() {
        StructuralMaterial material = new StructuralMaterial(2700, 100, 200, 1e9, 1000, 0, 1e9, 1e9, 10, 0.01, 0.01);
        StructuralIntegrity integrity = new StructuralIntegrity(material, 100);
        integrity.applyContinuousStress(1, 0.1, "noise", 0.1);
        double high = Math.nextUp(1.0);
        double low = Math.nextDown(1.0);
        for (int index = 0; index < 100; index++) {
            integrity.applyContinuousStress(high, 0.001, "noise", 0.101 + index * 0.002);
            integrity.applyContinuousStress(low, 0.001, "noise", 0.102 + index * 0.002);
        }
        assertEquals(1, integrity.accumulatedStressPascals(), 1e-12);
    }

    @Test
    void smallExposureSurvivesOlderLargeBucketExpiryAndSavedTotalsComeFromBuckets() {
        StructuralMaterial material = new StructuralMaterial(2700, 1e20, 2e20, 1e20, 1e20, 0, 1e30, 1e20, 100, 0.01, 0.01);
        StructuralIntegrity integrity = new StructuralIntegrity(material, 100);
        integrity.applyImpact(estimate(1e16), "large", 2, 0);
        integrity.advanceAccumulationTime(1);
        integrity.applyImpact(estimate(1), "small", 2, 1);

        integrity.advanceAccumulationTime(99);

        assertEquals(1, integrity.accumulatedStressPascals(), 0);
        String saved = integrity.serialize().toString().replace("AccumulatedStressPascals:1.0\n", "AccumulatedStressPascals:10000000000000000\n");
        StructuralIntegrity restored = StructuralIntegrity.deserialize(SerializationParser.parse(saved));
        assertEquals(1, restored.accumulatedStressPascals(), 0);
    }

    @Test
    void consumesNewestExposureFirstAndRetainsOlderHistory() {
        StructuralMaterial material = new StructuralMaterial(2700, 1e20, 2e20, 1e20, 1e20, 0, 100, 1e20, 100, 0.01, 0.01);
        StructuralIntegrity integrity = new StructuralIntegrity(material, 100);
        integrity.applyImpact(estimate(80), "older", 2, 0);
        integrity.advanceAccumulationTime(1);
        integrity.applyImpact(estimate(70), "newer", 2, 1);

        assertEquals(100, integrity.accumulatedStressPascals(), 0);
        integrity.advanceAccumulationTime(99);
        assertEquals(20, integrity.accumulatedStressPascals(), 0);
    }

    @Test
    void catastrophicOverloadFailsOnceAndDifferentMaximumIntegrityChangesDurabilityOnly() {
        StructuralIntegrity shortLived = new StructuralIntegrity(material(100, 1000, 10, 1000, 1000), 10);
        StructuralIntegrity durable = new StructuralIntegrity(material(100, 1000, 10, 1000, 1000), 100);
        StructuralIntegrity.DamageResult first = shortLived.applyImpact(estimate(200), "impact", 4, 1);
        StructuralIntegrity.DamageResult second = shortLived.applyImpact(estimate(1000), "impact", 4, 2);
        StructuralIntegrity.DamageResult durableImpact = durable.applyImpact(estimate(200), "impact", 4, 1);

        assertTrue(first.newlyFailed());
        assertFalse(first.catastrophic());
        assertFalse(second.newlyFailed());
        assertEquals(0, shortLived.integrity(), 0);
        assertEquals(10, shortLived.maxIntegrity(), 0);
        assertEquals(10, first.damageApplied(), 1e-12);
        assertEquals(90, durable.integrity(), 1e-12);
        assertEquals(10, durableImpact.damageApplied(), 1e-12);
        assertEquals(100, durable.maxIntegrity(), 0);
        assertEquals(99, durable.effectiveYieldStrengthPascals(), 1e-12);
    }

    @Test
    void retainsTheMostRecentActualDamageWhenLaterIntervalsAreHarmless() {
        StructuralIntegrity integrity = new StructuralIntegrity(material(100, 1000, 10, 1_000_000, 1_000_000), 100);

        integrity.applyImpact(estimate(300), "impact from #7", 7, 1);
        double recentDamage = integrity.recentDamage();
        integrity.applyContinuousStress(0, 1, "safe contact", 2);

        assertTrue(recentDamage > 0);
        assertEquals(recentDamage, integrity.recentDamage(), 0);
        assertEquals("impact from #7", integrity.recentDamageSource());
    }

    @Test
    void rejectsExtremeDerivedDamageWithoutChangingIntegrityOrFatigueHistory() {
        StructuralMaterial impactMaterial = new StructuralMaterial(2700, 100, 200, Double.MIN_VALUE, 1000, 1, 1e9, 1000, 10, 0.01, 0.01);
        StructuralIntegrity impactIntegrity = new StructuralIntegrity(impactMaterial, 100);
        String beforeImpact = impactIntegrity.serialize().toString();

        assertThrows(IllegalArgumentException.class, () -> impactIntegrity.applyImpact(estimate(1e100), "extreme impact", 3, 1));

        assertEquals(beforeImpact, impactIntegrity.serialize().toString());

        StructuralMaterial fatigueMaterial = new StructuralMaterial(2700, 100, 200, 1000, 1000, 1, 1, Double.MIN_VALUE, 10, 0.01, 0.01);
        StructuralIntegrity fatigueIntegrity = new StructuralIntegrity(fatigueMaterial, 100);
        String beforeFatigue = fatigueIntegrity.serialize().toString();

        assertThrows(IllegalArgumentException.class, () -> fatigueIntegrity.applyContinuousStress(10, 0.1, "extreme fatigue", 0.1));

        assertEquals(beforeFatigue, fatigueIntegrity.serialize().toString());
    }

    @Test
    void olderStructuralSaveWithoutEventTimesLoadsWithUnsetDiagnosticTimes() {
        StructuralIntegrity integrity = new StructuralIntegrity(material(100, 1000, 10, 1_000_000, 1_000_000), 100);
        integrity.applyImpact(estimate(300), "impact", 7, 1);
        String saved = integrity.serialize().toString();
        saved = removeSerializedLine(saved, "RecentDamageSimulationSeconds:");
        saved = removeSerializedLine(saved, "RecentDamageOtherBodyID:");
        saved = removeSerializedLine(saved, "LastImpactSimulationSeconds:");
        saved = removeSerializedLine(saved, "LastImpactSource:");
        saved = removeSerializedLine(saved, "LastImpactOtherBodyID:");

        StructuralIntegrity restored = StructuralIntegrity.deserialize(SerializationParser.parse(saved));

        assertEquals(-1, restored.recentDamageSimulationSeconds(), 0);
        assertEquals(-1, restored.recentDamageOtherBodyId());
        assertEquals(-1, restored.lastImpactSimulationSeconds(), 0);
        assertEquals("none", restored.lastImpactSource());
        assertEquals(-1, restored.lastImpactOtherBodyId());
        assertEquals(integrity.integrity(), restored.integrity(), 0);
    }

    private static String removeSerializedLine(String serialized, String prefix) {
        int lineStart = serialized.indexOf(prefix);
        if (lineStart < 0 || serialized.indexOf(prefix, lineStart + prefix.length()) >= 0) {
            throw new IllegalArgumentException("Expected exactly one serialized line beginning with " + prefix);
        }
        int lineEnd = serialized.indexOf('\n', lineStart);
        return serialized.substring(0, lineStart) + serialized.substring(lineEnd + 1);
    }

    private static StructuralIntegrity fatigueIntegrity() {
        return new StructuralIntegrity(material(1000, 2000, 10, 100, 10), 1_000_000);
    }

    private static StructuralMaterial material(double yield, double ultimate, double instantaneousResistance, double capacity, double accumulationResistance) {
        return new StructuralMaterial(2700, yield, ultimate, instantaneousResistance, 1000, 1, capacity, accumulationResistance, 10, 0.01, 0.01);
    }

    private static ImpactStressEstimator.Estimate estimate(double stressPascals) {
        return new ImpactStressEstimator.Estimate(0.01, 0.01, stressPascals * 0.01, 0, stressPascals);
    }
}
