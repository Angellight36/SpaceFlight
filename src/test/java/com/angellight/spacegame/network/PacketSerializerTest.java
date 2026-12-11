package com.angellight.spacegame.network;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

import com.angellight.spacegame.GameInitializer;
import com.angellight.spacegame.GameSerialization;
import com.angellight.spacegame.GameState;
import com.angellight.spacegame.math.Vec2;
import com.angellight.spacegame.physics.PhysicalBody;
import com.angellight.spacegame.serialization.SerializationBuffer;
import com.angellight.spacegame.serialization.SerializationParser;
import com.angellight.spacegame.ship.SpaceShipIntent;
import com.angellight.spacegame.snapshot.BodyReference;
import com.angellight.spacegame.snapshot.EntitySnapshot;
import com.angellight.spacegame.snapshot.ForceSampleSnapshot;
import com.angellight.spacegame.snapshot.SnapshotContext;
import com.angellight.spacegame.snapshot.SnapshotGenerator;
import com.angellight.spacegame.world.SimulationEnvironment;

class PacketSerializerTest {
    @Test
    void pilotPacketRoundTripsBoundedControls() {
        SpaceShipIntent intent = new SpaceShipIntent(0.375, -0.825, 0.125);
        var packet = new SpaceShipIntentPacket(intent);
        var copy = assertInstanceOf(SpaceShipIntentPacket.class, roundTrip(packet));
        assertEquals(PacketType.SHIP_INTENT, copy.getType());
        assertEquals(intent, copy.intent());
    }

    @Test
    void projectileFirePacketContainsOnlyAssignedCraftAndSequence() {
        FireProjectilePacket packet = new FireProjectilePacket(42, 7);
        assertEquals(packet, roundTrip(packet));
        assertThrows(IllegalArgumentException.class, new Decode("Type:FIRE_PROJECTILE\nPayload{\nSpacecraftID:42\nSequence:0\n}\n"));
        assertThrows(IllegalArgumentException.class, new Decode("Type:FIRE_PROJECTILE\nPayload{\nSpacecraftID:42\nSequence:1\nMass:999\n}\n"));
        GameplayPacket<?> gameplayCopy = PacketSerializer.deserializeGameplay(PacketSerializer.serialize(packet));
        assertEquals(packet, gameplayCopy);
    }

    @Test
    void diagnosticCaptureRequestsRoundTripAndValidateSelection() {
        DiagnosticCapturePacket fixed = DiagnosticCapturePacket.startFixed(42, DiagnosticCapturePacket.KINEMATICS | DiagnosticCapturePacket.STRUCTURE);
        DiagnosticCapturePacket followed = DiagnosticCapturePacket.startFollowing(DiagnosticCapturePacket.CONTACTS);
        assertEquals(fixed, PacketSerializer.deserializeGameplay(PacketSerializer.serialize(fixed)));
        assertEquals(followed, PacketSerializer.deserializeGameplay(PacketSerializer.serialize(followed)));
        assertEquals(DiagnosticCapturePacket.stop(), PacketSerializer.deserializeGameplay(PacketSerializer.serialize(DiagnosticCapturePacket.stop())));
        assertEquals(new DiagnosticCaptureStatusPacket(true, "Recording started.", "build/investigations/run"), roundTrip(new DiagnosticCaptureStatusPacket(true, "Recording started.", "build/investigations/run")));
        assertThrows(IllegalArgumentException.class, new CapturePacket(DiagnosticCapturePacket.Action.START, DiagnosticCapturePacket.Target.FIXED_BODY, -1, DiagnosticCapturePacket.KINEMATICS));
        assertThrows(IllegalArgumentException.class, new CapturePacket(DiagnosticCapturePacket.Action.START, DiagnosticCapturePacket.Target.CONTROLLED_SPACECRAFT, -1, 0));
        assertThrows(IllegalArgumentException.class, new CapturePacket(DiagnosticCapturePacket.Action.START, DiagnosticCapturePacket.Target.FIXED_BODY, 1, 1 << 8));
    }

    @Test
    void gameplayDecoderUsesPacketMarkerAsTheClientRequestAllowlist() {
        Packet<?>[] gameplayPackets = {
            new SpaceShipIntentPacket(SpaceShipIntent.NONE),
            new RespawnRequestPacket(1),
            new TimeAccelerationPacket(1),
            new FireProjectilePacket(1, 1),
            new PingPacket(1),
            DiagnosticCapturePacket.startFollowing(DiagnosticCapturePacket.KINEMATICS)
        };
        for (Packet<?> packet : gameplayPackets) {
            GameplayPacket<?> copy = PacketSerializer.deserializeGameplay(PacketSerializer.serialize(packet));
            assertEquals(packet, copy);
        }

        IllegalArgumentException unauthorized = assertThrows(IllegalArgumentException.class, new GameplayDecode(PacketSerializer.serialize(new PlayerAssignmentPacket(1, 2))));
        assertEquals("Client cannot send PLAYER_ASSIGNMENT", unauthorized.getMessage());
    }

