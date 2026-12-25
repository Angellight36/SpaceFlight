package com.angellight.spacegame.snapshot;

import java.util.ArrayList;
import java.util.List;

import com.angellight.spacegame.construction.ThrottleBinding;
import com.angellight.spacegame.math.Vec3;
import com.angellight.spacegame.serialization.DataNode;
import com.angellight.spacegame.serialization.SerializationBuffer;
import com.angellight.spacegame.serialization.SerializationCodec;

/** Connection and propulsion details for one component in an authoritative publication. */
public record ConstructionSnapshot(long owner, List<Link> links, Thruster thruster) implements SnapshotComponent {
    static final SerializationCodec<ConstructionSnapshot> CODEC = new Codec();

    public ConstructionSnapshot { links = List.copyOf(links); }

    public record Link(long id, long other) { }
    public record Thruster(SnapshotVector direction, SnapshotVector applicationPoint, double maximumForce, double throttle, ThrottleBinding binding) { }

    private static final class Codec implements SerializationCodec<ConstructionSnapshot> {
        @Override
        public SerializationBuffer serialize(ConstructionSnapshot component) {
            SerializationBuffer data = new SerializationBuffer();
            data.put("Owner", component.owner);
            SerializationBuffer links = new SerializationBuffer();
            int index = 0;
            for (Link link : component.links) {
                SerializationBuffer item = new SerializationBuffer();
                item.put("ID", link.id);
                item.put("Other", link.other);
                links.put("Entry" + index++, item);
            }
            links.put("Size", index);
            data.put("Links", links);
            if (component.thruster != null) {
                Thruster force = component.thruster;
                SerializationBuffer thrust = new SerializationBuffer();
                thrust.put("Direction", force.direction.vector());
                thrust.put("ApplicationPoint", force.applicationPoint.vector());
                thrust.put("MaximumForce", force.maximumForce);
                thrust.put("Throttle", force.throttle);
                if (force.binding != null) {
                    thrust.put("Channel", force.binding.channel());
                    thrust.put("Polarity", force.binding.polarity());
                }
                data.put("Thruster", thrust);
            }
            return data;
        }

        @Override
        public ConstructionSnapshot deserialize(DataNode data) {
            List<Link> links = new ArrayList<>();
            for (DataNode link : data.get("Links").entries())
                links.add(new Link(link.get("ID").asLong(), link.get("Other").asLong()));
            DataNode thrust = data.children().get("Thruster");
            Thruster force = null;
            if (thrust != null) {
                DataNode channel = thrust.children().get("Channel");
                ThrottleBinding binding = channel == null ? null : new ThrottleBinding(channel.asEnum(ThrottleBinding.Channel.class), Math.toIntExact(thrust.get("Polarity").asLong()));
                force = new Thruster(vector(thrust, "Direction"), vector(thrust, "ApplicationPoint"), thrust.get("MaximumForce").asDouble(), thrust.get("Throttle").asDouble(), binding);
            }
            return new ConstructionSnapshot(data.get("Owner").asLong(), links, force);
        }

        private SnapshotVector vector(DataNode data, String key) { return SnapshotVector.copyOf(data.get(key).asObject(Vec3.class)); }
    }
}
