package com.angellight.spacegame.network;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import com.angellight.spacegame.serialization.DataNode;
import com.angellight.spacegame.serialization.SerializationBuffer;
import com.angellight.spacegame.serialization.SerializationCodec;
import com.angellight.spacegame.snapshot.EntitySnapshot;
import com.angellight.spacegame.snapshot.SnapshotCodecs;
import com.angellight.spacegame.snapshot.SnapshotContext;

/** Carries one complete celestial publication and its shared snapshot context. */
public record WorldSnapshotPacket(SnapshotContext context, List<EntitySnapshot> entities, Long producedNanos) implements Packet<WorldSnapshotPacket> {
    static final SerializationCodec<WorldSnapshotPacket> CODEC = new Codec();

    /** Validates and freezes a complete server publication for transmission. */
    public WorldSnapshotPacket {
        Objects.requireNonNull(context, "context");
        if (context.update() < 0 || !Double.isFinite(context.simulationSeconds()) || context.simulationSeconds() < 0) {
            throw new IllegalArgumentException("Snapshot update and simulation seconds must be finite and nonnegative");
        }
        if (!Float.isFinite(context.timeAcceleration()) || context.timeAcceleration() < 0) {
            throw new IllegalArgumentException("Snapshot time acceleration must be finite and nonnegative");
        }
        Objects.requireNonNull(context.environment(), "environment");
        entities = List.copyOf(entities);
        Set<Long> ids = new HashSet<>();
        for (EntitySnapshot entity : entities) {
            if (!context.equals(entity.context())) {
                throw new IllegalArgumentException("Entity snapshot context does not match the world snapshot");
            }
            long id = entity.identity().id();
            if (id < 0 || !ids.add(id)) {
                throw new IllegalArgumentException("Invalid or duplicate entity snapshot ID: " + id);
            }
        }
    }

    /** Creates a publication without a diagnostic timestamp. */
    public WorldSnapshotPacket(SnapshotContext context, List<EntitySnapshot> entities) {
        this(context, entities, null);
    }

    @Override public PacketType getType() { return PacketType.WORLD_SNAPSHOT; }
    @Override public SerializationCodec<WorldSnapshotPacket> getCodec() { return CODEC; }

    private static final class Codec implements SerializationCodec<WorldSnapshotPacket> {
        @Override
        public SerializationBuffer serialize(WorldSnapshotPacket packet) {
            SerializationBuffer data = new SerializationBuffer();
            data.put("Context", SnapshotCodecs.CONTEXT.serialize(packet.context()));
            if (packet.producedNanos() != null) {
                data.put("ProducedNanos", packet.producedNanos());
            }
            SerializationBuffer entities = new SerializationBuffer();
            for (int index = 0; index < packet.entities().size(); index++) {
                entities.put("Entry" + index, SnapshotCodecs.serializeEntity(packet.entities().get(index)));
            }
            entities.put("Size", packet.entities().size());
            data.put("Entities", entities);
            return data;
        }

        @Override
        public WorldSnapshotPacket deserialize(DataNode data) {
            SnapshotContext context = data.get("Context").asObject(SnapshotContext.class);
            List<EntitySnapshot> entities = new ArrayList<>();
            for (DataNode entity : data.get("Entities").entries()) {
                entities.add(SnapshotCodecs.deserializeEntity(entity, context));
            }
            DataNode produced = data.children().get("ProducedNanos");
            return new WorldSnapshotPacket(context, entities, produced == null ? null : produced.asLong());
        }
    }
}
