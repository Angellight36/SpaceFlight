package com.angellight.spacegame;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import com.angellight.spacegame.serialization.DataNode;
import com.angellight.spacegame.serialization.SerializationParser;
import com.angellight.spacegame.world.CelestialBody;

/** Separate-process test probe for restoring an allocator watermark from a saved state. */
public final class SerializationReloadProbe {

    private SerializationReloadProbe() { }

    public static void main(String[] arguments) throws Exception {
        String encoded = Files.readString(Path.of(arguments[0]));
        String text = new String(Base64.getDecoder().decode(encoded), StandardCharsets.UTF_8);
        DataNode root = SerializationParser.parse(text);
        long expected = root.get("GameState").get("Identification").get("NextID").asLong();
        GameState state = GameSerialization.createRegistry().bind(root).get("GameState").asObject(GameState.class);
        if (state.identification.getCurrentCount() != expected) {
            throw new AssertionError("Restoration issued replacement IDs or lost the watermark");
        }
        try (GameSimulation simulation = new GameSimulation(state)) {
            simulation.advance(0.01, 4);
        }
        if (state.identification.getCurrentCount() != expected) {
            throw new AssertionError("Simulation issued IDs");
        }
        CelestialBody next = new CelestialBody(state.identification, CelestialBody.Kind.ASTEROID, 1, 1);
        if (next.getID().getValue() != expected) {
            throw new AssertionError("Allocator reused a saved ID");
        }
        System.out.println("RELOAD_OK");
    }
}
