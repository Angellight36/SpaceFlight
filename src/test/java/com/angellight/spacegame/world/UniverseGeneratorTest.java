package com.angellight.spacegame.world;

import com.angellight.spacegame.IDGenerator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertIterableEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.angellight.spacegame.math.Vec2;
import com.angellight.spacegame.math.VectorMath;
import com.angellight.spacegame.physics.Constants;
import com.angellight.spacegame.physics.OrbitalSystem;
import com.angellight.spacegame.physics.PhysicalBody;
import com.angellight.spacegame.physics.PhysicsRegistry;
import com.angellight.spacegame.client.render.RenderableRegistry;

/** Checks hierarchical orbit setup, drift removal, and unchanged registration and geometry. */
class UniverseGeneratorTest {
    private static final IDGenerator TEST_IDS = new IDGenerator();

    @Test
    void starterSystemUsesNestedBarycentersWithoutAddingSimulationObjectsOrDrift() {
        Universe universe = new Universe(TEST_IDS);
        PhysicsRegistry physics = new PhysicsRegistry(TEST_IDS);
        RenderableRegistry visuals = new RenderableRegistry();
        UniverseGenerator.generate(TEST_IDS, universe, physics, visuals);
        assertEquals(1, universe.starSystems.size());
        StarSystem system = universe.starSystems.get(0);
        CelestialBody star = find(system, CelestialBody.Kind.STAR);
        CelestialBody planet = find(system, CelestialBody.Kind.PLANET);
        CelestialBody moon = find(system, CelestialBody.Kind.MOON);
        assertBody(star, 1e24, 1e7, 0);
        assertBody(planet, 1e21, 5e5, 1e8);
        assertBody(moon, 1e17, 1.5e5, 1.02e8);
        assertIterableEquals(List.of(star, planet, moon), system.bodies);
        assertIterableEquals(List.of(star.physicalBody, planet.physicalBody, moon.physicalBody), physics.bodies);
        assertIterableEquals(List.of(star.renderable, planet.renderable, moon.renderable), visuals);
        assertSame(system, planet.getStarSystem());

        OrbitalSystem planetMoon = new OrbitalSystem(planet.physicalBody, moon.physicalBody);
        OrbitalSystem wholeSystem = new OrbitalSystem(star.physicalBody, planetMoon);
        double innerSpeed = Math.sqrt(Constants.GravitationalConstant * (1e21 + 1e17) / 2e6);
        double barycenterX = 1e8 + 2e6 * (1e17 / (1e21 + 1e17));
        double outerSpeed = Math.sqrt(Constants.GravitationalConstant * (1e24 + 1e21 + 1e17) / barycenterX);
        assertVector(VectorMath.subtract(moon.physicalBody.getVelocity(), planet.physicalBody.getVelocity()), 0, innerSpeed);
        assertVector(VectorMath.subtract(planetMoon.getVelocity(), star.physicalBody.getVelocity()), 0, outerSpeed);
        assertVector(wholeSystem.getVelocity(), 0, 0);
        assertTrue(star.physicalBody.getVelocity().y < 0, "The star must share the final barycentric velocity correction");
        assertVector(star.physicalBody.getAccumulatedForce(), 0, 0);
        assertVector(planet.physicalBody.getAccumulatedForce(), 0, 0);
        assertVector(moon.physicalBody.getAccumulatedForce(), 0, 0);
    }

    @Test
    void aFurtherOuterOrbitAndDriftRemovalPreserveNestedRelativeVelocities() {
        PhysicalBody center = BodyFactory.star(TEST_IDS).mass(1e30).position(-1e12, 0).velocity(10, 20).build().physicalBody;
        PhysicalBody star = BodyFactory.star(TEST_IDS).mass(1e24).build().physicalBody;
        PhysicalBody planet = BodyFactory.planet(TEST_IDS).mass(1e21).position(1e8, 0).build().physicalBody;
        PhysicalBody moon = BodyFactory.moon(TEST_IDS).mass(1e17).position(1.02e8, 0).build().physicalBody;
        UniverseGenerator.initOrbit(planet, moon);
        OrbitalSystem planetMoon = new OrbitalSystem(planet, moon);
        UniverseGenerator.initOrbit(star, planetMoon);
        OrbitalSystem starSystem = new OrbitalSystem(star, planetMoon);
        Vec2 innerRelative = VectorMath.subtract(moon.getVelocity(), planet.getVelocity());
        Vec2 outerRelative = VectorMath.subtract(planetMoon.getVelocity(), star.getVelocity());

        UniverseGenerator.initOrbit(center, starSystem);
        double distance = VectorMath.distance(center.getPosition(), starSystem.getPosition());
        double speed = Math.sqrt(Constants.GravitationalConstant * (center.getMass() + starSystem.getMass()) / distance);
        assertVector(VectorMath.subtract(starSystem.getVelocity(), center.getVelocity()), 0, speed);
        assertVector(center.getVelocity(), 10, 20);
        new OrbitalSystem(center, starSystem).setVelocity(new Vec2(0, 0));
        assertVector(new OrbitalSystem(center, starSystem).getVelocity(), 0, 0);
        assertVector(VectorMath.subtract(moon.getVelocity(), planet.getVelocity()), innerRelative.x, innerRelative.y);
        assertVector(VectorMath.subtract(planetMoon.getVelocity(), star.getVelocity()), outerRelative.x, outerRelative.y);
    }

    @Test
    void coincidentBarycentersAreRejectedBeforeChangingMemberVelocities() {
        PhysicalBody parent = BodyFactory.star(TEST_IDS).build().physicalBody;
        PhysicalBody first = BodyFactory.planet(TEST_IDS).mass(2).position(-1, 0).velocity(0, 1).build().physicalBody;
        PhysicalBody second = BodyFactory.moon(TEST_IDS).mass(2).position(1, 0).velocity(0, -1).build().physicalBody;
        try {
            UniverseGenerator.initOrbit(parent, new OrbitalSystem(first, second));
            fail("Coincident barycenters do not define an orbital direction or distance");
        } catch (IllegalArgumentException expected) {
            // Reject singular setup without producing invalid physical state.
        }
        assertVector(first.getVelocity(), 0, 1);
        assertVector(second.getVelocity(), 0, -1);
        assertVector(parent.getVelocity(), 0, 0);
    }

    private static CelestialBody find(StarSystem system, CelestialBody.Kind kind) {
        for (CelestialBody body : system.bodies) {
            if (body.getKind() == kind) {
                return body;
            }
        }
        throw new AssertionError("Missing starter body: " + kind);
    }

    private static void assertBody(CelestialBody body, double mass, double radius, double x) {
        assertEquals(mass, body.physicalBody.getMass());
        assertEquals(radius, body.getRadius());
        assertVector(body.physicalBody.getPosition(), x, 0);
    }

    private static void assertVector(Vec2 actual, double x, double y) {
        assertEquals(x, actual.x, 1e-9);
        assertEquals(y, actual.y, 1e-9);
    }
}
