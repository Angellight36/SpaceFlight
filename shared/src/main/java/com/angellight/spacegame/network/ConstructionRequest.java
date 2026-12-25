package com.angellight.spacegame.network;

import java.util.Objects;

import com.angellight.spacegame.construction.ComponentPreset;
import com.angellight.spacegame.construction.ThrottleBinding;
import com.angellight.spacegame.math.Quaternion;
import com.angellight.spacegame.math.Vec3;
import com.angellight.spacegame.serialization.DataNode;
import com.angellight.spacegame.serialization.SerializationBuffer;
import com.angellight.spacegame.serialization.SerializationCodec;
import com.angellight.spacegame.snapshot.SnapshotRotation;
import com.angellight.spacegame.snapshot.SnapshotVector;

/** Client intent within one server world generation and one ordered request stream. */
public record ConstructionRequest(long generation, long sequence, Edit edit) implements GameplayPacket<ConstructionRequest> {
    static final SerializationCodec<ConstructionRequest> CODEC = new Codec();

    public ConstructionRequest {
        if (generation <= 0 || sequence <= 0)
            throw new IllegalArgumentException("Invalid construction request sequence");
        Objects.requireNonNull(edit, "edit");
    }

    public enum Joint { POINT, HINGE, RIGID }
    public sealed interface Edit permits Place, Move, Remove, Attach, Detach, Configure, Throttle { }
    /** Orbit site placement adds an offset to the server's planet-relative starting location. */
    public record Place(ComponentPreset preset, long frame, boolean orbit, SnapshotVector position, SnapshotRotation rotation) implements Edit { }
    /** Explicit sandbox relocation of an unconstrained component. */
    public record Move(long component, long frame, SnapshotVector position, SnapshotRotation rotation) implements Edit { }
    public record Remove(long component) implements Edit { }
    /** Attachment is defined in the first component's origin axes. */
    public record Attach(long first, long second, SnapshotVector point, SnapshotVector normal, Joint joint) implements Edit { }
    /** A negative point ID removes all points between two endpoints. */
    public record Detach(long first, long second, long point) implements Edit { }
    public record Configure(long component, ThrottleBinding binding, SnapshotVector direction, double maximumForce) implements Edit { }
    /** Set a signed input channel or an individual thruster when channel is absent. */
    public record Throttle(long component, ThrottleBinding.Channel channel, double value) implements Edit { }

    @Override public PacketType getType() { return PacketType.CONSTRUCTION_REQUEST; }
    @Override public SerializationCodec<ConstructionRequest> getCodec() { return CODEC; }

    private enum Type { PLACE, MOVE, REMOVE, ATTACH, DETACH, CONFIGURE, THROTTLE }

    private static final class Codec implements SerializationCodec<ConstructionRequest> {
        @Override
        public SerializationBuffer serialize(ConstructionRequest packet) {
            SerializationBuffer data = new SerializationBuffer();
            data.put("Generation", packet.generation);
            data.put("Sequence", packet.sequence);
            Edit edit = packet.edit;
            if (edit instanceof Place place) {
                data.put("Type", Type.PLACE);
                data.put("Preset", place.preset);
                data.put("Orbit", place.orbit);
                putPose(data, place.frame, place.position, place.rotation);
            } else if (edit instanceof Move move) {
                data.put("Type", Type.MOVE);
                data.put("Component", move.component);
                putPose(data, move.frame, move.position, move.rotation);
            } else if (edit instanceof Remove remove) {
                data.put("Type", Type.REMOVE);
                data.put("Component", remove.component);
            } else if (edit instanceof Attach attach) {
                data.put("Type", Type.ATTACH);
                data.put("First", attach.first);
                data.put("Second", attach.second);
                data.put("Point", attach.point.vector());
                data.put("Normal", attach.normal.vector());
                data.put("Joint", attach.joint);
            } else if (edit instanceof Detach detach) {
                data.put("Type", Type.DETACH);
                data.put("First", detach.first);
                data.put("Second", detach.second);
                data.put("PointID", detach.point);
            } else if (edit instanceof Configure configure) {
                data.put("Type", Type.CONFIGURE);
                data.put("Component", configure.component);
                if (configure.binding != null) {
                    data.put("Channel", configure.binding.channel());
                    data.put("Polarity", configure.binding.polarity());
                }
                data.put("Direction", configure.direction.vector());
                data.put("Maximum", configure.maximumForce);
            } else if (edit instanceof Throttle throttle) {
                data.put("Type", Type.THROTTLE);
                data.put("Component", throttle.component);
                if (throttle.channel != null)
                    data.put("Channel", throttle.channel);
                data.put("Value", throttle.value);
            }
            return data;
        }

        @Override
        public ConstructionRequest deserialize(DataNode data) {
            Edit edit = switch (data.get("Type").asEnum(Type.class)) {
                case PLACE -> new Place(data.get("Preset").asEnum(ComponentPreset.class), id(data, "Frame"), data.get("Orbit").asBoolean(), vector(data, "Position"), rotation(data));
                case MOVE -> new Move(id(data, "Component"), id(data, "Frame"), vector(data, "Position"), rotation(data));
                case REMOVE -> new Remove(id(data, "Component"));
                case ATTACH -> new Attach(id(data, "First"), id(data, "Second"), vector(data, "Point"), vector(data, "Normal"), data.get("Joint").asEnum(Joint.class));
                case DETACH -> new Detach(id(data, "First"), id(data, "Second"), id(data, "PointID"));
                case CONFIGURE -> new Configure(id(data, "Component"), binding(data), vector(data, "Direction"), data.get("Maximum").asDouble());
                case THROTTLE -> new Throttle(id(data, "Component"), channel(data), data.get("Value").asDouble());
            };
            return new ConstructionRequest(id(data, "Generation"), id(data, "Sequence"), edit);
        }
    }

    static ThrottleBinding.Channel channel(DataNode data) {
        DataNode value = data.children().get("Channel");
        return value == null ? null : value.asEnum(ThrottleBinding.Channel.class);
    }

    private static ThrottleBinding binding(DataNode data) {
        var channel = channel(data);
        if (channel == null)
            return null;
        long polarity = id(data, "Polarity");
        if (polarity != -1 && polarity != 1)
            throw new IllegalArgumentException("Polarity must be +1 or -1");
        return new ThrottleBinding(channel, (int) polarity);
    }

    private static long id(DataNode data, String key) { return data.get(key).asLong(); }
    private static SnapshotVector vector(DataNode data, String key) { return SnapshotVector.copyOf(data.get(key).asObject(Vec3.class)); }
    private static SnapshotRotation rotation(DataNode data) { return SnapshotRotation.copyOf(data.get("Rotation").asObject(Quaternion.class)); }

    private static void putPose(SerializationBuffer data, long frame, SnapshotVector position, SnapshotRotation rotation) {
        data.put("Frame", frame);
        data.put("Position", position.vector());
        data.put("Rotation", rotation.quaternion());
    }
}
