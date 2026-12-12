package com.angellight.spacegame;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

import com.angellight.spacegame.physics.PhysicsRegistry;
import com.angellight.spacegame.serialization.DataNode;
import com.angellight.spacegame.serialization.SerializationBuffer;
import com.angellight.spacegame.serialization.SerializationParser;
import com.angellight.spacegame.serialization.SerializationRegistry;
import com.angellight.spacegame.world.SimulationEnvironment;
import com.angellight.spacegame.world.Universe;

class IDGeneratorCodecTest {
    @Test
    void standaloneRoundTripRestoresAnIndependentReusableGenerator() {
        GameState original = GameInitializer.createWorld(SimulationEnvironment.EMPTY_SPACE);
        long watermark = original.identification.getCurrentCount();
        SerializationBuffer buffer = new SerializationBuffer();
        buffer.put("Identification", original.identification);
        DataNode root = GameSerialization.createRegistry().bind(SerializationParser.parse(buffer.toString()));

        assertEquals(watermark, root.get("Identification").get("NextID").asLong());
        IDGenerator restored = root.get("Identification").asObject(IDGenerator.class);
        assertNotSame(original.identification, restored);
        assertEquals(watermark, restored.getCurrentCount());
        assertEquals(watermark, restored.nextID());
        assertEquals(watermark, original.identification.getCurrentCount());

        PhysicsRegistry physics = new PhysicsRegistry(restored);
        Universe universe = new Universe(restored, physics);
        GameState adopted = new GameState(restored, universe, physics, SimulationEnvironment.EMPTY_SPACE, 0);
        assertSame(restored, adopted.identification);
        assertEquals(watermark, original.identification.getCurrentCount());
    }

    @Test
    void gameStateFormatContainsIdentificationSection() {
        GameState state = GameInitializer.createWorld(SimulationEnvironment.SOLAR_SYSTEM);
        SerializationBuffer buffer = new SerializationBuffer();
        buffer.put("GameState", state);
        DataNode data = SerializationParser.parse(buffer.toString()).get("GameState");
        assertEquals(state.identification.getCurrentCount(), data.get("Identification").get("NextID").asLong());
        assertFalse(data.children().containsKey("NextID"));
    }

    @Test
    void malformedGeneratorDataIsRejected() {
        assertThrows(IllegalArgumentException.class, new Decode("Identification{\nNextID:-1\n}\n"));
        assertThrows(IllegalArgumentException.class, new Decode("Identification{\nNextID:abc\n}\n"));
        assertThrows(IllegalArgumentException.class, new Decode("Identification{\n}\n"));
    }

    @Test
    void gameStateLoadRequiresExplicitGeneratorCodecRegistration() {
        GameState state = GameInitializer.createWorld(SimulationEnvironment.EMPTY_SPACE);
        SerializationBuffer buffer = new SerializationBuffer();
        buffer.put("GameState", state);
        SerializationRegistry registry = new SerializationRegistry();
        registry.register(GameState.class, new GameState.Codec());
        DataNode root = registry.bind(SerializationParser.parse(buffer.toString()));

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class, new DecodeState(root));
        assertTrue(error.getMessage().contains(IDGenerator.class.getName()));
    }

    private record Decode(String text) implements Executable {
        @Override
        public void execute() {
            GameSerialization.createRegistry().bind(SerializationParser.parse(text)).get("Identification").asObject(IDGenerator.class);
        }
    }

    private record DecodeState(DataNode root) implements Executable {
        @Override
        public void execute() {
            root.get("GameState").asObject(GameState.class);
        }
    }
}
