package com.angellight.spacegame.physics;

// TODO [DAMAGE-REWORK] Review this code when reworking damage and collision results.

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.angellight.spacegame.IDGenerator;

class MechanicalDamageSystemTest {
    @Test
    void opposingLoadsAccumulateAndDamageDoesNotChangeMomentum() {
        IDGenerator identification = new IDGenerator();
        PhysicsRegistry physics = new PhysicsRegistry(identification);
        PhysicalBody body = new PhysicalBody(identification, 10);
        body.setStructuralIntegrity(new StructuralIntegrity(material(15_000, 1_000_000, 1_000_000, 0.001), 100));
        body.setVelocity(3, 4);
        body.setAngularVelocity(2);
        physics.bodies.add(body);
        MechanicalDamageSystem damage = new MechanicalDamageSystem(physics);

        damage.applyInterval(0, 1, List.of(), List.of(new StructuralLoad(body, 10, 0, "left support"), new StructuralLoad(body, 10, 0, "right support")));

        assertTrue(body.getStructuralIntegrity().integrity() < 95);
        assertTrue(body.getStructuralIntegrity().integrity() > 94.9);
        assertEquals(3, body.getVelocity().x, 0);
        assertEquals(4, body.getVelocity().y, 0);
        assertEquals(2, body.getAngularVelocity(), 0);
    }

    @Test
    void contactLoadAppliesOnlyDuringItsSegmentAndStopsAfterRelease() {
        IDGenerator identification = new IDGenerator();
        PhysicsRegistry physics = new PhysicsRegistry(identification);
        PhysicalBody body = body(identification, new StructuralIntegrity(material(100, 1_000_000, 1_000_000, 1), 100));
        physics.bodies.add(body);
        new MechanicalDamageSystem(physics).applyInterval(0, 1, List.of(), List.of(new StructuralLoad(body, 150, 0, "late contact", 0.5, 1)));

        StructuralIntegrity expected = new StructuralIntegrity(material(100, 1_000_000, 1_000_000, 1), 100);
        expected.applyContinuousStress(0, 0.5, "unloaded", 0.5);
        expected.applyContinuousStress(150, 0.5, "late contact", 1);

        assertEquals(expected.integrity(), body.getStructuralIntegrity().integrity(), 1e-10);
        assertEquals(150, body.getStructuralIntegrity().previousContinuousStressPascals(), 0);
    }

    @Test
    void lateContactDamageMatchesAcrossOneAndOneHundredIntervals() {
        StructuralIntegrity oneInterval = lateContactIntegrity(1);
        StructuralIntegrity oneHundredIntervals = lateContactIntegrity(100);

        assertEquals(oneInterval.integrity(), oneHundredIntervals.integrity(), 1e-10);
        assertEquals(150, oneInterval.previousContinuousStressPascals(), 0);
        assertEquals(oneInterval.previousContinuousStressPascals(), oneHundredIntervals.previousContinuousStressPascals(), 0);
    }

    @Test
    void releasedContactReturnsToUnloadedStressForTheRemainingInterval() {
        IDGenerator identification = new IDGenerator();
        PhysicsRegistry physics = new PhysicsRegistry(identification);
        PhysicalBody body = body(identification, new StructuralIntegrity(material(100, 1_000_000, 1_000_000, 1), 100));
        physics.bodies.add(body);
        new MechanicalDamageSystem(physics).applyInterval(0, 1, List.of(), List.of(new StructuralLoad(body, 150, 0, "released contact", 0, 0.5)));

        assertTrue(body.getStructuralIntegrity().integrity() < 100);
        assertEquals(0, body.getStructuralIntegrity().previousContinuousStressPascals(), 0);
    }

    @Test
    void coincidentSystemImpactsAreGroupedBeforeStructuralDamageIsApplied() {
        double forward = simultaneousImpactIntegrity(false, false);
        double reversed = simultaneousImpactIntegrity(true, true);

        assertEquals(40.5, forward, 1e-12);
        assertEquals(forward, reversed, 0);
    }

    @Test
    void everyImpactIsCountedEvenWhenManyArriveWithinOneDamageInterval() {
        StructuralIntegrity tenImpactIntegrity = integrity();
        StructuralIntegrity thousandImpactIntegrity = integrity();
        IDGenerator identification = new IDGenerator();
        PhysicsRegistry tenPhysics = new PhysicsRegistry(identification);
        PhysicsRegistry thousandPhysics = new PhysicsRegistry(identification);
        PhysicalBody tenBody = body(identification, tenImpactIntegrity);
        PhysicalBody thousandBody = body(identification, thousandImpactIntegrity);
        PhysicalBody target = new PhysicalBody(identification, 1);
        tenPhysics.bodies.add(tenBody);
        tenPhysics.bodies.add(target);
        thousandPhysics.bodies.add(thousandBody);
        thousandPhysics.bodies.add(target);

        new MechanicalDamageSystem(tenPhysics).applyInterval(0, 1, impacts(tenBody, target, 10), List.of());
        new MechanicalDamageSystem(thousandPhysics).applyInterval(0, 1, impacts(thousandBody, target, 1000), List.of());

        assertTrue(thousandImpactIntegrity.integrity() < tenImpactIntegrity.integrity());
        assertEquals(100, thousandImpactIntegrity.accumulatedStressPascals(), 1e-6);
    }

