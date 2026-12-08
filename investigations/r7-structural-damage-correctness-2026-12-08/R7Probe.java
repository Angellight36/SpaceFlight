package com.angellight.spacegame.physics;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;

import com.angellight.spacegame.GameInitializer;
import com.angellight.spacegame.GameSimulation;
import com.angellight.spacegame.GameState;
import com.angellight.spacegame.IDGenerator;
import com.angellight.spacegame.combat.Projectile;
import com.angellight.spacegame.combat.StarterProjectileLauncher;
import com.angellight.spacegame.math.Angle2D;
import com.angellight.spacegame.serialization.SerializationParser;
import com.angellight.spacegame.ship.SpaceShip;
import com.angellight.spacegame.ship.SpaceShipIntent;
import com.angellight.spacegame.world.SimulationEnvironment;

public final class R7Probe {
    public static void main(String[] args) {
        probeContact(1);
        probeContact(100);
        probeStrength(1);
        probeStrength(100);
        probeRamp(1);
        probeRamp(100);
        probeImpactOrder(990, 400);
        probeImpactOrder(400, 990);
        probeSimultaneous(false);
        probeSimultaneous(true);
        probeManyImpacts(10);
        probeManyImpacts(1000);
        probeManyImpacts(3000);
        probeExpiry();
        probeSum();
        probePracticalSum();
        probeDenseResidual();
        probeThrust();
        probeThrustAfterFailure(1);
        probeThrustAfterFailure(20);
        probeProjectile(1, false);
        probeProjectile(1, true);
        probeProjectile(20, true);
    }

    private static StructuralMaterial material(double yield, double ultimate, double instant, double sustained, double threshold, double capacity, double resistance) {
        return new StructuralMaterial(2700, yield, ultimate, instant, sustained, threshold, capacity, resistance, 10, 1, 1);
    }

    private static ImpactStressEstimator.Estimate estimate(double stress) {
        return new ImpactStressEstimator.Estimate(1, 1, stress, 0, stress);
    }

    private static void probeContact(int steps) {
        IDGenerator ids = new IDGenerator();
        PhysicsRegistry physics = new PhysicsRegistry(ids);
        PhysicalBody moving = circle(ids, 1, -3, 0, 1);
        PhysicalBody support = circle(ids, 1000, 0, 0, 1);
        moving.setVelocity(2, 0);
        moving.setStructuralIntegrity(new StructuralIntegrity(material(4, 1000, 1e9, 1, 100, 1e5, 1e9), 100));
        physics.bodies.add(moving);
        physics.bodies.add(support);
        RigidCollisionAdvancer advancer = new RigidCollisionAdvancer(physics);
        MechanicalDamageSystem damage = new MechanicalDamageSystem(physics);
        double dt = 1.0 / steps;
        double firstImpact = Double.NaN;
        for (int step = 0; step < steps; step++) {
            moving.addForce(8, 0);
            advancer.advance(dt);
            List<MechanicalImpact> impacts = advancer.drainMechanicalImpacts();
            if (Double.isNaN(firstImpact) && !impacts.isEmpty()) {
                firstImpact = step * dt + impacts.get(0).timeOffsetSeconds();
            }
            damage.applyInterval(step * dt, dt, impacts, advancer.structuralLoads());
        }
        System.out.printf("contact steps=%d firstImpact=%.9f integrity=%.9f vx=%.9f%n", steps, firstImpact, moving.getStructuralIntegrity().integrity(), moving.getVelocity().x);
    }

    private static void probeStrength(int steps) {
        StructuralIntegrity integrity = new StructuralIntegrity(material(100, 200, 1e9, 1, 1000, 1000, 1e9), 100);
        for (int step = 0; step < steps; step++) {
            integrity.applyContinuousStress(150, 1.0 / steps, "fixed load", (step + 1.0) / steps);
        }
        System.out.printf("weakening steps=%d integrity=%.9f ultimate=%.9f failureTime=%.9f catastrophic=%s%n", steps, integrity.integrity(), integrity.effectiveUltimateStrengthPascals(), integrity.failureSimulationSeconds(), integrity.catastrophicFailure());
    }

    private static void probeRamp(int steps) {
        StructuralIntegrity integrity = new StructuralIntegrity(material(100, 200, 1e9, 1, 10, 50, 10), 100);
        integrity.applyContinuousStress(0, 0, "ramp", 0);
        for (int step = 1; step <= steps; step++) {
            integrity.applyContinuousStress(80.0 * step / steps, 1.0 / steps, "ramp", (double) step / steps);
            integrity.advanceAccumulationTime(1.0 / steps);
        }
        System.out.printf("ramp steps=%d integrity=%.9f accumulated=%.9f%n", steps, integrity.integrity(), integrity.accumulatedStressPascals());
    }

