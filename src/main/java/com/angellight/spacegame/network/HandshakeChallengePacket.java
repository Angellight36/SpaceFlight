package com.angellight.spacegame.network;

import java.util.Objects;

import com.angellight.spacegame.serialization.DataNode;
import com.angellight.spacegame.serialization.SerializationBuffer;
import com.angellight.spacegame.serialization.SerializationCodec;

/** Server-issued challenge required before a connection can join gameplay. */
public record HandshakeChallengePacket(String challenge, int protocolVersion) implements Packet<HandshakeChallengePacket> {
    public static final int PROTOCOL_VERSION = 4;
    static final SerializationCodec<HandshakeChallengePacket> CODEC = new Codec();

    public HandshakeChallengePacket {
        validateChallenge(challenge);
        if (protocolVersion < 1) {
            throw new IllegalArgumentException("Protocol version must be positive");
        }
    }

    @Override public PacketType getType() { return PacketType.HANDSHAKE_CHALLENGE; }
    @Override public SerializationCodec<HandshakeChallengePacket> getCodec() { return CODEC; }

    /** Requires 64 lowercase hexadecimal digits encoding a 32-byte challenge. */
    static void validateChallenge(String challenge) {
        Objects.requireNonNull(challenge, "challenge");
        if (!challenge.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException("Handshake challenge must be 32-byte lowercase hexadecimal");
        }
    }

    private static final class Codec implements SerializationCodec<HandshakeChallengePacket> {
        @Override
        public SerializationBuffer serialize(HandshakeChallengePacket packet) {
            SerializationBuffer data = new SerializationBuffer();
            data.put("Challenge", packet.challenge());
            data.put("ProtocolVersion", packet.protocolVersion());
            return data;
        }

        @Override
        public HandshakeChallengePacket deserialize(DataNode data) {
            long version = data.get("ProtocolVersion").asLong();
            if (version < 1 || version > Integer.MAX_VALUE) {
                throw new IllegalArgumentException("Protocol version is outside the supported integer range");
            }
            return new HandshakeChallengePacket(data.get("Challenge").asString(), (int) version);
        }
    }
}
