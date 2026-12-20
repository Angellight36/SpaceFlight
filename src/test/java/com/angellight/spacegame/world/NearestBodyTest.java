package com.angellight.spacegame.world;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import org.junit.jupiter.api.Test;
import com.angellight.spacegame.GameState;
import com.angellight.spacegame.math.Vec3;

/** Protects nearest-surface selection across directly owned bodies and live physical geometry. */
class NearestBodyTest {
    @Test
    void emptyUniverseHasNoReferenceBody() {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        assertNull(state.universe.findNearestBody(new Vec3(0, 0, 0)));
    }

    @Test
    void nearestSurfaceUsesCelestialRadiusInsteadOfCenterDistance() {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        Universe universe = state.universe;
        CelestialBody planet = BodyFactory.planet(state.identification).radius(1000).spawn(universe);
        CelestialBody asteroid = BodyFactory.asteroid(state.identification).radius(1).position(1010, 0, 0).spawn(universe);
        Vec3 observer = new Vec3(1000, 0, 0);
        // The asteroid's center is closer, but the observer is on the planet's surface.
        assertSame(planet, universe.findNearestBody(observer));

        GameState smallBodyState = new GameState(SimulationEnvironment.EMPTY_SPACE);
        Universe smallBodyUniverse = smallBodyState.universe;
        BodyFactory.planet(smallBodyState.identification).radius(5).spawn(smallBodyUniverse);
        CelestialBody nearbyAsteroid = BodyFactory.asteroid(smallBodyState.identification).radius(1).position(1010, 0, 0).spawn(smallBodyUniverse);
        assertSame(nearbyAsteroid, smallBodyUniverse.findNearestBody(observer));
    }

    @Test
    void selectionTracksLivePositionsAcrossAllBodiesAtLargeWorldCoordinates() {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        Universe universe = state.universe;
        CelestialBody planet = BodyFactory.planet(state.identification).radius(10).position(1e12, -1e12, 0).spawn(universe);
        CelestialBody moon = BodyFactory.moon(state.identification).radius(0.25).position(1e12 + 11, -1e12, 0).spawn(universe);
        Vec3 observer = new Vec3(1e12 + 10.5, -1e12, 0);
        assertSame(moon, universe.findNearestBody(observer));
        moon.setPosition(new Vec3(1e12 + 100, -1e12, 0));
        assertSame(planet, universe.findNearestBody(observer));
    }
}
