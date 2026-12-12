package com.angellight.spacegame.world;

import com.angellight.spacegame.IDGenerator;

import static org.junit.jupiter.api.Assertions.assertIterableEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.fail;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.angellight.spacegame.physics.PhysicsRegistry;

/** Protects direct universe ownership and the registration changes made by spawning. */
class UniverseOwnershipTest {
    private static final IDGenerator TEST_IDS = new IDGenerator();

    @Test
    void buildStaysUnownedUntilSpawnRegistersEntityAndPhysics() {
        PhysicsRegistry physics = new PhysicsRegistry(TEST_IDS);
        Universe universe = new Universe(TEST_IDS, physics);
        BodyFactory factory = BodyFactory.planet(TEST_IDS);

        CelestialBody built = factory.build();
        assertNull(built.getUniverse());
        assertIterableEquals(List.of(), universe.bodies);
        assertIterableEquals(List.of(), physics.bodies);
        CelestialBody spawned = factory.spawn(universe);
        assertSame(universe, spawned.getUniverse());
        assertNull(built.getUniverse());
        assertIterableEquals(List.of(spawned), universe.bodies);
        assertIterableEquals(List.of(spawned.physicalBody), physics.bodies);
    }

    @Test
    void anotherUniverseCannotClaimTheBodyOrChangeRegistrations() {
        PhysicsRegistry firstPhysics = new PhysicsRegistry(TEST_IDS);
        Universe first = new Universe(TEST_IDS, firstPhysics);
        PhysicsRegistry secondPhysics = new PhysicsRegistry(TEST_IDS);
        Universe second = new Universe(TEST_IDS, secondPhysics);
        CountingBody body = new CountingBody();
        CountingBody resident = new CountingBody();
        first.spawn(body);
        second.spawn(resident);

        try {
            second.spawn(body);
            fail("Spawning into a different owning universe must fail.");
        } catch (IllegalStateException expected) {
            // Rejection must leave both universes and their physical registrations intact.
        }

        assertSame(first, body.getUniverse());
        assertSame(second, resident.getUniverse());
        assertIterableEquals(List.of(body), first.bodies);
        assertIterableEquals(List.of(resident), second.bodies);
        assertIterableEquals(List.of(body.physicalBody), firstPhysics.bodies);
        assertIterableEquals(List.of(resident.physicalBody), secondPhysics.bodies);
        first.updateForces();
        second.updateForces();
        assertEquals(1, body.forceCalls);
        assertEquals(1, resident.forceCalls);
    }

    @Test
    void repeatedSpawnIntoOwnerKeepsMembershipUnique() {
        PhysicsRegistry physics = new PhysicsRegistry(TEST_IDS);
        Universe universe = new Universe(TEST_IDS, physics);
        CelestialBody body = BodyFactory.star(TEST_IDS).spawn(universe);

        assertSame(body, universe.spawn(body));
        assertSame(body, universe.spawn(body));
        assertSame(universe, body.getUniverse());
        assertIterableEquals(List.of(body), universe.bodies);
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
