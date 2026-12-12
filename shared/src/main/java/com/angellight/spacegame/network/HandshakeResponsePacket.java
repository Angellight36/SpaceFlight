package com.angellight.spacegame.network;

import com.angellight.spacegame.serialization.DataNode;
import com.angellight.spacegame.serialization.SerializationBuffer;
import com.angellight.spacegame.serialization.SerializationCodec;

/**
 * Echoes the server challenge and supported protocol version during connection setup.
 *
 * @param challenge opaque challenge value generated for this connection and echoed by the client
 * @param protocolVersion application protocol version advertised by the sender
 */
public record HandshakeResponsePacket(String challenge, int protocolVersion) implements Packet<HandshakeResponsePacket> {
    static final SerializationCodec<HandshakeResponsePacket> CODEC = new Codec();

    /**
     * Creates the client verification message echoing the challenge.
     *
     * @param challenge opaque challenge value generated for this connection and echoed by the client
     * @param protocolVersion application protocol version advertised by the sender
     */
    public HandshakeResponsePacket {
        HandshakeChallengePacket.validateChallenge(challenge);
        if (protocolVersion < 1) {
            throw new IllegalArgumentException("Protocol version must be positive");
        }
    }

    @Override public PacketType getType() { return PacketType.HANDSHAKE_RESPONSE; }
    @Override public SerializationCodec<HandshakeResponsePacket> getCodec() { return CODEC; }

    private static final class Codec implements SerializationCodec<HandshakeResponsePacket> {
        @Override
        public SerializationBuffer serialize(HandshakeResponsePacket packet) {
            SerializationBuffer data = new SerializationBuffer();
            data.put("Challenge", packet.challenge());
            data.put("ProtocolVersion", packet.protocolVersion());
            return data;
        }

        @Override
        public HandshakeResponsePacket deserialize(DataNode data) {
            long version = data.get("ProtocolVersion").asLong();
            if (version < 1 || version > Integer.MAX_VALUE) {
                throw new IllegalArgumentException("Protocol version is outside the supported integer range");
            }
            return new HandshakeResponsePacket(data.get("Challenge").asString(), (int) version);
        }
    }
}