    @Test
    void timeAndAssignmentPacketsRoundTrip() {
        for (float multiplier : new float[] {0, 2.75f, Float.MAX_VALUE}) {
            var packet = new TimeAccelerationPacket(multiplier);
            assertEquals(packet, roundTrip(packet));
        }
        var assignment = new PlayerAssignmentPacket(9_007_199_254_740_993L, Long.MAX_VALUE - 1);
        assertEquals(assignment, roundTrip(assignment));
    }

    @Test
    void handshakePacketsRoundTripAndValidateChallengeFields() {
        String challenge = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";
        var request = new HandshakeChallengePacket(challenge, HandshakeChallengePacket.PROTOCOL_VERSION);
        var response = new HandshakeResponsePacket(challenge, HandshakeChallengePacket.PROTOCOL_VERSION);
        assertEquals(PacketType.HANDSHAKE_CHALLENGE, roundTrip(request).getType());
        assertEquals(PacketType.HANDSHAKE_RESPONSE, roundTrip(response).getType());
        assertThrows(IllegalArgumentException.class, new Decode("Type:HANDSHAKE_RESPONSE\nPayload{\nChallenge:\"short\"\nProtocolVersion:1\n}\n"));
        assertThrows(IllegalArgumentException.class, new Decode("Type:HANDSHAKE_CHALLENGE\nPayload{\nChallenge:\"" + challenge + "\"\nProtocolVersion:0\n}\n"));
        assertThrows(IllegalArgumentException.class, new Decode("Type:HANDSHAKE_RESPONSE\nPayload{\nChallenge:\"" + challenge + "\"\nProtocolVersion:-4294967295\n}\n"));
    }

    @Test
    void worldPacketRoundTripsTheCompletePublicationAndInspection() {
        var state = GameInitializer.create(SimulationEnvironment.SOLAR_SYSTEM);
        var bare = new PhysicalBody(state.identification, 12);
        state.physics.bodies.add(bare);
        SnapshotContext context = new SnapshotContext(41, 20.625, 1.25f, "solar-system");
        var generator = new SnapshotGenerator();
        var player = state.getFirstPlayer();
        var intents = Map.of(player.id(), new SpaceShipIntent(0.85, 0.25));
        generator.capturePreparedForces(state, intents, 20.5);
        generator.publish(state, intents, context);
        EntitySnapshot ship = generator.snapshotOf(player.spacecraft().physicalBody).orElseThrow();
        assertTrue(ship.component(ForceSampleSnapshot.class).isPresent());
        assertTrue(ship.nearestOrbit().isPresent());
        var entities = new ArrayList<>(generator.snapshots());
        var inspected = SnapshotGenerator.inspect(ship, BodyReference.from(generator.snapshotOf(bare).orElseThrow()));
        entities.set(entities.indexOf(ship), inspected);

        var packet = new WorldSnapshotPacket(context, entities);
        entities.clear();
        assertEquals(packet, roundTrip(packet));
        assertEquals(new WorldSnapshotPacket(context, List.of()), roundTrip(new WorldSnapshotPacket(context, List.of())));
    }

    @Test
    void numericalFailurePauseStatusSurvivesSnapshotPacketRoundTrip() {
        SnapshotContext context = new SnapshotContext(12, 4.5, 0, "solar-system", true);
        WorldSnapshotPacket packet = new WorldSnapshotPacket(context, List.of());
        WorldSnapshotPacket copy = (WorldSnapshotPacket) roundTrip(packet);
        assertTrue(copy.context().numericalFailurePaused());
        assertEquals(0, copy.context().timeAcceleration());
        assertFalse(new SnapshotContext(1, 0, 0, "solar-system").numericalFailurePaused());
    }

