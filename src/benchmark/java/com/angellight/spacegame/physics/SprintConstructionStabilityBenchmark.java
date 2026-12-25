package com.angellight.spacegame.physics;

import java.util.Locale;

import com.angellight.spacegame.GameInitializer;
import com.angellight.spacegame.GameSimulation;
import com.angellight.spacegame.construction.ComponentPreset;
import com.angellight.spacegame.construction.ForceComponent;
import com.angellight.spacegame.math.Vec3;
import com.angellight.spacegame.world.SimulationEnvironment;

/** Samples a touching orbital construction through two propulsion schedules and time rates. */
public final class SprintConstructionStabilityBenchmark {
    private SprintConstructionStabilityBenchmark() { }

    public static void main(String[] args) {
        System.out.println("schedule normal_seconds warp_seconds warp wall_ms max_normal_m max_warp_m pivot_at_peak_m penetration_at_peak_m peak_tick");
        measure(false);
        measure(true);
    }

    private static void measure(boolean reversing) {
        var state = GameInitializer.createWorld(SimulationEnvironment.SINGLE_PLANET);
        var planet = state.universe.bodies.iterator().next();
        var beam = ComponentPreset.BEAM.create(state.construction, planet.getID());
        double radius = 1.5 * planet.getRadius();
        beam.setPosition(new Vec3(radius, 0, 0));
        beam.setVelocity(new Vec3(0, Math.sqrt(Constants.GravitationalConstant * planet.getMass() / radius) - planet.getAngularVelocity().z * radius, 0));
        ForceComponent thruster = (ForceComponent) ComponentPreset.THRUSTER.create(state.construction, beam.getID());
        thruster.setPosition(new Vec3(0.6, -0.5, 0));
        state.construction.registerForPhysics(beam);
        state.construction.registerForPhysics(thruster);
        state.construction.registerForCollision(beam);
        state.construction.registerForCollision(thruster);
        connect(state.construction, beam, thruster, 0, 0);
        connect(state.construction, beam, thruster, 0.1, 0);
        connect(state.construction, beam, thruster, 0, 0.1);
        double normal = 0, warp = 0, nativeAtPeak = 0, penetrationAtPeak = 0;
        int peakTick = -1;
        long begin = System.nanoTime();
        try (GameSimulation simulation = new GameSimulation(state, 1)) {
            for (int tick = 0; tick < 7320; tick++) {
                int second = (int) state.getSimulationSeconds();
                thruster.setThrottle(reversing && (second & 1) == 1 ? -0.04 : 0.04);
                simulation.step(tick < 7200 ? 1d / 240 : 10d / 240);
                if (tick % 30 != 0)
                    continue;
                double distance = simulation.getPhysicsSpace().maximumConnectionError();
                if (distance > Math.max(normal, warp)) {
                    nativeAtPeak = simulation.getPhysicsSpace().maximumNativeConstraintError();
                    penetrationAtPeak = simulation.getPhysicsSpace().lastStepMaximumPenetration();
                    peakTick = tick;
                }
                if (tick < 7200)
                    normal = Math.max(normal, distance);
                else
                    warp = Math.max(warp, distance);
            }
        }
        System.out.printf(Locale.ROOT, "%s 30 5 10 %.3f %.9g %.9g %.9g %.9g %d%n", reversing ? "reversing" : "sustained", (System.nanoTime() - begin) / 1e6, normal, warp, nativeAtPeak, penetrationAtPeak, peakTick);
    }

    private static void connect(com.angellight.spacegame.construction.ConstructionRegistry registry, com.angellight.spacegame.construction.PhysicalComponent beam, ForceComponent thruster, double x, double z) {
        registry.createConnection(beam.getID(), thruster.getID(), new Vec3(0.6 + x, -0.2, z), new Vec3(x, 0.3, z), 1000);
    }
}
