package com.angellight.spacegame.snapshot;

import com.angellight.spacegame.math.Quaternion;
import com.angellight.spacegame.math.Vec3;
import com.angellight.spacegame.serialization.DataNode;
import com.angellight.spacegame.serialization.SerializationBuffer;
import com.angellight.spacegame.serialization.SerializationCodec;

/** Origin pose relative to the nearest published ancestor. The universe is the implicit root. */
public record FrameSnapshot(long parent, SnapshotVector position, SnapshotRotation rotation) implements SnapshotComponent {
    static final SerializationCodec<FrameSnapshot> CODEC = new Codec();

    private static final class Codec implements SerializationCodec<FrameSnapshot> {
        @Override
        public SerializationBuffer serialize(FrameSnapshot frame) {
            SerializationBuffer data = new SerializationBuffer();
            data.put("Parent", frame.parent);
            data.put("Position", frame.position.vector());
            data.put("Rotation", frame.rotation.quaternion());
            return data;
        }

        @Override
        public FrameSnapshot deserialize(DataNode data) {
            return new FrameSnapshot(data.get("Parent").asLong(), SnapshotVector.copyOf(data.get("Position").asObject(Vec3.class)), SnapshotRotation.copyOf(data.get("Rotation").asObject(Quaternion.class)));
        }
    }
}
