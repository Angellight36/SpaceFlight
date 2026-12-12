package com.angellight.spacegame.world;

import com.angellight.spacegame.IDGenerator;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import org.junit.jupiter.api.Test;
import com.angellight.spacegame.math.Vec2;
import com.angellight.spacegame.physics.PhysicsRegistry;

/** Protects nearest-surface selection across directly owned bodies and live physical geometry. */
class NearestBodyTest {
    private static final IDGenerator TEST_IDS = new IDGenerator();

    @Test
    void emptyUniverseHasNoReferenceBody() {
        PhysicsRegistry physics = new PhysicsRegistry(TEST_IDS);
        assertNull(new Universe(TEST_IDS, physics).findNearestBody(new Vec2(0, 0)));
    }

    @Test
    void nearestSurfaceUsesCelestialRadiusInsteadOfCenterDistance() {
        PhysicsRegistry physics = new PhysicsRegistry(TEST_IDS);
        Universe universe = new Universe(TEST_IDS, physics);
        CelestialBody planet = BodyFactory.planet(TEST_IDS).radius(1000).spawn(universe);
        CelestialBody asteroid = BodyFactory.asteroid(TEST_IDS).radius(1).position(1010, 0).spawn(universe);
        Vec2 observer = new Vec2(1000, 0);
        // The asteroid's center is closer, but the observer is on the planet's surface.
        assertSame(planet, universe.findNearestBody(observer));

        PhysicsRegistry smallBodyPhysics = new PhysicsRegistry(TEST_IDS);
        Universe smallBodyUniverse = new Universe(TEST_IDS, smallBodyPhysics);
        BodyFactory.planet(TEST_IDS).radius(5).spawn(smallBodyUniverse);
        CelestialBody nearbyAsteroid = BodyFactory.asteroid(TEST_IDS).radius(1).position(1010, 0).spawn(smallBodyUniverse);
        assertSame(nearbyAsteroid, smallBodyUniverse.findNearestBody(observer));
    }

    @Test
    void selectionTracksLivePositionsAcrossAllBodiesAtLargeWorldCoordinates() {
        PhysicsRegistry physics = new PhysicsRegistry(TEST_IDS);
        Universe universe = new Universe(TEST_IDS, physics);
        CelestialBody planet = BodyFactory.planet(TEST_IDS).radius(10).position(1e12, -1e12).spawn(universe);
        CelestialBody moon = BodyFactory.moon(TEST_IDS).radius(0.25).position(1e12 + 11, -1e12).spawn(universe);
        Vec2 observer = new Vec2(1e12 + 10.5, -1e12);
        assertSame(moon, universe.findNearestBody(observer));
        moon.physicalBody.setPosition(1e12 + 100, -1e12);
        assertSame(planet, universe.findNearestBody(observer));
    }
}
