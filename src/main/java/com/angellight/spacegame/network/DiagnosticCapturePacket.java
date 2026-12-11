package com.angellight.spacegame.network;

import java.util.Objects;

import com.angellight.spacegame.serialization.DataNode;
import com.angellight.spacegame.serialization.SerializationBuffer;
import com.angellight.spacegame.serialization.SerializationCodec;

/** Starts or stops one local authoritative diagnostic recording. */
public record DiagnosticCapturePacket(Action action, Target target, long bodyId, int categoryMask) implements GameplayPacket<DiagnosticCapturePacket> {
    static final SerializationCodec<DiagnosticCapturePacket> CODEC = new Codec();

    public static final int KINEMATICS = 1;
    public static final int FORCES = 1 << 1;
    public static final int CONTACTS = 1 << 2;
    public static final int STRUCTURE = 1 << 3;
    public static final int ALL_CATEGORIES = KINEMATICS | FORCES | CONTACTS | STRUCTURE;

    /** Describes whether this request starts a session or ends the active session. */
    public enum Action { START, STOP }

    /** Selects one persistent body or follows the authenticated player's spacecraft assignment. */
    public enum Target { FIXED_BODY, CONTROLLED_SPACECRAFT }

    /** Validates the target and category selection before the request reaches the server. */
    public DiagnosticCapturePacket {
        Objects.requireNonNull(action, "action");
        Objects.requireNonNull(target, "target");
        if (action == Action.START) {
            if (categoryMask == 0 || (categoryMask & ~ALL_CATEGORIES) != 0) {
                throw new IllegalArgumentException("A recording requires at least one supported diagnostic category");
            }
            if (target == Target.FIXED_BODY && bodyId < 0) {
                throw new IllegalArgumentException("Fixed-body recording requires a nonnegative body ID");
            }
            if (target == Target.CONTROLLED_SPACECRAFT && bodyId != -1) {
                throw new IllegalArgumentException("Controlled-spacecraft recording does not accept a body ID");
            }
        } else if (bodyId != -1 || categoryMask != 0) {
            throw new IllegalArgumentException("Stop requests do not carry a body or category selection");
        }
    }

    /** Creates a fixed-body recording request from the current inspection selection. */
    public static DiagnosticCapturePacket startFixed(long bodyId, int categoryMask) {
        return new DiagnosticCapturePacket(Action.START, Target.FIXED_BODY, bodyId, categoryMask);
    }

    /** Creates a recording request that follows the sending player's assigned spacecraft. */
    public static DiagnosticCapturePacket startFollowing(int categoryMask) {
        return new DiagnosticCapturePacket(Action.START, Target.CONTROLLED_SPACECRAFT, -1, categoryMask);
    }

    /** Creates an explicit stop request, independent of respawn and gameplay commands. */
    public static DiagnosticCapturePacket stop() {
        return new DiagnosticCapturePacket(Action.STOP, Target.CONTROLLED_SPACECRAFT, -1, 0);
    }

    @Override public PacketType getType() { return PacketType.DIAGNOSTIC_CAPTURE; }
    @Override public SerializationCodec<DiagnosticCapturePacket> getCodec() { return CODEC; }

    private static final class Codec implements SerializationCodec<DiagnosticCapturePacket> {
        @Override public SerializationBuffer serialize(DiagnosticCapturePacket packet) {
            SerializationBuffer data = new SerializationBuffer();
            data.put("Action", packet.action());
            data.put("Target", packet.target());
            data.put("BodyID", packet.bodyId());
            data.put("CategoryMask", packet.categoryMask());
            return data;
        }
        @Override public DiagnosticCapturePacket deserialize(DataNode data) {
            long categoryMask = data.get("CategoryMask").asLong();
            if (categoryMask < 0 || categoryMask > ALL_CATEGORIES) {
                throw new IllegalArgumentException("Diagnostic capture category mask is invalid");
            }
            return new DiagnosticCapturePacket(data.get("Action").asEnum(Action.class), data.get("Target").asEnum(Target.class), data.get("BodyID").asLong(), (int) categoryMask);
        }
    }
}