    @Test
    void snapshotsUsePersistentOwnerIdsAcrossSaveAndReload() {
        GameState original = GameInitializer.create(SimulationEnvironment.SOLAR_SYSTEM);
        PhysicalBody bare = new PhysicalBody(original.identification, 12);
        original.physics.bodies.add(bare);
        SnapshotContext context = new SnapshotContext(0, 0, 1, "solar-system");
        SnapshotGenerator generator = new SnapshotGenerator();
        generator.publish(original, Map.of(), context);
        GameState.Player player = original.getFirstPlayer();
        var assignment = new PlayerAssignmentPacket(player.getID(), player.spacecraft().getID());
        assertEquals(assignment.spacecraftId(), generator.snapshotOf(player.spacecraft().physicalBody).orElseThrow().identity().id());
        assertEquals(bare.getID(), generator.snapshotOf(bare).orElseThrow().identity().id());
        for (var system : original.universe.starSystems) {
            for (var body : system.bodies) {
                assertEquals(body.getID(), generator.snapshotOf(body.physicalBody).orElseThrow().identity().id());
            }
        }
        List<EntitySnapshot> originalSnapshots = generator.snapshots();
        SerializationBuffer save = new SerializationBuffer();
        save.put("GameState", original);
        GameState loaded = GameSerialization.createRegistry().bind(SerializationParser.parse(save.toString())).get("GameState").asObject(GameState.class);
        generator.publish(loaded, Map.of(), context);
        assertEquals(originalSnapshots, generator.snapshots());
        assertEquals(assignment.spacecraftId(), loaded.getFirstPlayer().spacecraft().getID());
    }

    @Test
    void rejectsMalformedUnknownAndInvalidPackets() {
        for (String invalid : List.of("Type:BOGUS\nPayload{\n}\n", "Type:SHIP_INTENT\nPayload{\n",
                "Type:SHIP_INTENT\nPayload{\nForce{\nX:1\nY:0\n}\n}\n", "Payload{\nMultiplier:1\n}\n",
                "Type:TIME_ACCELERATION\nPayload{\nMultiplier:-1\n}\n", "Type:TIME_ACCELERATION\nPayload{\nMultiplier:1e300\n}\n", "Type:TIME_ACCELERATION\nPayload{\nMultiplier:NaN\n}\n",
                "Type:PLAYER_ASSIGNMENT\nPayload{\nPlayerID:3\nSpacecraftID:-1\n}\n")) {
            assertThrows(IllegalArgumentException.class, new Decode(invalid));
        }
        String intent = PacketSerializer.serialize(new SpaceShipIntentPacket(SpaceShipIntent.NONE));
        assertThrows(IllegalArgumentException.class, new Decode(intent.replace("Power:0.0", "Power:Infinity")));
        assertThrows(IllegalArgumentException.class, new Decode(intent.replace("Power:0.0", "Power:1.001")));
        assertThrows(IllegalArgumentException.class, new Decode(intent.replace("DesiredHeading:0.0", "DesiredHeading:NaN")));
        assertThrows(IllegalArgumentException.class, new Decode(intent.replace("HeadingReferenceAngularVelocity:0.0", "HeadingReferenceAngularVelocity:Infinity")));
        assertThrows(IllegalArgumentException.class, new Decode(intent.replace("Power:0.0", "Power:1.0\nForce{\nX:99\nY:0\n}")));

        var state = GameInitializer.create(SimulationEnvironment.EMPTY_SPACE);
        var context = new SnapshotContext(0, 0, 1, "empty-space");
        var generator = new SnapshotGenerator();
        generator.publish(state, Map.of(), context);
        String world = PacketSerializer.serialize(new WorldSnapshotPacket(context, generator.snapshots()));
        int massStart = world.indexOf("Mass:");
        int massEnd = world.indexOf('\n', massStart);
        String invalidMass = world.substring(0, massStart) + "Mass:NaN" + world.substring(massEnd);
        assertThrows(IllegalArgumentException.class, new Decode(invalidMass));
        assertThrows(IllegalArgumentException.class, new Decode(world.replace("Size:1", "Size:2")));
    }

    private static Packet<?> roundTrip(Packet<?> packet) {
        String text = PacketSerializer.serialize(packet);
        Packet<?> copy = PacketSerializer.deserialize(text);
        assertEquals(text, PacketSerializer.serialize(copy));
        return copy;
    }

    private record Decode(String text) implements Executable {
        @Override
        public void execute() {
            PacketSerializer.deserialize(text);
        }
    }

    private record CapturePacket(DiagnosticCapturePacket.Action action, DiagnosticCapturePacket.Target target, long bodyId, int categoryMask) implements Executable {
        @Override
        public void execute() {
            new DiagnosticCapturePacket(action, target, bodyId, categoryMask);
        }
    }

    private record GameplayDecode(String text) implements Executable {
        @Override
        public void execute() {
            PacketSerializer.deserializeGameplay(text);
        }
    }

}
