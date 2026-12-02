package com.angellight.spacegame.world;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import org.junit.jupiter.api.Test;
import com.angellight.spacegame.math.Vec2;
import com.angellight.spacegame.physics.PhysicsRegistry;
import com.angellight.spacegame.render.RenderableRegistry;

/** Protects nearest-surface selection across hierarchy levels and live physical geometry. */
class NearestBodyTest {
    @Test
    void emptyUniverseHasNoReferenceBody() {
        assertNull(new Universe().findNearestBody(new Vec2(0, 0)));
    }

    @Test
    void nearestSurfaceUsesLiveColliderRadiusInsteadOfCenterDistance() {
        Universe universe = new Universe();
        StarSystem system = new StarSystem(new PhysicsRegistry(), new RenderableRegistry());
        universe.starSystems.add(system);
        SystemBodyFactory factory = BodyFactory.forSystem(system);
        CelestialBody planet = factory.planet().radius(1000).spawn();
        CelestialBody asteroid = factory.asteroid().radius(1).position(1010, 0).spawn();
        Vec2 observer = new Vec2(1000, 0);
        // The asteroid's center is closer, but the observer is on the planet's surface.
        assertSame(planet, universe.findNearestBody(observer));
        planet.physicalBody.getCollider().setRadius(5);
        assertSame(asteroid, universe.findNearestBody(observer));
        planet.physicalBody.setCollider(null);
        assertSame(planet, universe.findNearestBody(observer));
    }

    @Test
    void selectionTracksLivePositionsAcrossAllSystemsAtLargeWorldCoordinates() {
        Universe universe = new Universe();
        PhysicsRegistry physics = new PhysicsRegistry();
        RenderableRegistry visuals = new RenderableRegistry();
        StarSystem first = new StarSystem(physics, visuals);
        StarSystem second = new StarSystem(physics, visuals);
        universe.starSystems.add(first);
        universe.starSystems.add(second);
        CelestialBody planet = BodyFactory.forSystem(first).planet().radius(10).position(1e12, -1e12).spawn();
        CelestialBody moon = BodyFactory.forSystem(second).moon().radius(0.25).position(1e12 + 11, -1e12).spawn();
        Vec2 observer = new Vec2(1e12 + 10.5, -1e12);
        assertSame(moon, universe.findNearestBody(observer));
        moon.physicalBody.setPosition(1e12 + 100, -1e12);
        assertSame(planet, universe.findNearestBody(observer));
    }
}
