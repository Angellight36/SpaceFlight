package com.angellight.spacegame.physics;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.angellight.spacegame.GameInitializer;
import com.angellight.spacegame.GameSimulation;
import com.angellight.spacegame.GameState;
import com.angellight.spacegame.math.Angle2D;
import com.angellight.spacegame.math.Vec2;
import com.angellight.spacegame.ship.SpaceShip;
import com.angellight.spacegame.world.CelestialBody;
import com.angellight.spacegame.world.SimulationEnvironment;

/** Measures production simulation cost as spacecraft count and global subdivision change. */
public final class SimulationScaleBenchmark {
    private static final double UPDATE_SECONDS = 1d / 240;

    private SimulationScaleBenchmark() { }

    public static void main(String[] args) {
        int updates = args.length == 0 ? 12 : Integer.parseInt(args[0]);
        System.out.println("scene spacecraft substeps updates elapsed_tps elapsed_ms_per_update elapsed_ms_per_simulated_second trajectory_checks gap_m");
        for (int count : new int[] {1, 8, 32}) {
            for (int substeps : new int[] {1, 10, 100, 1000}) measure("sparse", count, substeps, updates);
        }
        for (int count : new int[] {1, 2, 4, 8}) for (int substeps : new int[] {1, 10}) measure("resting", count, substeps, updates);
        measure("resting", 1, 100, updates);
        measure("resting", 1, 1000, updates);
    }

    private static void measure(String scene, int count, int substeps, int updates) {
        GameState state = GameInitializer.create(scene.equals("resting") ? SimulationEnvironment.SINGLE_PLANET : SimulationEnvironment.EMPTY_SPACE);
        List<SpaceShip> ships = new ArrayList<>();
        for (SpaceShip ship : state.spacecraft) ships.add(ship);
        while (ships.size() < count) {
            long playerID = state.identification.nextID();
            SpaceShip ship = new SpaceShip(state.identification, state.physics);
            state.addPlayer(playerID, ship);
            ships.add(ship);
        }
        CelestialBody planet = scene.equals("resting") ? firstPlanet(state) : null;
        placeShips(scene, ships, planet);
        GameSimulation simulation = new GameSimulation(state);
        for (int i = 0; i < 2; i++) simulation.advance(UPDATE_SECONDS, substeps, Map.of());
        long wallStart = System.nanoTime();
        for (int i = 0; i < updates; i++) simulation.advance(UPDATE_SECONDS, substeps, Map.of());
        long wall = System.nanoTime() - wallStart;
        double elapsedPerUpdate = wall / (double) updates / 1_000_000;
        double tps = updates * 1_000_000_000d / wall;
        double gap = planet == null ? Double.NaN : surfaceGap(ships.get(0), planet);
        System.out.printf(Locale.ROOT, "%s %d %d %d %.2f %.4f %.4f %d %.9g%n", scene, count, substeps, updates, tps, elapsedPerUpdate, elapsedPerUpdate / UPDATE_SECONDS, simulation.rigidCollisionWork().trajectoryChecks(), gap);
    }

    private static void placeShips(String scene, List<SpaceShip> ships, CelestialBody planet) {
        for (int i = 0; i < ships.size(); i++) {
            SpaceShip ship = ships.get(i);
            if (planet == null) {
                ship.physicalBody.setReferenceFrame(ReferenceFrame.universe());
                ship.physicalBody.setPosition(i * 1e7, (i % 2) * 1e7);
                ship.physicalBody.setVelocity(0, 0);
                continue;
            }
            double angle = 2 * Math.PI * i / ships.size();
            ship.physicalBody.setHeading(new Angle2D(angle));
            double support = ship.getVisualGeometry().support(1, 0);
            double distance = planet.getRadius() + support;
            double x = distance * Math.cos(angle);
            double y = distance * Math.sin(angle);
            ship.physicalBody.setPosition(planet.physicalBody.getPosition().x + x, planet.physicalBody.getPosition().y + y);
            Vec2 surfaceVelocity = new Vec2(-planet.physicalBody.getAngularVelocity() * y, planet.physicalBody.getAngularVelocity() * x);
            Vec2 planetVelocity = planet.physicalBody.getVelocity();
            ship.physicalBody.setVelocity(planetVelocity.x + surfaceVelocity.x, planetVelocity.y + surfaceVelocity.y);
        }
    }

    private static CelestialBody firstPlanet(GameState state) {
        for (var system : state.universe.starSystems) {
            for (CelestialBody body : system.bodies) if (body.getKind() == CelestialBody.Kind.PLANET) {
                return body;
            }
        }
        throw new IllegalStateException("Single-planet setup produced no planet");
    }

    private static double surfaceGap(SpaceShip ship, CelestialBody planet) {
        Vec2 first = ship.physicalBody.getPosition();
        Vec2 second = planet.physicalBody.getPosition();
        return Math.hypot(first.x - second.x, first.y - second.y) - planet.getRadius() - ship.getVisualGeometry().support(1, 0);
    }

}
