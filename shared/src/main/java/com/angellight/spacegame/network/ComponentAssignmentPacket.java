package com.angellight.spacegame.network;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

import com.angellight.spacegame.serialization.DataNode;
import com.angellight.spacegame.serialization.SerializationBuffer;
import com.angellight.spacegame.serialization.SerializationCodec;

/** Identifies a structure and its ordered flight control components. */
public record ComponentAssignmentPacket(long structure, List<Long> components) implements Packet<ComponentAssignmentPacket> {
    public static final int CONTROL_COUNT = 9;
    static final SerializationCodec<ComponentAssignmentPacket> CODEC = new Codec();

    public ComponentAssignmentPacket {
        components = List.copyOf(components);
        boolean cleared = structure == -1 && components.isEmpty();
        if (!cleared && (structure < 0 || components.size() != CONTROL_COUNT || new HashSet<>(components).size() != CONTROL_COUNT || components.contains(structure))) throw new IllegalArgumentException("Invalid control assignment");
        for (long id : components) if (id < 0) throw new IllegalArgumentException("Invalid component ID");
    }

    public static ComponentAssignmentPacket cleared() { return new ComponentAssignmentPacket(-1, List.of()); }
    public boolean isAssigned() { return structure >= 0; }
    @Override public PacketType getType() { return PacketType.COMPONENT_ASSIGNMENT; }
    @Override public SerializationCodec<ComponentAssignmentPacket> getCodec() { return CODEC; }

    private static final class Codec implements SerializationCodec<ComponentAssignmentPacket> {
        @Override public SerializationBuffer serialize(ComponentAssignmentPacket packet) {
            SerializationBuffer data = new SerializationBuffer();
            data.put("Structure", packet.structure());
            data.putIDs("Components", packet.components());
            return data;
        }

        @Override public ComponentAssignmentPacket deserialize(DataNode data) {
            List<Long> components = new ArrayList<>();
            for (DataNode entry : data.get("Components").entries()) components.add(entry.asLong());
            return new ComponentAssignmentPacket(data.get("Structure").asLong(), components);
        }
    }
}