    @Test
    void catastrophicImpactEmitsOneFailureEventForTheComponent() {
        IDGenerator identification = new IDGenerator();
        PhysicsRegistry physics = new PhysicsRegistry(identification);
        PhysicalBody body = new PhysicalBody(identification, 1);
        PhysicalBody target = new PhysicalBody(identification, 1);
        body.setStructuralIntegrity(new StructuralIntegrity(new StructuralMaterial(2700, 10_000, 20_000, 1000, 1000, 1, 1_000_000, 1000, 10, 0.01, 0.01), 100));
        physics.bodies.add(body);
        physics.bodies.add(target);
        MechanicalDamageSystem damage = new MechanicalDamageSystem(physics);
        MechanicalImpact impact = new MechanicalImpact(body, target, 2, 0, 0);

        List<StructuralFailure> first = damage.applyInterval(0, 0.01, List.of(impact), List.of());
        List<StructuralFailure> second = damage.applyInterval(0.01, 0.01, List.of(new MechanicalImpact(body, target, 2, 0, 0)), List.of());

        assertEquals(1, first.size());
        assertTrue(first.get(0).catastrophic());
        assertEquals(body.getID(), first.get(0).bodyId());
        assertTrue(second.isEmpty());
    }

    private static StructuralIntegrity integrity() {
        return new StructuralIntegrity(material(1000, 100, 10, 0.01), 1_000_000);
    }

    private static StructuralIntegrity lateContactIntegrity(int intervals) {
        IDGenerator identification = new IDGenerator();
        PhysicsRegistry physics = new PhysicsRegistry(identification);
        StructuralIntegrity integrity = new StructuralIntegrity(material(100, 1_000_000, 1_000_000, 1), 100);
        PhysicalBody body = body(identification, integrity);
        physics.bodies.add(body);
        MechanicalDamageSystem damage = new MechanicalDamageSystem(physics);
        double intervalSeconds = 1.0 / intervals;
        for (int index = 0; index < intervals; index++) {
            double startSeconds = index * intervalSeconds;
            double endSeconds = startSeconds + intervalSeconds;
            double loadStartSeconds = Math.max(0.5, startSeconds);
            double loadEndSeconds = Math.min(1, endSeconds);
            List<StructuralLoad> loads = loadStartSeconds < loadEndSeconds ? List.of(new StructuralLoad(body, 150, 0, "late contact", loadStartSeconds - startSeconds, loadEndSeconds - startSeconds)) : List.of();
            damage.applyInterval(startSeconds, intervalSeconds, List.of(), loads);
        }
        return integrity;
    }

    private static StructuralMaterial material(double yield, double capacity, double accumulationResistance, double area) {
        return new StructuralMaterial(2700, yield, yield * 2, 100, 1000, 1, capacity, accumulationResistance, 10, 0.01, area);
    }

    private static PhysicalBody body(IDGenerator identification, StructuralIntegrity integrity) {
        PhysicalBody body = new PhysicalBody(identification, 1);
        body.setStructuralIntegrity(integrity);
        return body;
    }

    private static List<MechanicalImpact> impacts(PhysicalBody body, PhysicalBody target, int count) {
        List<MechanicalImpact> impacts = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            impacts.add(new MechanicalImpact(body, target, 0.002, 0, index / (double) count));
        }
        return impacts;
    }

    private static double simultaneousImpactIntegrity(boolean reverseRegistry, boolean reverseImpacts) {
        IDGenerator identification = new IDGenerator();
        PhysicsRegistry physics = new PhysicsRegistry(identification);
        PhysicalBody first = new PhysicalBody(identification, 1);
        PhysicalBody middle = body(identification, new StructuralIntegrity(new StructuralMaterial(2700, 100, 1000, 20, 1000, 1000, 1e9, 1000, 10, 1, 1), 100));
        PhysicalBody last = new PhysicalBody(identification, 1);
        if (reverseRegistry) {
            physics.bodies.add(last);
            physics.bodies.add(middle);
            physics.bodies.add(first);
        } else {
            physics.bodies.add(first);
            physics.bodies.add(middle);
            physics.bodies.add(last);
        }
        MechanicalImpact heavy = new MechanicalImpact(first, middle, 990, 0, 0.5);
        MechanicalImpact light = new MechanicalImpact(last, middle, 400, 0, 0.5);
        List<MechanicalImpact> impacts = reverseImpacts ? List.of(light, heavy) : List.of(heavy, light);
        new MechanicalDamageSystem(physics).applyInterval(0, 1, impacts, List.of());
        return middle.getStructuralIntegrity().integrity();
    }
}
