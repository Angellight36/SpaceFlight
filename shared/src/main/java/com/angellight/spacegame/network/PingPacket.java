package com.angellight.spacegame.network;

import com.angellight.spacegame.serialization.DataNode;
import com.angellight.spacegame.serialization.SerializationBuffer;
import com.angellight.spacegame.serialization.SerializationCodec;

/** A client-generated RTT probe. Only the originating client needs its send time. */
public record PingPacket(long sequence) implements GameplayPacket<PingPacket> {
    static final SerializationCodec<PingPacket> CODEC = new Codec();

    public PingPacket {
        if (sequence <= 0) {
            throw new IllegalArgumentException("Ping sequence must be positive");
        }
    }

    @Override public PacketType getType() { return PacketType.PING; }
    @Override public SerializationCodec<PingPacket> getCodec() { return CODEC; }

    private static final class Codec implements SerializationCodec<PingPacket> {
        @Override
        public SerializationBuffer serialize(PingPacket value) {
            SerializationBuffer data = new SerializationBuffer();
            data.put("Sequence", value.sequence());
            return data;
        }

        @Override public PingPacket deserialize(DataNode data) { return new PingPacket(data.get("Sequence").asLong()); }
    }
}
