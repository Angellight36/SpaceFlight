package com.angellight.spacegame;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Map;
import com.angellight.spacegame.physics.PhysicalBody;
import com.angellight.spacegame.serialization.DataNode;
import com.angellight.spacegame.serialization.SerializationParser;

/** Separate-process test probe for restoring an allocator watermark from a saved state. */
public final class SerializationReloadProbe {

    private SerializationReloadProbe() { }

    public static void main(String[] arguments) {
        String text = new String(Base64.getDecoder().decode(arguments[0]), StandardCharsets.UTF_8);
        DataNode root = SerializationParser.parse(text);
        long expected = root.get("GameState").get("Identification").get("NextID").asLong();
        GameState state = GameSerialization.createRegistry().bind(root).get("GameState").asObject(GameState.class);
        if (state.identification.getCurrentCount() != expected) {
            throw new AssertionError("Restoration issued replacement IDs or lost the watermark");
        }
        new GameSimulation(state).advance(0.01, 4, Map.of());
        if (state.identification.getCurrentCount() != expected) {
            throw new AssertionError("Simulation issued IDs");
        }
        PhysicalBody next = new PhysicalBody(state.identification, 1);
        if (next.getID() != expected) {
            throw new AssertionError("Allocator reused a saved ID");
        }
        System.out.println("RELOAD_OK");
    }
}
