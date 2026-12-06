package com.angellight.spacegame.physics;

import java.lang.management.ManagementFactory;
import java.util.Arrays;
import java.util.Locale;
import java.util.Map;
import com.angellight.spacegame.GameInitializer;
import com.angellight.spacegame.GameSimulation;
import com.angellight.spacegame.GameState;
import com.angellight.spacegame.math.Angle2D;
import com.angellight.spacegame.ship.SpaceShip;
import com.angellight.spacegame.world.SimulationEnvironment;

/** Repeatable surface equilibria measured through the production pipeline, without scheduling or rendering overhead. */
public final class RestingContactBenchmark {
    private static final double DT = 1d / 240;

    private RestingContactBenchmark() { }

    public static void main(String[] args) {
        int ticks = args.length > 0 ? Integer.parseInt(args[0]) : 240;
        int[] steps = args.length > 1 ? new int[] {Integer.parseInt(args[1])} : new int[] {1, 10, 100, 1000};
        if (ticks < 1 || steps[0] < 1) {
            throw new IllegalArgumentException("Ticks and subdivisions must be positive");
        }
        System.out.println("scene ships substeps ticks mean_ms p95_ms max_ms physics_capacity_tps cpu_ms_per_sim_s checks events accepted rejected max_relative_speed max_spin_error momentum_error force_evaluations sweep_caps constraint_iterations static_trials kinetic_trials trial_mode_changes contact_begins separations final_relative_speed final_spin_error");
        for (String scene : new String[] {"sparse", "static-no-friction", "static-friction", "rotating-no-friction", "rotating-friction", "wreck-flight"}) {
            if (args.length > 2 && !scene.equals(args[2])) {
                continue;
            }
            for (int count : new int[] {1, 4, 8}) {
                if (args.length > 3 && count != Integer.parseInt(args[3])) {
                    continue;
                }
                for (int substeps : steps) run(scene, count, substeps, ticks);
            }
        }
    }

    private static void run(String scene, int count, int substeps, int ticks) {
        GameState state = create(scene, count);
        GameSimulation simulation = new GameSimulation(state);
        for (int tick = 0; tick < 2; tick++) simulation.advance(DT, substeps, Map.of());
        double[] times = new double[ticks];
        long checks = 0, events = 0, accepted = 0, rejected = 0;
        long evaluations = 0, caps = 0, iterations = 0, sticking = 0, sliding = 0, transitions = 0, begins = 0, separations = 0;
        double maximumSpeed = 0, maximumSpin = 0;
        double finalSpeed = 0, finalSpin = 0;
        double[] initialMomentum = momentum(state);
        long cpu = cpu();
        for (int tick = 0; tick < ticks; tick++) {
            long start = System.nanoTime();
            simulation.advance(DT, substeps, Map.of());
            times[tick] = (System.nanoTime() - start) / 1e6;
            var work = simulation.collisionWork();
            checks += work.trajectoryChecks();
            events += work.events();
            accepted += work.numericalSegments();
            rejected += work.rejectedSegments();
            evaluations += work.forceEvaluations();
            caps += work.sweepLimitHits();
            iterations += work.constraintIterations();
            sticking += work.staticFrictionTrials();
            sliding += work.kineticFrictionTrials();
            transitions += work.frictionTransitions();
            begins += work.contactBegins();
            separations += work.separations();
            finalSpeed = finalSpin = 0;
            if (!scene.equals("sparse")) {
                PhysicalBody planet = state.physics.bodies.get(0);
                var position = planet.getPosition();
                var velocity = planet.getVelocity();
                for (SpaceShip ship : state.spacecraft) {
                    var p = ship.physicalBody.getPosition();
                    var v = ship.physicalBody.getVelocity();
                    if (Math.hypot(p.x - position.x, p.y - position.y) > planet.getCollider().getRadius() + 10) {
                        continue;
                    }
                    double omega = planet.getAngularVelocity();
                    finalSpeed = Math.max(finalSpeed, Math.hypot(v.x - velocity.x + omega * (p.y - position.y), v.y - velocity.y - omega * (p.x - position.x)));
                    finalSpin = Math.max(finalSpin, Math.abs(ship.physicalBody.getAngularVelocity() - omega));
                    maximumSpeed = Math.max(maximumSpeed, finalSpeed);
                    maximumSpin = Math.max(maximumSpin, finalSpin);
                }
            }
        }
        cpu = cpu() - cpu;
        double[] finalMomentum = momentum(state);
        double momentumError = Math.hypot(finalMomentum[0] - initialMomentum[0], finalMomentum[1] - initialMomentum[1]);
        double average = Arrays.stream(times).average().orElseThrow();
        Arrays.sort(times);
        System.out.printf(Locale.ROOT, "%s %d %d %d %.6f %.6f %.6f %.2f %.3f %d %d %d %d %.9g %.9g %.9g %d %d %d %d %d %d %d %d %.9g %.9g%n", scene, count, substeps, ticks, average, times[(int) Math.floor((ticks - 1) * 0.95)], times[ticks - 1], 1000 / average, cpu / 1e6 / (ticks * DT), checks, events, accepted, rejected, maximumSpeed, maximumSpin, momentumError, evaluations, caps, iterations, sticking, sliding, transitions, begins, separations, finalSpeed, finalSpin);
    }

