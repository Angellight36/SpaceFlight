package com.angellight.spacegame.physics;

import java.util.Locale;

import com.angellight.spacegame.GameSimulation;
import com.angellight.spacegame.GameState;
import com.angellight.spacegame.world.BodyFactory;
import com.angellight.spacegame.world.SimulationEnvironment;

/** Measures gravity integration cost as the physical body count and subdivision count change. */
public final class SimulationScaleBenchmark {
    private static final double UPDATE_SECONDS = 1d / 240;

    private SimulationScaleBenchmark() { }

    public static void main(String[] args) {
        int updates = args.length == 0 ? 8 : Integer.parseInt(args[0]);
        System.out.println("bodies substeps updates elapsed_tps elapsed_ms_per_update elapsed_ms_per_simulated_second");
        for (int count : new int[] {1, 8, 32, 64}) {
            for (int substeps : new int[] {1, 10, 100}) {
                measure(count, substeps, updates);
            }
        }
    }

    private static void measure(int count, int substeps, int updates) {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        for (int index = 0; index < count; index++) {
            BodyFactory.asteroid(state.identification).mass(1e8).radius(1).position(index * 1e7, (index % 2) * 1e7, 0).spawn(state.universe);
        }
        GameSimulation simulation = new GameSimulation(state);
        for (int index = 0; index < 2; index++) {
            simulation.advance(UPDATE_SECONDS, substeps);
        }
        long wallStart = System.nanoTime();
        for (int index = 0; index < updates; index++) {
            simulation.advance(UPDATE_SECONDS, substeps);
        }
        long wallNanos = System.nanoTime() - wallStart;
        double millisecondsPerUpdate = wallNanos / (double) updates / 1_000_000;
        double updatesPerSecond = updates * 1_000_000_000d / wallNanos;
        System.out.printf(Locale.ROOT, "%d %d %d %.2f %.4f %.4f%n", count, substeps, updates, updatesPerSecond, millisecondsPerUpdate, millisecondsPerUpdate / UPDATE_SECONDS);
    }
}
