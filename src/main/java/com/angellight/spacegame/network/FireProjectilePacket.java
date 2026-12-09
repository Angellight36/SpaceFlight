package com.angellight.spacegame.network;

import com.angellight.spacegame.serialization.DataNode;
import com.angellight.spacegame.serialization.SerializationBuffer;
import com.angellight.spacegame.serialization.SerializationCodec;

/**
 * Requests one server-configured shot from the assigned spacecraft; launch parameters are never client supplied.
 *
 * @param spacecraftId persistent entity ID of the spacecraft
 * @param sequence positive client sequence used to discard repeated fire requests
 */
public record FireProjectilePacket(long spacecraftId, long sequence) implements GameplayPacket<FireProjectilePacket> {
    static final SerializationCodec<FireProjectilePacket> CODEC = new Codec();

    /**
     * Creates a fire request for an assigned spacecraft.
     *
     * @param spacecraftId persistent entity ID of the spacecraft
     * @param sequence positive client sequence used to discard repeated fire requests
     * @throws IllegalArgumentException if the fire sequence is nonpositive or the spacecraft ID is invalid
     */
    public FireProjectilePacket {
        if (spacecraftId < 0 || sequence <= 0) {
            throw new IllegalArgumentException("Projectile fire requires a nonnegative spacecraft ID and positive sequence");
        }
    }

    @Override public PacketType getType() { return PacketType.FIRE_PROJECTILE; }
    @Override public SerializationCodec<FireProjectilePacket> getCodec() { return CODEC; }

    private static final class Codec implements SerializationCodec<FireProjectilePacket> {
        @Override public SerializationBuffer serialize(FireProjectilePacket packet) {
            SerializationBuffer data = new SerializationBuffer();
            data.put("SpacecraftID", packet.spacecraftId());
            data.put("Sequence", packet.sequence());
            return data;
        }

        @Override public FireProjectilePacket deserialize(DataNode data) {
            if (data.children().size() != 2) {
                throw new IllegalArgumentException("Projectile fire packet contains unsupported fields");
            }
            return new FireProjectilePacket(data.get("SpacecraftID").asLong(), data.get("Sequence").asLong());
        }
    }
}
