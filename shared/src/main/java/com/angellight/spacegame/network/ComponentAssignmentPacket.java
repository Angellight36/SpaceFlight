package com.angellight.spacegame.network;

import com.angellight.spacegame.serialization.DataNode;
import com.angellight.spacegame.serialization.SerializationBuffer;
import com.angellight.spacegame.serialization.SerializationCodec;

/** Identifies the structure to follow and the two components available for manual control. */
public record ComponentAssignmentPacket(long structure, long left, long right) implements Packet<ComponentAssignmentPacket> {
    static final SerializationCodec<ComponentAssignmentPacket> CODEC = new Codec();

    public ComponentAssignmentPacket {
        boolean cleared = structure == -1 && left == -1 && right == -1;
        if (!cleared && (structure < 0 || left < 0 || right < 0 || structure == left || structure == right || left == right)) {
            throw new IllegalArgumentException("Component IDs must be distinct and nonnegative");
        }
    }

    /** Returns an assignment that revokes the client's previous control IDs. */
    public static ComponentAssignmentPacket cleared() { return new ComponentAssignmentPacket(-1, -1, -1); }

    public boolean isAssigned() { return structure >= 0; }

    @Override public PacketType getType() { return PacketType.COMPONENT_ASSIGNMENT; }
    @Override public SerializationCodec<ComponentAssignmentPacket> getCodec() { return CODEC; }

    private static final class Codec implements SerializationCodec<ComponentAssignmentPacket> {
        @Override public SerializationBuffer serialize(ComponentAssignmentPacket packet) {
            SerializationBuffer data = new SerializationBuffer();
            data.put("Structure", packet.structure());
            data.put("Left", packet.left());
            data.put("Right", packet.right());
            return data;
        }

        @Override public ComponentAssignmentPacket deserialize(DataNode data) {
            return new ComponentAssignmentPacket(data.get("Structure").asLong(), data.get("Left").asLong(), data.get("Right").asLong());
        }
    }
}
