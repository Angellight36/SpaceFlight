package com.angellight.spacegame.network;

import com.angellight.spacegame.serialization.DataNode;
import com.angellight.spacegame.serialization.SerializationBuffer;
import com.angellight.spacegame.serialization.SerializationCodec;

/**
 * Carries a requested simulation time multiplier, including zero for pause.
 *
 * @param multiplier requested ratio of simulated seconds to wall-clock seconds
 */
public record TimeAccelerationPacket(float multiplier) implements GameplayPacket<TimeAccelerationPacket> {
    static final SerializationCodec<TimeAccelerationPacket> CODEC = new Codec();

    /**
     * Creates a request carrying the desired simulation rate.
     *
     * @param multiplier requested ratio of simulated seconds to wall-clock seconds
     * @throws IllegalArgumentException if the multiplier is negative or nonfinite
     */
    public TimeAccelerationPacket {
        if (!Float.isFinite(multiplier) || multiplier < 0) {
            throw new IllegalArgumentException("Time multiplier must be finite and nonnegative");
        }
    }

    @Override public PacketType getType() { return PacketType.TIME_ACCELERATION; }
    @Override public SerializationCodec<TimeAccelerationPacket> getCodec() { return CODEC; }

    private static final class Codec implements SerializationCodec<TimeAccelerationPacket> {
        @Override
        public SerializationBuffer serialize(TimeAccelerationPacket packet) {
            SerializationBuffer data = new SerializationBuffer();
            data.put("Multiplier", (double) packet.multiplier());
            return data;
        }

        @Override
        public TimeAccelerationPacket deserialize(DataNode data) {
            double value = data.get("Multiplier").asDouble();
            if (value < 0 || value > Float.MAX_VALUE) {
                throw new IllegalArgumentException("Time multiplier is outside the nonnegative float range");
            }
            return new TimeAccelerationPacket((float) value);
        }
    }
}
