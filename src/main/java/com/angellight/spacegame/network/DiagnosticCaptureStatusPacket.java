package com.angellight.spacegame.network;

// TODO [DAMAGE-REWORK] Review this code when reworking damage and collision results.

import java.util.Objects;

import com.angellight.spacegame.serialization.DataNode;
import com.angellight.spacegame.serialization.SerializationBuffer;
import com.angellight.spacegame.serialization.SerializationCodec;

/** Reports the authoritative result and output location of a diagnostic capture request. */
public record DiagnosticCaptureStatusPacket(boolean active, String message, String relativePath) implements Packet<DiagnosticCaptureStatusPacket> {
    static final SerializationCodec<DiagnosticCaptureStatusPacket> CODEC = new Codec();

    /** Validates concise status data sent back to the requesting local client. */
    public DiagnosticCaptureStatusPacket {
        Objects.requireNonNull(message, "message");
        Objects.requireNonNull(relativePath, "relativePath");
        if (message.length() > 512 || relativePath.length() > 1024) {
            throw new IllegalArgumentException("Diagnostic capture status is too long");
        }
    }

    @Override public PacketType getType() { return PacketType.DIAGNOSTIC_CAPTURE_STATUS; }
    @Override public SerializationCodec<DiagnosticCaptureStatusPacket> getCodec() { return CODEC; }

    private static final class Codec implements SerializationCodec<DiagnosticCaptureStatusPacket> {
        @Override public SerializationBuffer serialize(DiagnosticCaptureStatusPacket packet) {
            SerializationBuffer data = new SerializationBuffer();
            data.put("Active", packet.active());
            data.put("Message", packet.message());
            data.put("RelativePath", packet.relativePath());
            return data;
        }
        @Override public DiagnosticCaptureStatusPacket deserialize(DataNode data) {
            return new DiagnosticCaptureStatusPacket(data.get("Active").asBoolean(), data.get("Message").asString(), data.get("RelativePath").asString());
        }
    }
}