    static GameState create(String scene, int count) {
        boolean sparse = scene.equals("sparse");
        GameState state = GameInitializer.create(sparse ? SimulationEnvironment.EMPTY_SPACE : SimulationEnvironment.SINGLE_PLANET);
        for (int i = 1; i < count; i++) state.addPlayer(state.identification.nextID(), new SpaceShip(state.identification, state.physics));
        PhysicalBody planet = sparse ? null : state.physics.bodies.get(0);
        double omega = scene.startsWith("rotating") || scene.equals("wreck-flight") ? 2 * Math.PI / 86400 : 0;
        if (planet != null) {
            planet.setAngularVelocity(omega);
            if (scene.endsWith("no-friction")) {
                planet.getCollider().setFriction(0, 0);
            }
        }
        int index = 0;
        for (SpaceShip ship : state.spacecraft) {
            PhysicalBody body = ship.physicalBody;
            body.setReferenceFrame(sparse ? ReferenceFrame.universe() : planet.getCoordinateFrame());
            if (sparse) {
                body.setPosition(index++ * 10000, 0);
                body.setVelocity(0, 0);
                continue;
            }
            double angle = index++ * 2 * Math.PI / count;
            double radius = planet.getCollider().getRadius() + body.getCollider().getGeometry().support(-1, 0) + body.getCenterOfMass().x();
            if (scene.equals("wreck-flight")) {
                body.getCollider().fail();
                ship.becomeWreck();
            }
            body.setHeading(new Angle2D(angle));
            body.setAngularVelocity(omega);
            body.setPosition(radius * Math.cos(angle), radius * Math.sin(angle));
            body.setVelocity(-omega * radius * Math.sin(angle), omega * radius * Math.cos(angle));
        }
        if (scene.equals("wreck-flight")) {
            SpaceShip flying = new SpaceShip(state.identification, state.physics);
            state.addPlayer(state.identification.nextID(), flying);
            flying.physicalBody.setPosition(0, planet.getCollider().getRadius() + 10000);
            flying.physicalBody.setVelocity(100, 0);
        }
        return state;
    }

    private static double[] momentum(GameState state) {
        double[] result = new double[2];
        for (PhysicalBody body : state.physics.bodies) {
            var velocity = body.getVelocity();
            result[0] += body.getMass() * velocity.x;
            result[1] += body.getMass() * velocity.y;
        }
        return result;
    }

    private static long cpu() {
        var meter = ManagementFactory.getThreadMXBean();
        return meter.isCurrentThreadCpuTimeSupported() ? meter.getCurrentThreadCpuTime() : 0;
    }
}
