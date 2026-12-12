package com.angellight.spacegame.network;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

import com.angellight.spacegame.GameInitializer;
import com.angellight.spacegame.snapshot.CelestialSnapshot;
import com.angellight.spacegame.snapshot.SnapshotContext;
import com.angellight.spacegame.snapshot.SnapshotGenerator;
import com.angellight.spacegame.world.SimulationEnvironment;

class PacketSerializerTest {
    @Test
    void futureSpacecraftPacketsRemainSerializableWithoutActivatingGameplay() {
        assertEquals(new FireProjectilePacket(42, 7), roundTrip(new FireProjectilePacket(42, 7)));
        assertEquals(new RespawnRequestPacket(42), roundTrip(new RespawnRequestPacket(42)));
        assertEquals(new PlayerAssignmentPacket(9_007_199_254_740_993L, Long.MAX_VALUE - 1), roundTrip(new PlayerAssignmentPacket(9_007_199_254_740_993L, Long.MAX_VALUE - 1)));
        assertThrows(IllegalArgumentException.class, new Decode("Type:FIRE_PROJECTILE\nPayload{\nSpacecraftID:42\nSequence:0\n}\n"));
        assertThrows(IllegalArgumentException.class, new Decode("Type:RESPAWN_REQUEST\nPayload{\nSpacecraftID:-1\n}\n"));
    }

    @Test
    void gameplayDecoderAllowsObserverRequestsAndRejectsServerAssignments() {
        Packet<?>[] observerPackets = {new TimeAccelerationPacket(1), new PingPacket(1)};
        for (Packet<?> packet : observerPackets) {
            assertEquals(packet, PacketSerializer.deserializeGameplay(PacketSerializer.serialize(packet)));
        }
        IllegalArgumentException unauthorized = assertThrows(IllegalArgumentException.class, new GameplayDecode(PacketSerializer.serialize(new PlayerAssignmentPacket(1, 2))));
        assertEquals("Client cannot send PLAYER_ASSIGNMENT", unauthorized.getMessage());
    }

    @Test
    void handshakePacketsRoundTripAndValidateChallengeFields() {
        String challenge = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";
        HandshakeChallengePacket request = new HandshakeChallengePacket(challenge, HandshakeChallengePacket.PROTOCOL_VERSION);
        HandshakeResponsePacket response = new HandshakeResponsePacket(challenge, HandshakeChallengePacket.PROTOCOL_VERSION);
        assertEquals(PacketType.HANDSHAKE_CHALLENGE, roundTrip(request).getType());
        assertEquals(PacketType.HANDSHAKE_RESPONSE, roundTrip(response).getType());
        assertThrows(IllegalArgumentException.class, new Decode("Type:HANDSHAKE_RESPONSE\nPayload{\nChallenge:\"short\"\nProtocolVersion:1\n}\n"));
        assertThrows(IllegalArgumentException.class, new Decode("Type:HANDSHAKE_CHALLENGE\nPayload{\nChallenge:\"" + challenge + "\"\nProtocolVersion:0\n}\n"));
    }

    @Test
    void worldPacketRoundTripsCelestialPublicationAndEmptyWorld() {
        var state = GameInitializer.createWorld(SimulationEnvironment.SOLAR_SYSTEM);
        SnapshotContext context = new SnapshotContext(41, 20.625, 1.25f, SimulationEnvironment.SOLAR_SYSTEM.getArgument());
        SnapshotGenerator generator = new SnapshotGenerator();
        generator.publish(state, context);
        WorldSnapshotPacket packet = new WorldSnapshotPacket(context, generator.snapshots());
        WorldSnapshotPacket copy = assertInstanceOf(WorldSnapshotPacket.class, roundTrip(packet));
        assertEquals(packet, copy);
        assertEquals(state.physics.bodies.size(), copy.entities().size());
        for (var entity : copy.entities()) {
            assertTrue(entity.component(CelestialSnapshot.class).isPresent());
        }
        assertEquals(new WorldSnapshotPacket(context, List.of()), roundTrip(new WorldSnapshotPacket(context, List.of())));
    }

    @Test
    void rejectsMalformedUnknownAndInvalidPackets() {
        for (String invalid : List.of("Type:BOGUS\nPayload{\n}\n", "Type:SHIP_INTENT\nPayload{\n", "Type:DIAGNOSTIC_CAPTURE\nPayload{\n}\n", "Payload{\nMultiplier:1\n}\n", "Type:TIME_ACCELERATION\nPayload{\nMultiplier:-1\n}\n", "Type:TIME_ACCELERATION\nPayload{\nMultiplier:1e300\n}\n", "Type:TIME_ACCELERATION\nPayload{\nMultiplier:NaN\n}\n", "Type:PLAYER_ASSIGNMENT\nPayload{\nPlayerID:3\nSpacecraftID:-1\n}\n")) {
            assertThrows(IllegalArgumentException.class, new Decode(invalid));
        }
    }

    private static Packet<?> roundTrip(Packet<?> packet) {
        String text = PacketSerializer.serialize(packet);
        Packet<?> copy = PacketSerializer.deserialize(text);
        assertEquals(text, PacketSerializer.serialize(copy));
        return copy;
    }

    private record Decode(String text) implements Executable {
        @Override public void execute() { PacketSerializer.deserialize(text); }
    }

    private record GameplayDecode(String text) implements Executable {
        @Override public void execute() { PacketSerializer.deserializeGameplay(text); }
    }
}