    private static void probeImpactOrder(double first, double second) {
        StructuralIntegrity integrity = new StructuralIntegrity(material(100, 1000, 20, 1, 1000, 1000, 1e9), 100);
        integrity.applyImpact(estimate(first), "first", 1, 0);
        integrity.applyImpact(estimate(second), "second", 2, 0);
        System.out.printf("same time order=%.0f,%.0f integrity=%.9f catastrophic=%s%n", first, second, integrity.integrity(), integrity.catastrophicFailure());
    }

    private static void probeSimultaneous(boolean reverse) {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        PhysicalBody left = circle(state.identification, 1, -1, 0, 0.5);
        PhysicalBody middle = circle(state.identification, 1, 0, 0, 0.5);
        PhysicalBody right = circle(state.identification, 1, 1, 0, 0.5);
        middle.setStructuralIntegrity(new StructuralIntegrity(material(100, 1000, 20, 1, 1000, 1000, 1e9), 100));
        left.setVelocity(1430, 0);
        right.setVelocity(-110, 0);
        state.physics.bodies.add(reverse ? right : left);
        state.physics.bodies.add(middle);
        state.physics.bodies.add(reverse ? left : right);
        GameSimulation simulation = new GameSimulation(state);
        simulation.step(0.001, Map.of());
        System.out.printf("physical simultaneous reverse=%s collisions=%d middleVx=%.9f integrity=%.9f catastrophic=%s lastImpactPascals=%.9f%n", reverse, simulation.rigidCollisionAdvance().impactsApplied(), middle.getVelocity().x, middle.getStructuralIntegrity().integrity(), middle.getStructuralIntegrity().catastrophicFailure(), middle.getStructuralIntegrity().estimatedImpactStressPascals());
    }

