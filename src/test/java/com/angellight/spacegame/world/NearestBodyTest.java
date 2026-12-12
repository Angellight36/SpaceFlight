package com.angellight.spacegame.world;

import com.angellight.spacegame.IDGenerator;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import org.junit.jupiter.api.Test;
import com.angellight.spacegame.math.Vec2;
import com.angellight.spacegame.physics.PhysicsRegistry;

/** Protects nearest-surface selection across hierarchy levels and live physical geometry. */
class NearestBodyTest {
    private static final IDGenerator TEST_IDS = new IDGenerator();

    @Test
    void emptyUniverseHasNoReferenceBody() {
        assertNull(new Universe(TEST_IDS).findNearestBody(new Vec2(0, 0)));
    }

    @Test
    void nearestSurfaceUsesCelestialRadiusInsteadOfCenterDistance() {
        Universe universe = new Universe(TEST_IDS);
        StarSystem system = new StarSystem(TEST_IDS, new PhysicsRegistry(TEST_IDS));
        universe.starSystems.add(system);
        SystemBodyFactory factory = BodyFactory.forSystem(system.getIdentification(), system);
        CelestialBody planet = factory.planet().radius(1000).spawn();
        CelestialBody asteroid = factory.asteroid().radius(1).position(1010, 0).spawn();
        Vec2 observer = new Vec2(1000, 0);
        // The asteroid's center is closer, but the observer is on the planet's surface.
        assertSame(planet, universe.findNearestBody(observer));

        Universe smallBodyUniverse = new Universe(TEST_IDS);
        StarSystem smallBodySystem = new StarSystem(TEST_IDS, new PhysicsRegistry(TEST_IDS));
        smallBodyUniverse.starSystems.add(smallBodySystem);
        SystemBodyFactory smallFactory = BodyFactory.forSystem(smallBodySystem.getIdentification(), smallBodySystem);
        smallFactory.planet().radius(5).spawn();
        CelestialBody nearbyAsteroid = smallFactory.asteroid().radius(1).position(1010, 0).spawn();
        assertSame(nearbyAsteroid, smallBodyUniverse.findNearestBody(observer));
    }

    @Test
    void selectionTracksLivePositionsAcrossAllSystemsAtLargeWorldCoordinates() {
        Universe universe = new Universe(TEST_IDS);
        PhysicsRegistry physics = new PhysicsRegistry(TEST_IDS);
        StarSystem first = new StarSystem(physics.getIdentification(), physics);
        StarSystem second = new StarSystem(physics.getIdentification(), physics);
        universe.starSystems.add(first);
        universe.starSystems.add(second);
        CelestialBody planet = BodyFactory.forSystem(first.getIdentification(), first).planet().radius(10).position(1e12, -1e12).spawn();
        CelestialBody moon = BodyFactory.forSystem(second.getIdentification(), second).moon().radius(0.25).position(1e12 + 11, -1e12).spawn();
        Vec2 observer = new Vec2(1e12 + 10.5, -1e12);
        assertSame(moon, universe.findNearestBody(observer));
        moon.physicalBody.setPosition(1e12 + 100, -1e12);
        assertSame(planet, universe.findNearestBody(observer));
    }
}
