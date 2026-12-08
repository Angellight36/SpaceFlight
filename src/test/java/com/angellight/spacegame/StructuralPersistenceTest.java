package com.angellight.spacegame;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;

import org.junit.jupiter.api.Test;

import com.angellight.spacegame.physics.ImpactStressEstimator;
import com.angellight.spacegame.physics.StructuralIntegrity;
import com.angellight.spacegame.physics.StructuralMaterials;
import com.angellight.spacegame.serialization.SerializationBuffer;
import com.angellight.spacegame.serialization.SerializationParser;
import com.angellight.spacegame.ship.SpaceShip;
import com.angellight.spacegame.world.SimulationEnvironment;

class StructuralPersistenceTest {
    @Test
    void saveLoadPreservesRawIntegrityStressHistoryAndRecentDamage() {
        GameState original = GameInitializer.create(SimulationEnvironment.EMPTY_SPACE);
        SpaceShip ship = original.getFirstPlayer().spacecraft();
        StructuralIntegrity integrity = ship.physicalBody.getStructuralIntegrity();
        integrity.applyContinuousStress(10_000, 0.1, "contact reaction", 0.1);
        integrity.advanceAccumulationTime(0.2);
        ImpactStressEstimator.Estimate impact = ImpactStressEstimator.estimate(StructuralMaterials.STARTER_SPACECRAFT, null, 24, 0);
        integrity.applyImpact(impact, "impact with body #900", 900, 1);

        GameState restored = saveLoad(original);
        StructuralIntegrity saved = restored.getFirstPlayer().spacecraft().physicalBody.getStructuralIntegrity();

        assertEquals(integrity.integrity(), saved.integrity(), 0);
        assertEquals(integrity.maxIntegrity(), saved.maxIntegrity(), 0);
        assertEquals(integrity.accumulatedStressPascals(), saved.accumulatedStressPascals(), 1e-6);
        assertEquals(integrity.previousContinuousStressPascals(), saved.previousContinuousStressPascals(), 0);
        assertEquals(integrity.recentDamage(), saved.recentDamage(), 0);
        assertEquals(integrity.estimatedImpactStressPascals(), saved.estimatedImpactStressPascals(), 0);
        assertEquals(integrity.recentDamageSource(), saved.recentDamageSource());
    }

    @Test
    void loadingAFailedSpacecraftCannotRestoreItsControlsOrLoseItsPhysicalState() {
        GameState original = GameInitializer.create(SimulationEnvironment.EMPTY_SPACE);
        GameState.Player player = original.getFirstPlayer();
        SpaceShip ship = player.spacecraft();
        ship.physicalBody.setPosition(12, -4);
        ship.physicalBody.setVelocity(8, 3);
        ship.physicalBody.setAngularVelocity(0.75);
        ImpactStressEstimator.Estimate catastrophic = ImpactStressEstimator.estimate(StructuralMaterials.STARTER_SPACECRAFT, null, 240, 0);
        ship.physicalBody.getStructuralIntegrity().applyImpact(catastrophic, "impact with body #901", 901, 2);
        assertTrue(ship.physicalBody.getStructuralIntegrity().failed());
        GameState restored = saveLoad(original);
        GameState.Player restoredPlayer = restored.getFirstPlayer();
        SpaceShip wreck = restoredPlayer.spacecraft();

        assertEquals(player.id(), restoredPlayer.id());
        assertTrue(wreck.isWreck());
        assertEquals(ship.getID(), wreck.getID());
        assertEquals(12, wreck.physicalBody.getPosition().x, 0);
        assertEquals(-4, wreck.physicalBody.getPosition().y, 0);
        assertEquals(8, wreck.physicalBody.getVelocity().x, 0);
        assertEquals(3, wreck.physicalBody.getVelocity().y, 0);
        assertEquals(0.75, wreck.physicalBody.getAngularVelocity(), 0);
        assertEquals(ship.physicalBody.getMass(), wreck.physicalBody.getMass(), 0);
        assertTrue(wreck.physicalBody.getCollider().getMaterial().breakable());
    }

    private static GameState saveLoad(GameState state) {
        SerializationBuffer data = new SerializationBuffer();
        data.put("State", state);
        return GameSerialization.createRegistry().bind(SerializationParser.parse(data.toString())).get("State").asObject(GameState.class);
    }
}
