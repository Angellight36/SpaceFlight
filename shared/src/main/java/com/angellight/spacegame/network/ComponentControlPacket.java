package com.angellight.spacegame.network;

import com.angellight.spacegame.serialization.DataNode;
import com.angellight.spacegame.serialization.SerializationBuffer;
import com.angellight.spacegame.serialization.SerializationCodec;

/** Requests a signed operating value for one force component. */
public record ComponentControlPacket(long component, double throttle) implements GameplayPacket<ComponentControlPacket> {
    static final SerializationCodec<ComponentControlPacket> CODEC = new Codec();

    public ComponentControlPacket {
        if (component < 0 || !Double.isFinite(throttle) || throttle < -1 || throttle > 1) throw new IllegalArgumentException("Invalid component control");
    }

    @Override public PacketType getType() { return PacketType.COMPONENT_CONTROL; }
    @Override public SerializationCodec<ComponentControlPacket> getCodec() { return CODEC; }

    private static final class Codec implements SerializationCodec<ComponentControlPacket> {
        @Override public SerializationBuffer serialize(ComponentControlPacket packet) {
            SerializationBuffer data = new SerializationBuffer();
            data.put("Component", packet.component());
            data.put("Throttle", packet.throttle());
            return data;
        }

        @Override public ComponentControlPacket deserialize(DataNode data) {
            if (data.children().size() != 2) throw new IllegalArgumentException("Unsupported component control fields");
            return new ComponentControlPacket(data.get("Component").asLong(), data.get("Throttle").asDouble());
        }
    }
}
