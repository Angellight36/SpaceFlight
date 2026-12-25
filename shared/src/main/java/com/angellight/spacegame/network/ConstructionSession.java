package com.angellight.spacegame.network;

import com.angellight.spacegame.math.Vec3;
import com.angellight.spacegame.serialization.DataNode;
import com.angellight.spacegame.serialization.SerializationBuffer;
import com.angellight.spacegame.serialization.SerializationCodec;
import com.angellight.spacegame.snapshot.SnapshotVector;

/** Announces the current construction generation and an optional unoccupied starting orbit. */
public record ConstructionSession(long generation, long owner, long firstUpdate, long universe, long orbitFrame, SnapshotVector orbitPosition) implements Packet<ConstructionSession> {
    static final SerializationCodec<ConstructionSession> CODEC = new Codec();

    @Override public PacketType getType() { return PacketType.CONSTRUCTION_SESSION; }
    @Override public SerializationCodec<ConstructionSession> getCodec() { return CODEC; }

    private static final class Codec implements SerializationCodec<ConstructionSession> {
        @Override
        public SerializationBuffer serialize(ConstructionSession packet) {
            SerializationBuffer data = new SerializationBuffer();
            data.put("Generation", packet.generation);
            data.put("Owner", packet.owner);
            data.put("FirstUpdate", packet.firstUpdate);
            data.put("Universe", packet.universe);
            data.put("OrbitFrame", packet.orbitFrame);
            data.put("OrbitPosition", packet.orbitPosition.vector());
            return data;
        }

        @Override
        public ConstructionSession deserialize(DataNode data) {
            return new ConstructionSession(data.get("Generation").asLong(), data.get("Owner").asLong(), data.get("FirstUpdate").asLong(), data.get("Universe").asLong(), data.get("OrbitFrame").asLong(), SnapshotVector.copyOf(data.get("OrbitPosition").asObject(Vec3.class)));
        }
    }
}
