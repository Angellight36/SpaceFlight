package com.angellight.spacegame.network;

import com.angellight.spacegame.serialization.DataNode;
import com.angellight.spacegame.serialization.SerializationBuffer;
import com.angellight.spacegame.serialization.SerializationCodec;

/** Requests a replacement only for the currently assigned failed spacecraft. */
public record RespawnRequestPacket(long spacecraftId) implements Packet<RespawnRequestPacket> {
    static final SerializationCodec<RespawnRequestPacket> CODEC = new Codec();

    public RespawnRequestPacket {
        if (spacecraftId < 0) {
            throw new IllegalArgumentException("Spacecraft ID must be nonnegative");
        }
    }

    @Override public PacketType getType() { return PacketType.RESPAWN_REQUEST; }
    @Override public SerializationCodec<RespawnRequestPacket> getCodec() { return CODEC; }

    private static final class Codec implements SerializationCodec<RespawnRequestPacket> {
        @Override public SerializationBuffer serialize(RespawnRequestPacket packet) {
            SerializationBuffer data = new SerializationBuffer();
            data.put("SpacecraftID", packet.spacecraftId());
            return data;
        }
        @Override public RespawnRequestPacket deserialize(DataNode data) {
            return new RespawnRequestPacket(data.get("SpacecraftID").asLong());
        }
    }
}
