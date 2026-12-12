package com.angellight.spacegame;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.IdentityHashMap;
import org.junit.jupiter.api.Test;

import com.angellight.spacegame.physics.PhysicalBody;
import com.angellight.spacegame.serialization.SerializationBuffer;
import com.angellight.spacegame.serialization.SerializationParser;
import com.angellight.spacegame.world.CelestialBody;
import com.angellight.spacegame.world.SimulationEnvironment;

class GameSerializationTest {
    @Test
    void savedCelestialStateRoundTripsAndContinuesFromTheSameWorldState() {
        GameState original = GameInitializer.createWorld(SimulationEnvironment.SOLAR_SYSTEM);
        new GameSimulation(original).advance(0.25, 8);
        String saved = serialize(original);
        GameState restored = restore(saved);

        assertEquals(original.getID(), restored.getID());
        assertEquals(original.getEnvironment(), restored.getEnvironment());
        assertEquals(original.getSimulationSeconds(), restored.getSimulationSeconds());
        assertEquals(original.physics.bodies.size(), restored.physics.bodies.size());
        assertEquals(count(original.universe.bodies), count(restored.universe.bodies));
        assertSame(restored.physics, restored.universe.getPhysicsRegistry());
        assertBodiesEqual(original, restored);

        new GameSimulation(original).advance(0.125, 4);
        new GameSimulation(restored).advance(0.125, 4);
        assertEquals(serialize(original), serialize(restored));
    }

    @Test
    void everySerializedCelestialBodyResolvesToItsRegisteredPhysicalBody() {
        GameState original = GameInitializer.createWorld(SimulationEnvironment.SOLAR_SYSTEM);
        GameState restored = restore(serialize(original));
        IdentityHashMap<PhysicalBody, Boolean> registered = new IdentityHashMap<>();
        for (PhysicalBody body : restored.physics.bodies) {
            registered.put(body, Boolean.TRUE);
        }
        int count = 0;
        for (CelestialBody body : restored.universe.bodies) {
            assertTrue(registered.containsKey(body.physicalBody));
            count++;
        }
        assertEquals(restored.physics.bodies.size(), count);
    }

    private static void assertBodiesEqual(GameState expected, GameState actual) {
        for (int index = 0; index < expected.physics.bodies.size(); index++) {
            PhysicalBody first = expected.physics.bodies.get(index);
            PhysicalBody second = actual.physics.bodies.get(index);
            assertEquals(first.getID(), second.getID());
            assertEquals(first.getMass(), second.getMass());
            assertEquals(first.getGravitationalMass(), second.getGravitationalMass());
            assertEquals(first.getUniversePosition().x, second.getUniversePosition().x, 1e-12);
            assertEquals(first.getUniversePosition().y, second.getUniversePosition().y, 1e-12);
            assertEquals(first.getUniverseVelocity().x, second.getUniverseVelocity().x, 1e-12);
            assertEquals(first.getUniverseVelocity().y, second.getUniverseVelocity().y, 1e-12);
            assertEquals(first.getAngularVelocity(), second.getAngularVelocity(), 1e-12);
        }
    }

    private static int count(Iterable<?> values) {
        int count = 0;
        for (Object value : values) {
            count++;
        }
        return count;
    }

    private static String serialize(GameState state) {
        SerializationBuffer data = new SerializationBuffer();
        data.put("GameState", state);
        return data.toString();
    }

    private static GameState restore(String text) {
        return GameSerialization.createRegistry().bind(SerializationParser.parse(text)).get("GameState").asObject(GameState.class);
    }
}
