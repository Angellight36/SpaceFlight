package com.angellight.spacegame.network;

import com.angellight.spacegame.network.transport.Transport;
import com.angellight.spacegame.serialization.DataNode;
import com.angellight.spacegame.serialization.SerializationBuffer;
import com.angellight.spacegame.serialization.SerializationCodec;

/** Echoes a probe with server-side counters and a local monotonic timestamp. */
public record PongPacket(long sequence, ServerTelemetry telemetry, Transport.Statistics transport, long serverQueueNanos, Long serverNanos) implements Packet<PongPacket> {
    static final SerializationCodec<PongPacket> CODEC = new Codec();

    public PongPacket {
        if (sequence <= 0 || serverQueueNanos < 0) {
            throw new IllegalArgumentException("Invalid pong probe data");
        }
    }

    @Override public PacketType getType() { return PacketType.PONG; }
    @Override public SerializationCodec<PongPacket> getCodec() { return CODEC; }

    private static final class Codec implements SerializationCodec<PongPacket> {
        @Override
        public SerializationBuffer serialize(PongPacket value) {
            SerializationBuffer data = new SerializationBuffer();
            data.put("Sequence", value.sequence());
            data.put("ServerQueueNanos", value.serverQueueNanos());
            if (value.serverNanos() != null) {
                data.put("ServerNanos", value.serverNanos());
            }
            SerializationBuffer timing = new SerializationBuffer();
            timing.put("TicksPerSecond", value.telemetry().ticksPerSecond());
            timing.put("SubstepsPerSecond", value.telemetry().substepsPerSecond());
            timing.put("ConfiguredSubsteps", value.telemetry().configuredSubsteps());
            timing.put("SnapshotsPerSecond", value.telemetry().snapshotsPerSecond());
            timing.put("PhysicsNanos", value.telemetry().physicsNanos());
            timing.put("SnapshotNanos", value.telemetry().snapshotNanos());
            timing.put("SerializationNanos", value.telemetry().serializationNanos());
            data.put("ServerTiming", timing);
            SerializationBuffer network = new SerializationBuffer();
            network.put("ReceivedBytes", value.transport().receivedBytes());
            network.put("SentBytes", value.transport().sentBytes());
            network.put("RejectedSends", value.transport().rejectedSends());
            network.put("Incoming", value.transport().incoming());
            network.put("Outgoing", value.transport().outgoing());
            network.put("PeakIncoming", value.transport().peakIncoming());
            network.put("PeakPeerOutgoing", value.transport().peakPeerOutgoing());
            network.put("SendBufferBytes", value.transport().sendBufferBytes());
            network.put("ReceiveBufferBytes", value.transport().receiveBufferBytes());
            network.put("TcpNoDelay", value.transport().tcpNoDelay());
            network.put("WriterQueueNanos", value.transport().writerQueueNanos());
            network.put("WriterFlushNanos", value.transport().writerFlushNanos());
            network.put("SnapshotsSuperseded", value.transport().snapshotsSuperseded());
            network.put("SnapshotQueueNanos", value.transport().snapshotQueueNanos());
            data.put("Transport", network);
            return data;
        }

        @Override
        public PongPacket deserialize(DataNode data) {
            DataNode timing = data.get("ServerTiming");
            DataNode network = data.get("Transport");
            DataNode configured = timing.children().get("ConfiguredSubsteps");
            ServerTelemetry telemetry = new ServerTelemetry(timing.get("TicksPerSecond").asDouble(), timing.get("SubstepsPerSecond").asDouble(), timing.get("SnapshotsPerSecond").asDouble(), timing.get("PhysicsNanos").asLong(), timing.get("SnapshotNanos").asLong(), timing.get("SerializationNanos").asLong(), configured == null ? 0 : nonnegativeInt(configured));
            Transport.Statistics transport = new Transport.Statistics(network.get("ReceivedBytes").asLong(), network.get("SentBytes").asLong(), network.get("RejectedSends").asLong(), nonnegativeInt(network.get("Incoming")), nonnegativeInt(network.get("Outgoing")), nonnegativeInt(network.get("PeakIncoming")), nonnegativeInt(network.get("PeakPeerOutgoing")), nonnegativeInt(network.get("SendBufferBytes")), nonnegativeInt(network.get("ReceiveBufferBytes")), network.get("TcpNoDelay").asBoolean(), network.get("WriterQueueNanos").asLong(), network.get("WriterFlushNanos").asLong(), optionalCounter(network, "SnapshotsSuperseded"), optionalCounter(network, "SnapshotQueueNanos"));
            DataNode serverNanos = data.children().get("ServerNanos");
            return new PongPacket(data.get("Sequence").asLong(), telemetry, transport, data.get("ServerQueueNanos").asLong(), serverNanos == null ? null : serverNanos.asLong());
        }

        private static long optionalCounter(DataNode data, String name) {
            DataNode node = data.children().get(name);
            return node == null ? 0 : node.asLong();
        }

        private static int nonnegativeInt(DataNode node) {
            long value = node.asLong();
            if (value < 0 || value > Integer.MAX_VALUE) {
                throw new IllegalArgumentException("Transport measurement is outside the integer range");
            }
            return (int) value;
        }
    }
}
