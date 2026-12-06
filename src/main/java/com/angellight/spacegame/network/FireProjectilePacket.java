package com.angellight.spacegame.network;

import com.angellight.spacegame.serialization.DataNode;
import com.angellight.spacegame.serialization.SerializationBuffer;
import com.angellight.spacegame.serialization.SerializationCodec;

/** Requests one server-configured shot from the assigned spacecraft; launch parameters are never client supplied. */
public record FireProjectilePacket(long spacecraftId, long sequence) implements Packet<FireProjectilePacket> {
    static final SerializationCodec<FireProjectilePacket> CODEC = new Codec();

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
