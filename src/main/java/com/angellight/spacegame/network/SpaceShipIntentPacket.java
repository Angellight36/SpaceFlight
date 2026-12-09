package com.angellight.spacegame.network;

import java.util.Objects;
import com.angellight.spacegame.serialization.DataNode;
import com.angellight.spacegame.serialization.SerializationBuffer;
import com.angellight.spacegame.serialization.SerializationCodec;
import com.angellight.spacegame.ship.SpaceShipIntent;

/**
 * Carries bounded thrust power and a heading target for the assigned spacecraft.
 *
 * @param intent current throttle and steering request
 * @param sequence client command sequence, or zero when acknowledgment tracking is disabled
 * @param spacecraftId target spacecraft entity ID, or {@code -1} when unspecified
 */
public record SpaceShipIntentPacket(SpaceShipIntent intent, long sequence, long spacecraftId) implements GameplayPacket<SpaceShipIntentPacket> {
    static final SerializationCodec<SpaceShipIntentPacket> CODEC = new Codec();

    /**
     * Creates a spacecraft control message with optional assignment and sequence metadata.
     *
     * @param intent current throttle and steering request
     * @param sequence client command sequence, or zero when acknowledgment tracking is disabled
     * @param spacecraftId target spacecraft entity ID, or {@code -1} when unspecified
     * @throws IllegalArgumentException if the sequence is negative or the spacecraft ID is below {@code -1}
     */
    public SpaceShipIntentPacket {
        Objects.requireNonNull(intent, "intent");
        if (sequence < 0) {
            throw new IllegalArgumentException("Intent sequence must be nonnegative");
        }
        if (spacecraftId < -1) {
            throw new IllegalArgumentException("Invalid spacecraft ID");
        }
    }

    /**
     * Creates a control message with no explicit assignment or acknowledgment tracking.
     *
     * @param intent current throttle and steering request
     * @throws IllegalArgumentException if the sequence is negative or the spacecraft ID is below {@code -1}
     */
    public SpaceShipIntentPacket(SpaceShipIntent intent) {
        this(intent, 0, -1);
    }

    /**
     * Creates a sequenced control message with no explicit assignment.
     *
     * @param intent current throttle and steering request
     * @param sequence client command sequence, or zero when acknowledgment tracking is disabled
     * @throws IllegalArgumentException if the sequence is negative or the spacecraft ID is below {@code -1}
     */
    public SpaceShipIntentPacket(SpaceShipIntent intent, long sequence) { this(intent, sequence, -1); }

    @Override public PacketType getType() { return PacketType.SHIP_INTENT; }
    @Override public SerializationCodec<SpaceShipIntentPacket> getCodec() { return CODEC; }

    private static final class Codec implements SerializationCodec<SpaceShipIntentPacket> {
        @Override
        public SerializationBuffer serialize(SpaceShipIntentPacket packet) {
            SerializationBuffer data = new SerializationBuffer();
            data.put("Power", packet.intent().power());
            data.put("DesiredHeading", packet.intent().desiredHeadingRadians());
            data.put("HeadingReferenceAngularVelocity", packet.intent().headingReferenceAngularVelocity());
            if (packet.sequence() != 0) {
                data.put("Sequence", packet.sequence());
            }
            if (packet.spacecraftId() >= 0) {
                data.put("SpacecraftID", packet.spacecraftId());
            }
            return data;
        }

        @Override
        public SpaceShipIntentPacket deserialize(DataNode data) {
            DataNode sequence = data.children().get("Sequence");
            DataNode craft = data.children().get("SpacecraftID");
            if (data.children().containsKey("Force") || data.children().containsKey("Offset")) {
                throw new IllegalArgumentException("Ship intent cannot contain force or offset");
            }
            return new SpaceShipIntentPacket(new SpaceShipIntent(data.get("Power").asDouble(), data.get("DesiredHeading").asDouble(), data.get("HeadingReferenceAngularVelocity").asDouble()), sequence == null ? 0 : sequence.asLong(), craft == null ? -1 : craft.asLong());
        }
    }
}
