package com.angellight.spacegame;

import java.util.Map;
import com.angellight.spacegame.math.Vec2;
import com.angellight.spacegame.ship.SpaceShipIntent;
import com.angellight.spacegame.world.SimulationEnvironment;

/** Test-only process entry proving core execution without constructing input devices, a render registry, snapshots or a desktop host. */
public final class GameSimulationHeadlessProbe {
    private GameSimulationHeadlessProbe() { }

    public static void main(String[] arguments) {
        if (!Boolean.getBoolean("java.awt.headless")) {
            throw new IllegalStateException("Probe requires headless mode");
        }
        for (SimulationEnvironment environment : SimulationEnvironment.values()) {
            GameState state = GameInitializer.create(environment);
            GameSimulation simulation = new GameSimulation(state);
            Map<Long, SpaceShipIntent> commands = Map.of(1L, new SpaceShipIntent(0.05, 0.5));
            for (int step = 0; step < 50; step++) simulation.step(0.001, commands);
            if (Math.abs(state.getSimulationSeconds() - 0.05) > 1e-14) {
                throw new IllegalStateException("Clock did not advance");
            }
            if (!Double.isFinite(state.getPlayer(1).spacecraft().physicalBody.getVelocityRef().x)) {
                throw new IllegalStateException("Invalid physical state");
            }
        }
        for (Thread thread : Thread.getAllStackTraces().keySet()) {
            if (thread.getName().startsWith("AWT-")) {
                throw new IllegalStateException("Unexpected desktop thread: " + thread.getName());
            }
        }
        System.out.println("HEADLESS_SIMULATION_OK: four environments, explicit 1 ms intervals, no input/snapshot/window objects");
    }
}
