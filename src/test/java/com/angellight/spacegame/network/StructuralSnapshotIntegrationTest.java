package com.angellight.spacegame.network;

// TODO [DAMAGE-REWORK] Review this code when reworking damage and collision results.

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;

import org.junit.jupiter.api.Test;

import com.angellight.spacegame.GameInitializer;
import com.angellight.spacegame.physics.ImpactStressEstimator;
import com.angellight.spacegame.physics.StructuralIntegrity;
import com.angellight.spacegame.snapshot.EntitySnapshot;
import com.angellight.spacegame.snapshot.ShipSnapshot;
import com.angellight.spacegame.snapshot.SnapshotContext;
import com.angellight.spacegame.snapshot.SnapshotGenerator;
import com.angellight.spacegame.snapshot.StructuralSnapshot;
import com.angellight.spacegame.world.SimulationEnvironment;

class StructuralSnapshotIntegrationTest {
    @Test
    void serverPublicationSendsFailedShipIntegrityAndWreckStateToClients() {
        var state = GameInitializer.create(SimulationEnvironment.EMPTY_SPACE);
        var player = state.getFirstPlayer();
        var ship = player.spacecraft();
        StructuralIntegrity integrity = ship.physicalBody.getStructuralIntegrity();
        integrity.applyContinuousStress(1234, 0, "support reaction", 1.0);
        StructuralIntegrity.DamageResult failure = integrity.applyImpact(new ImpactStressEstimator.Estimate(0.004, 0.02, 20_000_000, 0, 1_000_000_000), "projectile impact", 88, 1.25);
        assertTrue(failure.newlyFailed());
        ship.becomeWreck();

        SnapshotContext context = new SnapshotContext(4, 1.25, 1, "empty-space");
        SnapshotGenerator generator = new SnapshotGenerator();
        generator.publish(state, Map.of(), context);
        EntitySnapshot serverShip = generator.snapshotOf(ship.physicalBody).orElseThrow();
        StructuralSnapshot serverStructural = serverShip.component(StructuralSnapshot.class).orElseThrow();
        WorldSnapshotPacket packet = new WorldSnapshotPacket(context, generator.snapshots());
        WorldSnapshotPacket received = (WorldSnapshotPacket) PacketSerializer.deserialize(PacketSerializer.serialize(packet));
        EntitySnapshot clientShip = find(received, serverShip.identity().id());

        StructuralSnapshot clientStructural = clientShip.component(StructuralSnapshot.class).orElseThrow();
        assertEquals(serverStructural, clientStructural);
        assertEquals(0, clientStructural.integrity(), 0);
        assertTrue(clientStructural.failed());
        assertTrue(clientStructural.catastrophicFailure());
        assertEquals("projectile impact", clientStructural.failureSource());
        assertEquals(88, clientStructural.failureOtherBodyId());
        assertEquals(1.25, clientStructural.failureSimulationSeconds(), 0);
        assertEquals(1234, clientStructural.currentSustainedStressPascals(), 0);
        assertEquals(1.25, clientStructural.lastImpactSimulationSeconds(), 0);
        assertEquals("projectile impact", clientStructural.lastImpactSource());
        assertEquals(88, clientStructural.lastImpactOtherBodyId());
        assertEquals(1.25, clientStructural.recentDamageSimulationSeconds(), 0);
        assertEquals(88, clientStructural.recentDamageOtherBodyId());
        assertTrue(clientShip.component(ShipSnapshot.class).orElseThrow().wreck());
        assertFalse(clientShip.component(StructuralSnapshot.class).isEmpty());
    }

    private static EntitySnapshot find(WorldSnapshotPacket packet, long identity) {
        for (EntitySnapshot entity : packet.entities()) {
            if (entity.identity().id() == identity) {
                return entity;
            }
        }
        throw new AssertionError("Missing entity " + identity + " in received snapshot");
    }
}
