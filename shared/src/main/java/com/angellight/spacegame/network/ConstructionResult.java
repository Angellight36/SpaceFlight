package com.angellight.spacegame.network;

import com.angellight.spacegame.serialization.DataNode;
import com.angellight.spacegame.serialization.SerializationBuffer;
import com.angellight.spacegame.serialization.SerializationCodec;

/** Reliable acknowledgement of a construction edit. A created component ID is returned when applicable. */
public record ConstructionResult(long generation, long sequence, boolean accepted, long entity, String message) implements Packet<ConstructionResult> {
    static final SerializationCodec<ConstructionResult> CODEC = new Codec();
    @Override public PacketType getType() { return PacketType.CONSTRUCTION_RESULT; }
    @Override public SerializationCodec<ConstructionResult> getCodec() { return CODEC; }

    private static final class Codec implements SerializationCodec<ConstructionResult> {
        @Override
        public SerializationBuffer serialize(ConstructionResult packet) {
            SerializationBuffer data = new SerializationBuffer();
            data.put("Generation", packet.generation);
            data.put("Sequence", packet.sequence);
            data.put("Accepted", packet.accepted);
            data.put("Entity", packet.entity);
            data.put("Message", packet.message);
            return data;
        }

        @Override
        public ConstructionResult deserialize(DataNode data) {
            return new ConstructionResult(data.get("Generation").asLong(), data.get("Sequence").asLong(), data.get("Accepted").asBoolean(), data.get("Entity").asLong(), data.get("Message").asString());
        }
    }
}
