package com.angellight.spacegame.physics;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import com.angellight.spacegame.GameInitializer;
import com.angellight.spacegame.GameSimulation;
import com.angellight.spacegame.GameState;
import com.angellight.spacegame.IdentityRegistry;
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
            for (int index = 0; index < result.positions().size(); index++) {
                positionError = Math.max(positionError, distance(result.positions().get(index), reference.positions().get(index)));
                velocityError = Math.max(velocityError, distance(result.velocities().get(index), reference.velocities().get(index)));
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
                for (int index = 0; index < result.positions().size(); index++) {
                    positionError = Math.max(positionError, distance(result.positions().get(index), warpReference.positions().get(index)));
                    velocityError = Math.max(velocityError, distance(result.velocities().get(index), warpReference.velocities().get(index)));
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
        for (int update = 0; update < updates; update++) simulation.advance(UPDATE_SECONDS, substeps);
        long elapsed = System.nanoTime() - start;
        List<InertialState> finalStates = inertialStates(state);
        Vec2 finalMomentum = momentum(finalStates);
        double momentumScale = momentumScale(finalStates);
        return result(substeps, elapsed, finalStates, (energy(finalStates) - initialEnergy) / Math.max(1, Math.abs(initialEnergy)), distance(finalMomentum, initialMomentum) / Math.max(1, momentumScale));
    }

    private static Result runInterval(double duration, int substeps) {
        GameState state = GameInitializer.createWorld(SimulationEnvironment.SOLAR_SYSTEM);
        double initialEnergy = energy(state);
        Vec2 initialMomentum = momentum(state);
        GameSimulation simulation = new GameSimulation(state);
        long start = System.nanoTime();
        simulation.advance(duration, substeps);
        long elapsed = System.nanoTime() - start;
        List<InertialState> finalStates = inertialStates(state);
        Vec2 finalMomentum = momentum(finalStates);
        double momentumScale = momentumScale(finalStates);
        return result(substeps, elapsed, finalStates, (energy(finalStates) - initialEnergy) / Math.max(1, Math.abs(initialEnergy)), distance(finalMomentum, initialMomentum) / Math.max(1, momentumScale));
    }

    private static Result result(int substeps, long elapsed, List<InertialState> states, double energyDrift, double momentumError) {
        List<Vec2> positions = new ArrayList<>();
        List<Vec2> velocities = new ArrayList<>();
        for (InertialState state : states) {
            positions.add(state.position());
            velocities.add(state.velocity());
        }
        return new Result(substeps, elapsed, List.copyOf(positions), List.copyOf(velocities), energyDrift, momentumError);
    }

    private static double energy(GameState state) {
        return energy(inertialStates(state));
    }

    private static double energy(List<InertialState> states) {
        double total = 0;
        for (int firstIndex = 0; firstIndex < states.size(); firstIndex++) {
            InertialState first = states.get(firstIndex);
            Vec2 velocity = first.velocity();
            total += 0.5 * first.body().getMass() * (velocity.x * velocity.x + velocity.y * velocity.y);
            for (int secondIndex = firstIndex + 1; secondIndex < states.size(); secondIndex++) {
                InertialState second = states.get(secondIndex);
                double separation = distance(first.position(), second.position());
                total -= Constants.GravitationalConstant * first.body().getGravitationalMass() * second.body().getGravitationalMass() / separation;
            }
        }
        return total;
    }

    private static Vec2 momentum(GameState state) {
        return momentum(inertialStates(state));
    }

    private static Vec2 momentum(List<InertialState> states) {
        Vec2 total = new Vec2(0, 0);
        for (InertialState state : states) {
            Vec2 velocity = state.velocity();
            total.x += state.body().getMass() * velocity.x;
            total.y += state.body().getMass() * velocity.y;
        }
        return total;
    }

    private static double momentumScale(List<InertialState> states) {
        double total = 0;
        for (InertialState state : states) {
            total += state.body().getMass() * Math.hypot(state.velocity().x, state.velocity().y);
        }
        return total;
    }

    private static List<InertialState> inertialStates(GameState state) {
        List<InertialState> result = new ArrayList<>();
        for (PhysicalBody body : state.physics) {
            result.add(inertialState(body, state.identities));
        }
        return result;
    }

    private static InertialState inertialState(PhysicalBody body, IdentityRegistry identities) {
        List<ImmutableReferenceFrame> path = ReferenceFrameTransform.pathToRoot(body, identities);
        ImmutableReferenceFrame root = path.get(path.size() - 1);
        ImmutableReferenceFrame parent = identities.require(body.getParentID(), ImmutableReferenceFrame.class);
        Vec2 position = body.getCenterOfMassPosition();
        Vec2 velocity = body.getCenterOfMassVelocity();
        Vec2 worldPosition = ReferenceFrameTransform.transformPosition(parent, root, position, identities);
        Vec2 worldVelocity = ReferenceFrameTransform.transformVelocity(parent, root, position, velocity, identities);
        return new InertialState(body, worldPosition, worldVelocity);
    }

    private static double distance(Vec2 first, Vec2 second) { return Math.hypot(first.x - second.x, first.y - second.y); }

    private record InertialState(PhysicalBody body, Vec2 position, Vec2 velocity) { }
    private record Result(int substeps, long elapsedNanos, List<Vec2> positions, List<Vec2> velocities, double energyDrift, double momentumError) { }
}
