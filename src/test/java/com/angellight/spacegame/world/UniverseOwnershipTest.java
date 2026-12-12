package com.angellight.spacegame.world;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertIterableEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

import com.angellight.spacegame.GameState;
import com.angellight.spacegame.ID;
import com.angellight.spacegame.Identification;
import com.angellight.spacegame.physics.FrameHierarchy;
import com.angellight.spacegame.world.CelestialBody.Kind;

class UniverseOwnershipTest {
    @Test
    void builtBodiesRemainUnownedUntilUniverseSpawnRegistersTheirSingleIdentity() {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        Universe universe = state.universe;
        long issuedBeforeBuild = state.identification.getCurrentCount();
        CelestialBody built = BodyFactory.planet(state.identification).build();
        assertEquals(issuedBeforeBuild + 1, state.identification.getCurrentCount());
        assertNull(built.getUniverse());
        assertIterableEquals(List.of(), universe.bodies);
        assertEquals(0, state.physics.size());

        CelestialBody spawned = universe.spawn(built);

        assertSame(universe, spawned.getUniverse());
        assertSame(spawned, state.identities.require(spawned.getID(), Identification.class));
        assertIterableEquals(List.of(spawned), universe.bodies);
        assertEquals(1, state.physics.size());
        assertSame(spawned, state.physics.get(0));
        assertEquals(List.of(spawned.getID()), universe.getChildIDs());
        assertEquals(0, universe.getDepth());
        assertEquals(1, spawned.getDepth());
    }

    @Test
    void oneUniverseCannotClaimAnotherUniversesBodyOrChangeEitherMembership() {
        GameState firstState = new GameState(SimulationEnvironment.EMPTY_SPACE);
        GameState secondState = new GameState(SimulationEnvironment.EMPTY_SPACE);
        CountingBody body = new CountingBody(firstState.identification);
        CountingBody resident = new CountingBody(secondState.identification);
        firstState.universe.spawn(body);
        secondState.universe.spawn(resident);

        assertThrows(IllegalStateException.class, new Executable() {
            @Override
            public void execute() {
                secondState.universe.spawn(body);
            }
        });

        assertSame(firstState.universe, body.getUniverse());
        assertSame(secondState.universe, resident.getUniverse());
        assertIterableEquals(List.of(body), firstState.universe.bodies);
        assertIterableEquals(List.of(resident), secondState.universe.bodies);
        assertEquals(1, firstState.physics.size());
        assertEquals(1, secondState.physics.size());
        firstState.universe.updateForces();
        secondState.universe.updateForces();
        assertEquals(1, body.forceCalls);
        assertEquals(1, resident.forceCalls);
    }

    @Test
    void repeatedSpawnKeepsBodyAndPhysicsMembershipUnique() {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        CelestialBody body = BodyFactory.star(state.identification).spawn(state.universe);

        assertSame(body, state.universe.spawn(body));
        assertSame(body, state.universe.spawn(body));
        assertSame(state.universe, body.getUniverse());
        assertIterableEquals(List.of(body), state.universe.bodies);
        assertEquals(List.of(body.getID()), state.universe.getChildIDs());
        assertEquals(1, state.physics.size());
    }

    @Test
    void invalidParentLeavesTheBodyUnownedAndUnregistered() {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        CelestialBody body = BodyFactory.planet(state.identification).build();
        FrameHierarchy.stageParentID(body, new ID(9000), state.identities);

        assertThrows(IllegalArgumentException.class, new Executable() {
            @Override
            public void execute() {
                state.universe.spawn(body);
            }
        });

        assertNull(body.getUniverse());
        assertIterableEquals(List.of(), state.universe.bodies);
        assertEquals(List.of(), state.universe.getChildIDs());
        assertEquals(0, state.physics.size());
        assertNull(state.identities.get(body.getID()));
    }

    private static final class CountingBody extends CelestialBody {
        private int forceCalls;

        private CountingBody(com.angellight.spacegame.IDGenerator identification) {
            super(identification, Kind.PLANET, 2, 1);
        }

        @Override
        public void updateForces() {
            forceCalls++;
        }
    }
}
