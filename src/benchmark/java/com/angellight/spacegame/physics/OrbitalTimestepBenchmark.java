package com.angellight.spacegame.physics;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.angellight.spacegame.GameInitializer;
import com.angellight.spacegame.GameSimulation;
import com.angellight.spacegame.GameState;
import com.angellight.spacegame.math.Vec2;
import com.angellight.spacegame.world.SimulationEnvironment;

/** Compares starter-system drift across subdivisions; arguments select simulated seconds and maximum subdivisions. */
public final class OrbitalTimestepBenchmark {
    private static final int OUTER_UPDATES = 240;
    private static final double UPDATE_SECONDS = 1d / OUTER_UPDATES;

    private OrbitalTimestepBenchmark() { }

    public static void main(String[] args) {
        int seconds = args.length == 0 ? 1 : Integer.parseInt(args[0]);
        int maximum = args.length < 2 ? 1000 : Integer.parseInt(args[1]);
        if (seconds < 1 || maximum < 1) {
            throw new IllegalArgumentException("Duration and maximum subdivisions must be positive");
        }
        int updates = Math.multiplyExact(seconds, OUTER_UPDATES);
        List<Result> results = new ArrayList<>();
        for (int substeps : new int[] {1, 4, 10, 20, 100, 1000}) if (substeps <= maximum) {
            results.add(run(substeps, updates));
        }
        Result reference = results.get(results.size() - 1);
        System.out.println("substeps elapsed_ms updates_per_second max_position_error_m max_velocity_error_m relative_energy_drift relative_momentum_error");
        for (Result result : results) {
            double positionError = 0;
            double velocityError = 0;
            for (int i = 0; i < result.positions().size(); i++) {
                positionError = Math.max(positionError, distance(result.positions().get(i), reference.positions().get(i)));
                velocityError = Math.max(velocityError, distance(result.velocities().get(i), reference.velocities().get(i)));
            }
            double tps = updates * 1_000_000_000d / result.elapsedNanos();
            System.out.printf(Locale.ROOT, "%d %.3f %.2f %.9g %.9g %.9g %.9g%n", result.substeps(), result.elapsedNanos() / 1_000_000d, tps, positionError, velocityError, result.energyDrift(), result.momentumError());
        }
        System.out.println("warp substeps interval_seconds elapsed_ms max_position_error_m max_velocity_error_m relative_energy_drift");
        for (int warp : new int[] {1, 100, 1000}) {
            double duration = warp / (double) OUTER_UPDATES;
            List<Result> warpResults = new ArrayList<>();
            for (int substeps : new int[] {1, 10, 100, 1000}) warpResults.add(runInterval(duration, substeps));
            Result warpReference = warpResults.get(warpResults.size() - 1);
            for (Result result : warpResults) {
                double positionError = 0;
                double velocityError = 0;
                for (int i = 0; i < result.positions().size(); i++) {
                    positionError = Math.max(positionError, distance(result.positions().get(i), warpReference.positions().get(i)));
                    velocityError = Math.max(velocityError, distance(result.velocities().get(i), warpReference.velocities().get(i)));
                }
                System.out.printf(Locale.ROOT, "%d %d %.9g %.3f %.9g %.9g %.9g%n", warp, result.substeps(), duration / result.substeps(), result.elapsedNanos() / 1_000_000d, positionError, velocityError, result.energyDrift());
            }
        }
    }

    private static Result run(int substeps, int updates) {
        GameState state = GameInitializer.createWorld(SimulationEnvironment.SOLAR_SYSTEM);
        double initialEnergy = energy(state);
        Vec2 initialMomentum = momentum(state);
        GameSimulation simulation = new GameSimulation(state);
        long start = System.nanoTime();
        for (int update = 0; update < updates; update++) simulation.advance(UPDATE_SECONDS, substeps, Map.of());
        long elapsed = System.nanoTime() - start;
        List<Vec2> positions = new ArrayList<>();
        List<Vec2> velocities = new ArrayList<>();
        for (PhysicalBody body : state.physics.bodies) {
            positions.add(body.getPosition());
            velocities.add(body.getVelocity());
        }
        Vec2 finalMomentum = momentum(state);
        double momentumScale = 0;
        for (PhysicalBody body : state.physics.bodies) {
            Vec2 velocity = body.getVelocity();
            momentumScale += body.getMass() * Math.hypot(velocity.x, velocity.y);
        }
        return new Result(substeps, elapsed, List.copyOf(positions), List.copyOf(velocities), (energy(state) - initialEnergy) / Math.max(1, Math.abs(initialEnergy)), distance(finalMomentum, initialMomentum) / Math.max(1, momentumScale));
    }

    private static Result runInterval(double duration, int substeps) {
        GameState state = GameInitializer.createWorld(SimulationEnvironment.SOLAR_SYSTEM);
        double initialEnergy = energy(state);
        Vec2 initialMomentum = momentum(state);
        GameSimulation simulation = new GameSimulation(state);
        long start = System.nanoTime();
        simulation.advance(duration, substeps, Map.of());
        long elapsed = System.nanoTime() - start;
        List<Vec2> positions = new ArrayList<>();
        List<Vec2> velocities = new ArrayList<>();
        for (PhysicalBody body : state.physics.bodies) {
            positions.add(body.getPosition());
            velocities.add(body.getVelocity());
        }
        Vec2 finalMomentum = momentum(state);
        double momentumScale = 0;
        for (PhysicalBody body : state.physics.bodies) {
            Vec2 velocity = body.getVelocity();
            momentumScale += body.getMass() * Math.hypot(velocity.x, velocity.y);
        }
        return new Result(substeps, elapsed, List.copyOf(positions), List.copyOf(velocities), (energy(state) - initialEnergy) / Math.max(1, Math.abs(initialEnergy)), distance(finalMomentum, initialMomentum) / Math.max(1, momentumScale));
    }

    private static double energy(GameState state) {
        double total = 0;
        for (int i = 0; i < state.physics.bodies.size(); i++) {
            PhysicalBody first = state.physics.bodies.get(i);
            Vec2 velocity = first.getVelocity();
            total += 0.5 * first.getMass() * (velocity.x * velocity.x + velocity.y * velocity.y);
            for (int j = i + 1; j < state.physics.bodies.size(); j++) {
                PhysicalBody second = state.physics.bodies.get(j);
                double distance = distance(first.getPosition(), second.getPosition());
                total -= Constants.GravitationalConstant * first.getGravitationalMass() * second.getGravitationalMass() / distance;
            }
        }
        return total;
    }

    private static Vec2 momentum(GameState state) {
        Vec2 total = new Vec2(0, 0);
        for (PhysicalBody body : state.physics.bodies) {
            Vec2 velocity = body.getVelocity();
            total.x += body.getMass() * velocity.x;
            total.y += body.getMass() * velocity.y;
        }
        return total;
    }

    private static double distance(Vec2 first, Vec2 second) { return Math.hypot(first.x - second.x, first.y - second.y); }

    private record Result(int substeps, long elapsedNanos, List<Vec2> positions, List<Vec2> velocities, double energyDrift, double momentumError) { }
}
