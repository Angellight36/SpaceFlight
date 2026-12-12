package com.angellight.spacegame.network;

import com.angellight.spacegame.serialization.DataNode;
import com.angellight.spacegame.serialization.SerializationBuffer;
import com.angellight.spacegame.serialization.SerializationCodec;

/**
 * Associates the persistent player ID with the persistent ID of its controlled spacecraft.
 *
 * @param playerId persistent object ID of the assigned player
 * @param spacecraftId persistent entity ID of the spacecraft
 */
public record PlayerAssignmentPacket(long playerId, long spacecraftId) implements Packet<PlayerAssignmentPacket> {
    static final SerializationCodec<PlayerAssignmentPacket> CODEC = new Codec();

    /**
     * Creates a client-visible assignment using persistent IDs.
     *
     * @param playerId persistent object ID of the assigned player
     * @param spacecraftId persistent entity ID of the spacecraft
     * @throws IllegalArgumentException if either ID is negative
     */
    public PlayerAssignmentPacket {
        if (playerId < 0 || spacecraftId < 0) {
            throw new IllegalArgumentException("Player and spacecraft IDs must be nonnegative");
        }
    }

    @Override public PacketType getType() { return PacketType.PLAYER_ASSIGNMENT; }
    @Override public SerializationCodec<PlayerAssignmentPacket> getCodec() { return CODEC; }

    private static final class Codec implements SerializationCodec<PlayerAssignmentPacket> {
        @Override
        public SerializationBuffer serialize(PlayerAssignmentPacket packet) {
            SerializationBuffer data = new SerializationBuffer();
            data.put("PlayerID", packet.playerId());
            data.put("SpacecraftID", packet.spacecraftId());
            return data;
        }

        @Override
        public PlayerAssignmentPacket deserialize(DataNode data) {
            return new PlayerAssignmentPacket(data.get("PlayerID").asLong(), data.get("SpacecraftID").asLong());
        }
    }
}
