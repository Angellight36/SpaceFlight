package com.angellight.spacegame.world;

import com.angellight.spacegame.IDGenerator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertIterableEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.fail;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.angellight.spacegame.physics.PhysicsRegistry;

/** Protects system ownership and the registration changes made by spawning. */
class StarSystemTest {
    private static final IDGenerator TEST_IDS = new IDGenerator();

    @Test
    void boundFactoryBuildStaysUnownedWhileSpawnClaimsAndRegisters() {
        PhysicsRegistry physics = new PhysicsRegistry(TEST_IDS);
        StarSystem system = new StarSystem(physics.getIdentification(), physics);
        BodyFactory factory = BodyFactory.forSystem(system.getIdentification(), system).planet();

        CelestialBody built = factory.build();
        assertNull(built.getStarSystem());
        assertIterableEquals(List.of(), system.bodies);
        assertIterableEquals(List.of(), physics.bodies);
        CelestialBody spawned = factory.spawn();
        assertSame(system, spawned.getStarSystem());
        assertNull(built.getStarSystem());
        assertIterableEquals(List.of(spawned), system.bodies);
        assertIterableEquals(List.of(spawned.physicalBody), physics.bodies);
    }

    @Test
    void anotherSystemCannotClaimTheBodyOrChangeRegistrations() {
        PhysicsRegistry firstPhysics = new PhysicsRegistry(TEST_IDS);
        StarSystem first = new StarSystem(firstPhysics.getIdentification(), firstPhysics);
        PhysicsRegistry secondPhysics = new PhysicsRegistry(TEST_IDS);
        StarSystem second = new StarSystem(secondPhysics.getIdentification(), secondPhysics);
        CountingBody body = new CountingBody();
        CountingBody resident = new CountingBody();
        first.spawn(body);
        second.spawn(resident);

        try {
            second.spawn(body);
            fail("Spawning into a different owning system must fail.");
        } catch (IllegalStateException expected) {
            // Rejection must leave both systems and their physical registrations intact.
        }

        assertSame(first, body.getStarSystem());
        assertSame(second, resident.getStarSystem());
        assertIterableEquals(List.of(body), first.bodies);
        assertIterableEquals(List.of(resident), second.bodies);
        assertIterableEquals(List.of(body.physicalBody), firstPhysics.bodies);
        assertIterableEquals(List.of(resident.physicalBody), secondPhysics.bodies);
        Universe universe = new Universe(TEST_IDS);
        universe.starSystems.add(first);
        universe.starSystems.add(second);
        universe.updateForces();
        assertEquals(1, body.forceCalls);
        assertEquals(1, resident.forceCalls);
    }

    @Test
    void repeatedSpawnIntoOwnerKeepsMembershipUnique() {
        PhysicsRegistry physics = new PhysicsRegistry(TEST_IDS);
        StarSystem system = new StarSystem(physics.getIdentification(), physics);
        CelestialBody body = BodyFactory.forSystem(system.getIdentification(), system).star().spawn();

        assertSame(body, system.spawn(body));
        assertSame(body, system.spawn(body));
        assertSame(system, body.getStarSystem());
        assertIterableEquals(List.of(body), system.bodies);
        assertIterableEquals(List.of(body.physicalBody), physics.bodies);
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
