package com.angellight.spacegame;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

import com.angellight.spacegame.snapshot.SnapshotContext;
import com.angellight.spacegame.snapshot.SnapshotGenerator;
import com.angellight.spacegame.world.CelestialBody;
import com.angellight.spacegame.world.SimulationEnvironment;
import com.angellight.spacegame.world.StarSystem;

class IdentificationTest {
    @Test
    void generatedWorldIdsStayUniqueAndStableAcrossSimulationAndSnapshots() {
        GameState state = GameInitializer.createWorld(SimulationEnvironment.SOLAR_SYSTEM);
        List<Identification> objects = census(state);
        Set<Long> ids = new HashSet<>();
        Map<Identification, Long> originalIds = new IdentityHashMap<>();
        for (Identification object : objects) {
            assertTrue(ids.add(object.getID()), "Duplicate persistent ID " + object.getID());
            originalIds.put(object, object.getID());
        }
        long issuedBefore = state.identification.getCurrentCount();

        new GameSimulation(state).advance(0.5, 8);
        new SnapshotGenerator().publish(state, new SnapshotContext(1, state.getSimulationSeconds(), 1, state.getEnvironment().getArgument()));

        assertEquals(issuedBefore, state.identification.getCurrentCount());
        for (var entry : originalIds.entrySet()) {
            assertEquals(entry.getValue().longValue(), entry.getKey().getID());
        }
    }

    private static List<Identification> census(GameState state) {
        List<Identification> result = new ArrayList<>();
        result.add(state);
        result.add(state.universe);
        result.add(state.physics);
        for (StarSystem system : state.universe.starSystems) {
            result.add(system);
            for (CelestialBody body : system.bodies) {
                result.add(body);
            }
        }
        for (var body : state.physics.bodies) {
            result.add(body);
        }
        return result;
    }
}
