package com.angellight.spacegame.network;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.HashMap;
import java.util.TreeMap;
import java.util.Objects;
import java.util.Set;

import com.angellight.spacegame.serialization.DataNode;
import com.angellight.spacegame.serialization.SerializationBuffer;
import com.angellight.spacegame.serialization.SerializationCodec;
import com.angellight.spacegame.snapshot.EntitySnapshot;
import com.angellight.spacegame.snapshot.SnapshotCodecs;
import com.angellight.spacegame.snapshot.SnapshotContext;

/**
 * Carries one complete entity publication and its common snapshot context.
 *
 * @param context shared authoritative time and update metadata
 * @param entities full set of entities from this publication, all sharing the supplied context
 * @param appliedIntents latest positive applied control sequences keyed by spacecraft entity ID
 * @param producedNanos sender-local monotonic publication timestamp in nanoseconds, or {@code null} if disabled
 */
public record WorldSnapshotPacket(SnapshotContext context, List<EntitySnapshot> entities, Map<Long, Long> appliedIntents, Long producedNanos) implements Packet<WorldSnapshotPacket> {
    static final SerializationCodec<WorldSnapshotPacket> CODEC = new Codec();

    /**
     * Validates and freezes a complete server publication for transmission.
     *
     * @param context shared authoritative time and update metadata
     * @param entities full set of entities from this publication, all sharing the supplied context
     * @param appliedIntents latest positive applied control sequences keyed by spacecraft entity ID
     * @param producedNanos sender-local monotonic publication timestamp in nanoseconds, or {@code null} if
     *     disabled
     * @throws IllegalArgumentException if context values, entity identities or applied intent acknowledgments are
     *     inconsistent
     */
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
        appliedIntents = Map.copyOf(appliedIntents);
        for (var entry : appliedIntents.entrySet()) {
            if (!ids.contains(entry.getKey()) || entry.getValue() < 1) {
                throw new IllegalArgumentException("Invalid snapshot intent acknowledgement");
            }
        }
    }

    /**
     * Creates a publication without control acknowledgments or a diagnostic timestamp.
     *
     * @param context shared authoritative time and update metadata
     * @param entities full set of entities from this publication, all sharing the supplied context
     * @throws IllegalArgumentException if context values, entity identities or applied intent acknowledgments are
     *     inconsistent
     */
    public WorldSnapshotPacket(SnapshotContext context, List<EntitySnapshot> entities) {
        this(context, entities, Map.of(), null);
    }

    /**
     * Creates a publication with control acknowledgments and no diagnostic timestamp.
     *
     * @param context shared authoritative time and update metadata
     * @param entities full set of entities from this publication, all sharing the supplied context
     * @param appliedIntents latest positive applied control sequences keyed by spacecraft entity ID
     * @throws IllegalArgumentException if context values, entity identities or applied intent acknowledgments are
     *     inconsistent
     */
    public WorldSnapshotPacket(SnapshotContext context, List<EntitySnapshot> entities, Map<Long, Long> appliedIntents) {
        this(context, entities, appliedIntents, null);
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
            if (!packet.appliedIntents().isEmpty()) {
                SerializationBuffer acks = new SerializationBuffer();
                int index = 0;
                for (var ack : new TreeMap<>(packet.appliedIntents()).entrySet()) {
                    SerializationBuffer entry = new SerializationBuffer();
                    entry.put("Ship", ack.getKey());
                    entry.put("Sequence", ack.getValue());
                    acks.put("Entry" + index++, entry);
                }
                acks.put("Size", index);
                data.put("AppliedIntents", acks);
            }
            return data;
        }

        @Override
        public WorldSnapshotPacket deserialize(DataNode data) {
            SnapshotContext context = data.get("Context").asObject(SnapshotContext.class);
            List<EntitySnapshot> entities = new ArrayList<>();
            for (DataNode entity : data.get("Entities").entries()) entities.add(SnapshotCodecs.deserializeEntity(entity, context));
            Map<Long, Long> acks = new HashMap<>();
            DataNode dataAcks = data.children().get("AppliedIntents");
            if (dataAcks != null) {
                for (DataNode entry : dataAcks.entries()) {
                    if (acks.putIfAbsent(entry.get("Ship").asLong(), entry.get("Sequence").asLong()) != null) {
                        throw new IllegalArgumentException("Duplicate snapshot acknowledgement");
                    }
                }
            }
            DataNode produced = data.children().get("ProducedNanos");
            return new WorldSnapshotPacket(context, entities, acks, produced == null ? null : produced.asLong());
        }
    }
}
