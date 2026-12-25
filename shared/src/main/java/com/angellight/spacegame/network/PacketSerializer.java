package com.angellight.spacegame.network;

import java.util.Map;
import java.util.Objects;

import com.angellight.spacegame.math.Vec3;
import com.angellight.spacegame.serialization.DataNode;
import com.angellight.spacegame.serialization.SerializationBuffer;
import com.angellight.spacegame.serialization.SerializationCodec;
import com.angellight.spacegame.serialization.SerializationParser;
import com.angellight.spacegame.serialization.SerializationRegistry;
import com.angellight.spacegame.snapshot.SnapshotCodecs;

/** Reads and writes application packet envelopes using the named-section format. */
public final class PacketSerializer {
    private static final int MAX_SECTION_DEPTH = 32;
    private static final String SNAPSHOT_UPDATE_PREFIX = "Type:WORLD_SNAPSHOT\nPayload{\n    Context{\n        Update:";
    private static final Map<PacketType, Binding<?>> TYPES = Map.ofEntries(Map.entry(PacketType.CONSTRUCTION_REQUEST, new Binding<>(ConstructionRequest.class, ConstructionRequest.CODEC)), Map.entry(PacketType.CONSTRUCTION_SESSION, new Binding<>(ConstructionSession.class, ConstructionSession.CODEC)), Map.entry(PacketType.CONSTRUCTION_RESULT, new Binding<>(ConstructionResult.class, ConstructionResult.CODEC)), Map.entry(PacketType.COMPONENT_ASSIGNMENT, new Binding<>(ComponentAssignmentPacket.class, ComponentAssignmentPacket.CODEC)), Map.entry(PacketType.COMPONENT_CONTROL, new Binding<>(ComponentControlPacket.class, ComponentControlPacket.CODEC)), Map.entry(PacketType.TIME_ACCELERATION, new Binding<>(TimeAccelerationPacket.class, TimeAccelerationPacket.CODEC)), Map.entry(PacketType.PLAYER_ASSIGNMENT, new Binding<>(PlayerAssignmentPacket.class, PlayerAssignmentPacket.CODEC)), Map.entry(PacketType.WORLD_SNAPSHOT, new Binding<>(WorldSnapshotPacket.class, WorldSnapshotPacket.CODEC)), Map.entry(PacketType.PING, new Binding<>(PingPacket.class, PingPacket.CODEC)), Map.entry(PacketType.PONG, new Binding<>(PongPacket.class, PongPacket.CODEC)), Map.entry(PacketType.RESPAWN_REQUEST, new Binding<>(RespawnRequestPacket.class, RespawnRequestPacket.CODEC)), Map.entry(PacketType.HANDSHAKE_CHALLENGE, new Binding<>(HandshakeChallengePacket.class, HandshakeChallengePacket.CODEC)), Map.entry(PacketType.HANDSHAKE_RESPONSE, new Binding<>(HandshakeResponsePacket.class, HandshakeResponsePacket.CODEC)), Map.entry(PacketType.FIRE_PROJECTILE, new Binding<>(FireProjectilePacket.class, FireProjectilePacket.CODEC)));
    private static final SerializationRegistry CODECS = createRegistry();

    private PacketSerializer() { }

    /**
     * Encodes an envelope with a stable packet type and a nested codec payload.
     *
     * @param packet concrete packet consistent with its registered wire identifier
     * @return text envelope carrying the packet identifier and encoded fields
     */
    public static String serialize(Packet<?> packet) {
        Objects.requireNonNull(packet, "packet");
        PacketType type = packet.getType();
        SerializationBuffer envelope = new SerializationBuffer();
        envelope.put("Type", type);
        binding(type).write(envelope, packet);
        return envelope.toString();
    }

    /**
     * Decodes one packet using its type tag, rejecting invalid envelopes or payloads.
     *
     * @param text complete packet envelope text
     * @return validated concrete packet selected by the envelope's type tag
     * @throws IllegalArgumentException if the envelope, type or payload is invalid
     */
    public static Packet<?> deserialize(String text) {
        return deserialize(text, false);
    }

    /**
     * Reads the canonical snapshot header without parsing its entities. A negative result
     * sends noncanonical input through the full decoder. This is only a selection hint.
     */
    public static long snapshotUpdateHint(String text) {
        if (!text.startsWith(SNAPSHOT_UPDATE_PREFIX)) {
            return -1;
        }
        int begin = SNAPSHOT_UPDATE_PREFIX.length();
        int end = text.indexOf('\n', begin);
        if (end < 0 || end - begin > 19) {
            return -1;
        }
        try {
            return Long.parseLong(text, begin, end, 10);
        } catch (NumberFormatException invalid) {
            return -1;
        }
    }

    /** Decodes only the packet types that connected clients may send to the server. */
    public static GameplayPacket<?> deserializeGameplay(String text) {
        return (GameplayPacket<?>) deserialize(text, true);
    }

    /** Parses and binds an envelope, then applies the sender-role packet allowlist when requested. */
    private static Packet<?> deserialize(String text, boolean gameplayOnly) {
        DataNode envelope = CODECS.bind(SerializationParser.parse(text, MAX_SECTION_DEPTH));
        PacketType type = envelope.get("Type").asEnum(PacketType.class);
        Binding<?> binding = binding(type);
        if (gameplayOnly && !GameplayPacket.class.isAssignableFrom(binding.type())) {
            throw new IllegalArgumentException("Client cannot send " + type);
        }
        return envelope.get("Payload").asObject(binding.type());
    }

    /** Resolves the explicit codec table and gives unknown packet types a protocol-level error. */
    private static Binding<?> binding(PacketType type) {
        Binding<?> binding = TYPES.get(type);
        if (binding == null) {
            throw new IllegalArgumentException("No codec for packet type " + type);
        }
        return binding;
    }

    /** Builds the closed codec set used by packet payloads and nested snapshot components. */
    private static SerializationRegistry createRegistry() {
        SerializationRegistry registry = new SerializationRegistry();
        registry.register(Vec3.class, new Vec3.Codec());
        registry.register(com.angellight.spacegame.math.Quaternion.class, new com.angellight.spacegame.math.Quaternion.Codec());
        SnapshotCodecs.register(registry);
        for (Binding<?> binding : TYPES.values()) binding.register(registry);
        return registry;
    }

    private record Binding<T extends Packet<T>>(Class<T> type, SerializationCodec<T> codec) {
        /** Adds this packet's concrete payload codec to the explicit serialization registry. */
        private void register(SerializationRegistry registry) {
            registry.register(type, codec);
        }

        /** Verifies that the type tag and concrete packet class agree before encoding the payload. */
        private void write(SerializationBuffer envelope, Packet<?> packet) {
            if (!type.isInstance(packet)) {
                throw new IllegalArgumentException("Packet class does not match " + packet.getType());
            }
            envelope.put("Payload", type.cast(packet));
        }
    }
}
