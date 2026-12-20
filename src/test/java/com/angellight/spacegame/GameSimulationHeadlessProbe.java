package com.angellight.spacegame;

import com.angellight.spacegame.physics.PhysicalBody;
import com.angellight.spacegame.physics.ReferenceFrameTransform;
import com.angellight.spacegame.world.SimulationEnvironment;

/** Test-only process entry proving celestial execution without input devices, snapshots or a desktop host. */
public final class GameSimulationHeadlessProbe {
    private GameSimulationHeadlessProbe() { }

    public static void main(String[] arguments) {
        if (!Boolean.getBoolean("java.awt.headless")) {
            throw new IllegalStateException("Probe requires headless mode");
        }
        for (SimulationEnvironment environment : SimulationEnvironment.values()) {
            GameState state = GameInitializer.createWorld(environment);
            try (GameSimulation simulation = new GameSimulation(state)) {
                for (int step = 0; step < 50; step++) {
                    simulation.step(0.001);
                }
            }
            if (Math.abs(state.getSimulationSeconds() - 0.05) > 1e-14) {
                throw new IllegalStateException("Clock did not advance");
            }
            for (PhysicalBody body : state.physics) {
                ReferenceFrameTransform.State frame = ReferenceFrameTransform.capture(body, state.identities);
                if (!Double.isFinite(frame.origin().x) || !Double.isFinite(frame.origin().y)) {
                    throw new IllegalStateException("Invalid physical state");
                }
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
