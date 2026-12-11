package com.angellight.spacegame.world;

import com.angellight.spacegame.IDGenerator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertIterableEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.fail;

import java.awt.Color;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.angellight.spacegame.physics.PhysicsRegistry;
import com.angellight.spacegame.client.render.BodyRenderable;
import com.angellight.spacegame.client.render.RenderableRegistry;

/** Protects system ownership and the registration changes made by spawning. */
class StarSystemTest {
    private static final IDGenerator TEST_IDS = new IDGenerator();

    @Test
    void boundFactoryBuildStaysUnownedWhileSpawnClaimsAndRegisters() {
        PhysicsRegistry physics = new PhysicsRegistry(TEST_IDS);
        RenderableRegistry visuals = new RenderableRegistry();
        StarSystem system = new StarSystem(physics.getIdentification(), physics, visuals);
        BodyFactory factory = BodyFactory.forSystem(system.getIdentification(), system).planet();

        CelestialBody built = factory.build();
        assertNull(built.getStarSystem());
        assertIterableEquals(List.of(), system.bodies);
        assertIterableEquals(List.of(), physics.bodies);
        assertIterableEquals(List.of(), visuals);

        CelestialBody spawned = factory.spawn();
        assertSame(system, spawned.getStarSystem());
        assertNull(built.getStarSystem());
        assertIterableEquals(List.of(spawned), system.bodies);
        assertIterableEquals(List.of(spawned.physicalBody), physics.bodies);
        assertIterableEquals(List.of(spawned.renderable), visuals);
    }

    @Test
    void anotherSystemCannotClaimTheBodyOrChangeRegistrations() {
        PhysicsRegistry firstPhysics = new PhysicsRegistry(TEST_IDS);
        RenderableRegistry firstVisuals = new RenderableRegistry();
        StarSystem first = new StarSystem(firstPhysics.getIdentification(), firstPhysics, firstVisuals);
        PhysicsRegistry secondPhysics = new PhysicsRegistry(TEST_IDS);
        RenderableRegistry secondVisuals = new RenderableRegistry();
        StarSystem second = new StarSystem(secondPhysics.getIdentification(), secondPhysics, secondVisuals);
        CountingBody body = new CountingBody();
        CountingBody resident = new CountingBody();
        first.spawn(body);
        second.spawn(resident);

        try {
            second.spawn(body);
            fail("Spawning into a different owning system must fail.");
        } catch (IllegalStateException expected) {
            // Rejection must leave both systems and all component registries intact.
        }

        assertSame(first, body.getStarSystem());
        assertSame(second, resident.getStarSystem());
        assertIterableEquals(List.of(body), first.bodies);
        assertIterableEquals(List.of(resident), second.bodies);
        assertIterableEquals(List.of(body.physicalBody), firstPhysics.bodies);
        assertIterableEquals(List.of(resident.physicalBody), secondPhysics.bodies);
        assertIterableEquals(List.of(body.renderable), firstVisuals);
        assertIterableEquals(List.of(resident.renderable), secondVisuals);

        Universe universe = new Universe(TEST_IDS);
        universe.starSystems.add(first);
        universe.starSystems.add(second);
        universe.updateForces();
        assertEquals(1, body.forceCalls);
        assertEquals(1, resident.forceCalls);
    }

    @Test
    void repeatedSpawnIntoOwnerKeepsMembershipUniqueAndRegistersAdditionalVisuals() {
        PhysicsRegistry physics = new PhysicsRegistry(TEST_IDS);
        RenderableRegistry visuals = new RenderableRegistry();
        StarSystem system = new StarSystem(physics.getIdentification(), physics, visuals);
        CelestialBody body = BodyFactory.forSystem(system.getIdentification(), system).star().spawn();
        BodyRenderable extra = new BodyRenderable(body.physicalBody.getPositionView(), 2, Color.WHITE);
        body.renderables.add(extra);

        assertSame(body, system.spawn(body));
        assertSame(body, system.spawn(body));
        assertSame(system, body.getStarSystem());
        assertIterableEquals(List.of(body), system.bodies);
        assertIterableEquals(List.of(body.physicalBody), physics.bodies);
        assertIterableEquals(List.of(body.renderable, extra), visuals);
    }

    private static final class CountingBody extends CelestialBody {
        private int forceCalls;

        private CountingBody() {
            super(TEST_IDS, Kind.PLANET, 2, 1);
        }

        @Override
        public void updateForces() {
            forceCalls++;
        }
    }
}
