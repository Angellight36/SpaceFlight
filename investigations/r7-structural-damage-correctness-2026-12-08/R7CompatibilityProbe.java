package com.angellight.spacegame.physics;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import com.angellight.spacegame.GameInitializer;
import com.angellight.spacegame.GameSerialization;
import com.angellight.spacegame.GameState;
import com.angellight.spacegame.network.HandshakeChallengePacket;
import com.angellight.spacegame.network.PacketSerializer;
import com.angellight.spacegame.network.WorldSnapshotPacket;
import com.angellight.spacegame.serialization.SerializationBuffer;
import com.angellight.spacegame.serialization.SerializationParser;
import com.angellight.spacegame.snapshot.SnapshotContext;
import com.angellight.spacegame.snapshot.SnapshotGenerator;
import com.angellight.spacegame.world.BodyFactory;
import com.angellight.spacegame.world.CelestialBody;
import com.angellight.spacegame.world.SimulationEnvironment;
import com.angellight.spacegame.world.StarSystem;

public final class R7CompatibilityProbe {
    public static void main(String[] args) throws Exception {
        System.out.println("protocol " + HandshakeChallengePacket.PROTOCOL_VERSION);
        switch (args[0]) {
            case "writeSnapshot" -> writeSnapshot(Path.of(args[1]));
            case "readSnapshot" -> readSnapshot(Path.of(args[1]));
            case "writeLegacySave" -> writeLegacySave(Path.of(args[1]));
            case "readLegacySave" -> readLegacySave(Path.of(args[1]));
            case "writeSolarSave" -> writeSolarSave(Path.of(args[1]));
            case "readSolarSave" -> readSolarSave(Path.of(args[1]));
        }
    }

    private static void writeSnapshot(Path path) throws Exception {
        GameState state = GameInitializer.create(SimulationEnvironment.EMPTY_SPACE);
        SnapshotContext context = new SnapshotContext(1, 0, 1, "empty-space");
        SnapshotGenerator snapshots = new SnapshotGenerator();
        snapshots.publish(state, Map.of(), context);
        Files.writeString(path, PacketSerializer.serialize(new WorldSnapshotPacket(context, snapshots.snapshots())));
    }

    private static void readSnapshot(Path path) throws Exception {
        try {
            WorldSnapshotPacket packet = (WorldSnapshotPacket) PacketSerializer.deserialize(Files.readString(path));
            System.out.println("snapshot entities " + packet.entities().size());
        } catch (IllegalArgumentException invalid) {
            System.out.println("snapshot rejected " + invalid.getMessage());
            if (invalid.getCause() != null) {
                System.out.println("decode cause " + invalid.getCause().getMessage());
            }
        }
    }

    private static void writeLegacySave(Path path) throws Exception {
        GameState state = GameInitializer.create(SimulationEnvironment.EMPTY_SPACE);
        state.getFirstPlayer().spacecraft().physicalBody.getCollider().fail();
        writeSave(path, state, true);
    }

    private static void writeSolarSave(Path path) throws Exception {
        writeSave(path, GameInitializer.create(SimulationEnvironment.SOLAR_SYSTEM), false);
    }

    private static void writeSave(Path path, GameState state, boolean omitWreck) throws Exception {
        SerializationBuffer data = new SerializationBuffer();
        data.put("State", state);
        String serialized = data.toString();
        if (omitWreck) {
            serialized = serialized.replaceAll("(?m)^ +Wreck:[^\\r\\n]*\\R", "");
        }
        Files.writeString(path, serialized);
    }

    private static GameState readSave(Path path) throws Exception {
        return GameSerialization.createRegistry().bind(SerializationParser.parse(Files.readString(path))).get("State").asObject(GameState.class);
    }

    private static void readLegacySave(Path path) throws Exception {
        GameState state = readSave(path);
        var ship = state.getFirstPlayer().spacecraft();
        System.out.printf("wreck=%s colliderFailed=%s collidableCore=%s%n", ship.isWreck(), ship.physicalBody.getCollider().isFailed(), ship.physicalBody.getCollider().containsEffective(0, 0));
    }

    private static void readSolarSave(Path path) throws Exception {
        inspectSolar("new", GameInitializer.create(SimulationEnvironment.SOLAR_SYSTEM));
        inspectSolar("loaded", readSave(path));
    }

    private static void inspectSolar(String label, GameState state) throws Exception {
        for (StarSystem system : state.universe.starSystems) {
            for (CelestialBody body : system.bodies) {
                if (body.getKind() != CelestialBody.Kind.PLANET) {
                    continue;
                }
                Object structure = PhysicalBody.class.getMethod("getStructuralIntegrity").invoke(body.physicalBody);
                Object structureShip = PhysicalBody.class.getMethod("getStructuralIntegrity").invoke(state.getFirstPlayer().spacecraft().physicalBody);
                System.out.printf("solar %s planetMaterial=%s shipMaterial=%s%n", label, structure != null, structureShip != null);
                return;
            }
        }
    }
}