    private static void probeManyImpacts(int count) {
        IDGenerator ids = new IDGenerator();
        PhysicsRegistry physics = new PhysicsRegistry(ids);
        PhysicalBody target = new PhysicalBody(ids, 1);
        PhysicalBody other = new PhysicalBody(ids, 1);
        StructuralIntegrity integrity = new StructuralIntegrity(material(100000, 200000, 1000, 1000, 1, 100, 10), 1000000);
        target.setStructuralIntegrity(integrity);
        physics.bodies.add(target);
        physics.bodies.add(other);
        MechanicalDamageSystem damage = new MechanicalDamageSystem(physics);
        List<MechanicalImpact> impacts = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            impacts.add(new MechanicalImpact(target, other, 20, 0, i / (double) count));
        }
        damage.applyInterval(0, 1, impacts, List.of());
        double points = 1000000 - integrity.integrity();
        damage.applyInterval(1, 1, List.of(), List.of());
        System.out.printf("impacts count=%d loss=%.9f afterEmptyInterval=%.9f cached=%.9f%n", count, points, 1000000 - integrity.integrity(), integrity.accumulatedStressPascals());
    }

    private static void probeExpiry() {
        StructuralIntegrity integrity = new StructuralIntegrity(material(1000, 2000, 10, 1000, 1, 100, 10), 100);
        integrity.advanceAccumulationTime(0.099);
        integrity.applyImpact(estimate(60), "early", 1, 0.099);
        integrity.advanceAccumulationTime(9.902);
        double cached = integrity.accumulatedStressPascals();
        integrity.applyImpact(estimate(60), "late", 2, 10.001);
        System.out.printf("expiry age=9.902 cachedBeforeSecond=%s integrityAfterSecond=%s%n", cached, integrity.integrity());
    }

    private static void probeSum() {
        StructuralIntegrity integrity = new StructuralIntegrity(material(1e18, 1e18, 1000, 1000, 0, 1e17, 1e9), 100);
        integrity.applyImpact(estimate(1e16), "large", 1, 0);
        integrity.advanceAccumulationTime(0.101);
        integrity.applyImpact(estimate(1), "small", 2, 0.101);
        integrity.advanceAccumulationTime(9.9);
        saveRoundtrip("scale", integrity);
    }

    private static void probePracticalSum() {
        StructuralIntegrity integrity = new StructuralIntegrity(StructuralMaterials.STARTER_SPACECRAFT, 1e6);
        Random random = new Random(8);
        for (int index = 0; index < 10000; index++) {
            integrity.applyImpact(estimate(10000 + 10000 * random.nextDouble()), "impact", 1, index * 0.001);
            integrity.advanceAccumulationTime(0.001);
        }
        for (int index = 0; index < 100; index++) {
            integrity.advanceAccumulationTime(0.1);
        }
        saveRoundtrip("ordinary Pa scale", integrity);
    }

    private static void probeDenseResidual() {
        StructuralIntegrity integrity = new StructuralIntegrity(StructuralMaterials.STARTER_SPACECRAFT, 1e6);
        integrity.applyImpact(estimate(100000), "cap", 1, 0);
        integrity.advanceAccumulationTime(0.101);
        for (int index = 0; index < 3000; index++) {
            integrity.applyImpact(estimate(Math.nextUp(10000.0)), "small", 2, 0.101);
        }
        integrity.advanceAccumulationTime(9.9);
        saveRoundtrip("starter material dense residual", integrity);
    }

    private static void saveRoundtrip(String name, StructuralIntegrity integrity) {
        var tree = SerializationParser.parse(integrity.serialize().toString());
        double bucketSum = 0;
        for (int index = 0; index < 100; index++) {
            bucketSum += tree.get("StressBucket" + index).asDouble();
        }
        String result;
        try {
            StructuralIntegrity.deserialize(tree);
            result = "ok";
        } catch (IllegalArgumentException invalid) {
            result = invalid.getMessage();
        }
        System.out.printf("cache %s cached=%.15g actual=%.15g roundtrip=%s%n", name, integrity.accumulatedStressPascals(), bucketSum, result);
    }

    private static void probeThrust() {
        for (double heading : new double[] {0, Math.PI / 2}) {
            GameState state = GameInitializer.create(SimulationEnvironment.EMPTY_SPACE);
            SpaceShip ship = state.getFirstPlayer().spacecraft();
            ship.physicalBody.setHeading(new Angle2D(heading));
            ship.updateForces(new SpaceShipIntent(1, heading));
            System.out.printf("thrust heading=%.6f force=%.6f physicalNetTorque=%.6f damageTorque=%.6f%n", heading, ship.getPreparedStructuralLoad().forceMagnitudeNewtons(), ship.physicalBody.getAccumulatedTorque(), ship.getPreparedStructuralLoad().torqueMagnitudeNewtonMeters());
        }
    }

    private static void probeThrustAfterFailure(int steps) {
        GameState state = GameInitializer.create(SimulationEnvironment.EMPTY_SPACE);
        GameState.Player player = state.getFirstPlayer();
        SpaceShip ship = player.spacecraft();
        ship.physicalBody.setStructuralIntegrity(new StructuralIntegrity(material(1, 2, 1, 1, 0, 1e9, 1e9), 100));
        new GameSimulation(state).advance(0.2, steps, Map.of(player.id(), new SpaceShipIntent(1, 0)));
        System.out.printf("thrust failure steps=%d failed=%s reportedTime=%.6f vx=%.6f%n", steps, ship.isWreck(), ship.physicalBody.getStructuralIntegrity().failureSimulationSeconds(), ship.physicalBody.getVelocity().x);
    }

    private static void probeProjectile(int steps, boolean multiple) {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        SpaceShip launcher = new SpaceShip(state.identification, state.physics);
        Projectile projectile = StarterProjectileLauncher.fire(state, launcher);
        PhysicalBody bullet = projectile.getPhysicalBody();
        bullet.setPosition(-2, 0);
        bullet.setVelocity(300, 0);
        PhysicalBody first = multiple ? circle(state.identification, 0.01, 0, 0.15, 0.2) : circle(state.identification, 1, 0, 0, 0.5);
        state.physics.bodies.add(first);
        PhysicalBody second = multiple ? circle(state.identification, 1, 2, -0.3, 0.3) : null;
        if (multiple) {
            bullet.setStructuralIntegrity(new StructuralIntegrity(material(0.1, 0.2, 1, 1, 0, 1e9, 1e9), 10));
            state.physics.bodies.add(second);
        }
        GameSimulation simulation = new GameSimulation(state);
        simulation.advance(0.02, steps, Map.of());
        System.out.printf("projectile multiple=%s steps=%d failure=%s time=%.9f count=%d events=%d survivorPx=%.9f removedPx=%.9f secondVx=%.9f%n", multiple, steps, bullet.getStructuralIntegrity().failed(), bullet.getStructuralIntegrity().failureSimulationSeconds(), state.projectileCount(), simulation.rigidCollisionAdvance().impactsApplied(), first.getMass() * first.getVelocity().x + (second == null ? 0 : second.getMass() * second.getVelocity().x), bullet.getMass() * bullet.getVelocity().x, second == null ? 0 : second.getVelocity().x);
    }

    private static PhysicalBody circle(IDGenerator ids, double mass, double x, double y, double radius) {
        PhysicalBody body = new PhysicalBody(ids, mass);
        body.setCollider(new CircleCollider(radius, 0, 0));
        body.setPosition(x, y);
        return body;
    }
}
