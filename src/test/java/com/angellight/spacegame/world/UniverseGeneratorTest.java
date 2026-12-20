package com.angellight.spacegame.world;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertIterableEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.angellight.spacegame.GameInitializer;
import com.angellight.spacegame.GameState;
import com.angellight.spacegame.math.Vec3;
import com.angellight.spacegame.math.VectorMath;
import com.angellight.spacegame.physics.Constants;
import com.angellight.spacegame.physics.OrbitalSystem;

class UniverseGeneratorTest {
    @Test
    void starterBodiesUseNestedBarycentersAndOneIdentityPerPhysicalEntity() {
        GameState state = GameInitializer.createWorld(SimulationEnvironment.SOLAR_SYSTEM);
        Universe universe = state.universe;
        assertEquals(3, state.physics.size());
        CelestialBody star = find(universe, CelestialBody.Kind.STAR);
        CelestialBody planet = find(universe, CelestialBody.Kind.PLANET);
        CelestialBody moon = find(universe, CelestialBody.Kind.MOON);
        assertBody(star, 1e24, 1e7, 0);
        assertBody(planet, 1e21, 5e5, 1e8);
        assertBody(moon, 1e17, 1.5e5, 1.02e8);
        assertIterableEquals(List.of(star, planet, moon), universe.bodies);
        assertIterableEquals(List.of(star, planet, moon), state.physics);
        assertSame(universe, planet.getUniverse());

        OrbitalSystem planetMoon = new OrbitalSystem(planet, moon);
        OrbitalSystem wholeOrbit = new OrbitalSystem(star, planetMoon);
        double innerSpeed = Math.sqrt(Constants.GravitationalConstant * (1e21 + 1e17) / 2e6);
        double barycenterX = 1e8 + 2e6 * (1e17 / (1e21 + 1e17));
        double outerSpeed = Math.sqrt(Constants.GravitationalConstant * (1e24 + 1e21 + 1e17) / barycenterX);
        assertVector(VectorMath.subtract(moon.getOrbitalVelocity(), planet.getOrbitalVelocity()), 0, innerSpeed);
        assertVector(VectorMath.subtract(planetMoon.getOrbitalVelocity(), star.getOrbitalVelocity()), 0, outerSpeed);
        assertVector(wholeOrbit.getOrbitalVelocity(), 0, 0);
        assertTrue(star.getOrbitalVelocity().y < 0, "The star must share the final barycentric velocity correction");
        assertVector(star.getAccumulatedForce(), 0, 0);
        assertVector(planet.getAccumulatedForce(), 0, 0);
        assertVector(moon.getAccumulatedForce(), 0, 0);
    }

    @Test
    void furtherOuterOrbitAndDriftRemovalPreserveNestedRelativeVelocities() {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        CelestialBody center = BodyFactory.star(state.identification).mass(1e30).position(-1e12, 0, 0).velocity(10, 20, 0).build();
        CelestialBody star = BodyFactory.star(state.identification).mass(1e24).build();
        CelestialBody planet = BodyFactory.planet(state.identification).mass(1e21).position(1e8, 0, 0).build();
        CelestialBody moon = BodyFactory.moon(state.identification).mass(1e17).position(1.02e8, 0, 0).build();
        UniverseGenerator.initOrbit(planet, moon);
        OrbitalSystem planetMoon = new OrbitalSystem(planet, moon);
        UniverseGenerator.initOrbit(star, planetMoon);
        OrbitalSystem starAndPlanets = new OrbitalSystem(star, planetMoon);
        Vec3 innerRelative = VectorMath.subtract(moon.getOrbitalVelocity(), planet.getOrbitalVelocity());
        Vec3 outerRelative = VectorMath.subtract(planetMoon.getOrbitalVelocity(), star.getOrbitalVelocity());

        UniverseGenerator.initOrbit(center, starAndPlanets);
        double distance = VectorMath.distance(center.getOrbitalPosition(), starAndPlanets.getOrbitalPosition());
        double speed = Math.sqrt(Constants.GravitationalConstant * (center.getMass() + starAndPlanets.getMass()) / distance);
        assertVector(VectorMath.subtract(starAndPlanets.getOrbitalVelocity(), center.getOrbitalVelocity()), 0, speed);
        assertVector(center.getOrbitalVelocity(), 10, 20);
        new OrbitalSystem(center, starAndPlanets).setOrbitalVelocity(new Vec3(0, 0, 0));
        assertVector(new OrbitalSystem(center, starAndPlanets).getOrbitalVelocity(), 0, 0);
        assertVector(VectorMath.subtract(moon.getOrbitalVelocity(), planet.getOrbitalVelocity()), innerRelative.x, innerRelative.y);
        assertVector(VectorMath.subtract(planetMoon.getOrbitalVelocity(), star.getOrbitalVelocity()), outerRelative.x, outerRelative.y);
    }

    @Test
    void coincidentBarycentersAreRejectedBeforeChangingMemberVelocities() {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        CelestialBody parent = BodyFactory.star(state.identification).build();
        CelestialBody first = BodyFactory.planet(state.identification).mass(2).position(-1, 0, 0).velocity(0, 1, 0).build();
        CelestialBody second = BodyFactory.moon(state.identification).mass(2).position(1, 0, 0).velocity(0, -1, 0).build();
        try {
            UniverseGenerator.initOrbit(parent, new OrbitalSystem(first, second));
            fail("Coincident barycenters do not define an orbital direction or distance");
        } catch (IllegalArgumentException expected) {
            // Reject singular setup without producing invalid physical state.
        }
        assertVector(first.getOrbitalVelocity(), 0, 1);
        assertVector(second.getOrbitalVelocity(), 0, -1);
        assertVector(parent.getOrbitalVelocity(), 0, 0);
    }

    private static CelestialBody find(Universe universe, CelestialBody.Kind kind) {
        for (CelestialBody body : universe.bodies) {
            if (body.getKind() == kind) {
                return body;
            }
        }
        throw new AssertionError("Missing starter body: " + kind);
    }

    private static void assertBody(CelestialBody body, double mass, double radius, double x) {
        assertEquals(mass, body.getMass());
        assertEquals(radius, body.getRadius());
        assertVector(body.getUniversePosition(), x, 0);
    }

    private static void assertVector(Vec3 actual, double x, double y) {
        assertEquals(x, actual.x, 1e-9);
        assertEquals(y, actual.y, 1e-9);
    }
}
