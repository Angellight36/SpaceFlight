package com.angellight.spacegame.network;

import com.angellight.spacegame.serialization.DataNode;
import com.angellight.spacegame.serialization.SerializationBuffer;
import com.angellight.spacegame.serialization.SerializationCodec;

/**
 * Requests a replacement only for the currently assigned failed spacecraft.
 *
 * @param spacecraftId persistent entity ID of the currently assigned wreck
 */
public record RespawnRequestPacket(long spacecraftId) implements GameplayPacket<RespawnRequestPacket> {
    static final SerializationCodec<RespawnRequestPacket> CODEC = new Codec();

    /**
     * Binds a respawn request to a specific wreck assignment.
     *
     * @param spacecraftId persistent entity ID of the currently assigned wreck
     * @throws IllegalArgumentException if the spacecraft ID is negative
     */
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
