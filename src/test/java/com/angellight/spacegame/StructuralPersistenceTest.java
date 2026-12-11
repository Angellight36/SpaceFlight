package com.angellight.spacegame;

// TODO [DAMAGE-REWORK] Review this code when reworking damage and collision results.

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;


import org.junit.jupiter.api.Test;

import com.angellight.spacegame.physics.ImpactStressEstimator;
import com.angellight.spacegame.physics.StructuralIntegrity;
import com.angellight.spacegame.physics.StructuralMaterial;
import com.angellight.spacegame.physics.StructuralMaterials;
import com.angellight.spacegame.serialization.SerializationBuffer;
import com.angellight.spacegame.serialization.SerializationParser;
import com.angellight.spacegame.ship.SpaceShip;
import com.angellight.spacegame.world.CelestialBody;
import com.angellight.spacegame.world.SimulationEnvironment;
import com.angellight.spacegame.world.StarSystem;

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
        assertEquals(integrity.lastImpactSimulationSeconds(), saved.lastImpactSimulationSeconds(), 0);
        assertEquals(integrity.lastImpactSource(), saved.lastImpactSource());
        assertEquals(integrity.lastImpactOtherBodyId(), saved.lastImpactOtherBodyId());
        assertEquals(integrity.recentDamageSimulationSeconds(), saved.recentDamageSimulationSeconds(), 0);
        assertEquals(integrity.recentDamageOtherBodyId(), saved.recentDamageOtherBodyId());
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
        assertEquals(0.2, wreck.physicalBody.getCollider().getRestitution(), 0);
    }

    @Test
    void failedWreckRetainsItsRigidColliderAcrossSaveAndLoad() {
        GameState original = GameInitializer.create(SimulationEnvironment.EMPTY_SPACE);
        SpaceShip ship = original.getFirstPlayer().spacecraft();
        ship.physicalBody.setPosition(12, -4);
        ship.physicalBody.setVelocity(8, 3);
        ship.physicalBody.setAngularVelocity(0.75);
        ship.physicalBody.setMass(7);
        ship.physicalBody.getCollider().setRestitution(0.3);
        ImpactStressEstimator.Estimate catastrophic = ImpactStressEstimator.estimate(StructuralMaterials.STARTER_SPACECRAFT, null, 240, 0);
        ship.physicalBody.getStructuralIntegrity().applyImpact(catastrophic, "impact with body #902", 902, 3);

        GameState restored = saveLoad(original);
        SpaceShip wreck = restored.getFirstPlayer().spacecraft();
        assertTrue(wreck.isWreck());
        assertTrue(wreck.physicalBody.getStructuralIntegrity().failed());
        assertEquals(0.3, wreck.physicalBody.getCollider().getRestitution(), 0);
        assertEquals(12, wreck.physicalBody.getPosition().x, 0);
        assertEquals(-4, wreck.physicalBody.getPosition().y, 0);
        assertEquals(8, wreck.physicalBody.getVelocity().x, 0);
        assertEquals(3, wreck.physicalBody.getVelocity().y, 0);
        assertEquals(0.75, wreck.physicalBody.getAngularVelocity(), 0);
        assertEquals(7, wreck.physicalBody.getMass(), 0);

        com.angellight.spacegame.physics.PhysicalBody probe = new com.angellight.spacegame.physics.PhysicalBody(restored.identification, 1);
        probe.setCollider(new com.angellight.spacegame.physics.Collider(new com.angellight.spacegame.geometry.Circle(0.1)));
        probe.setPosition(wreck.physicalBody.getPosition());
        assertTrue(new com.angellight.spacegame.physics.RigidCollisionDetector().query(wreck.physicalBody, com.angellight.spacegame.physics.MotionTrajectory.capture(wreck.physicalBody), probe, com.angellight.spacegame.physics.MotionTrajectory.capture(probe), 0).isPresent(), "The saved structural wreck remains an active rigid collider");
    }

    @Test
    void defaultAndCustomStructuralMaterialsSurviveSaveAndLoad() {
        GameState original = GameInitializer.create(SimulationEnvironment.SINGLE_PLANET);
        CelestialBody planet = findCelestial(original, CelestialBody.Kind.PLANET);
        assertEquals(StructuralMaterials.PLANETARY_ROCK, planet.physicalBody.getStructuralIntegrity().material());

        StructuralMaterial custom = new StructuralMaterial(5100, 90_000_000, 700_000_000, 9_000_000, 80_000_000_000.0, 500_000, 900_000_000, 9_000_000, 45, 0.02, 500_000);
        planet.physicalBody.setStructuralIntegrity(new StructuralIntegrity(custom, 456_000));
        GameState customRestored = load(save(original));
        assertEquals(custom, findCelestial(customRestored, CelestialBody.Kind.PLANET).physicalBody.getStructuralIntegrity().material());
    }

    private static GameState saveLoad(GameState state) {
        return load(save(state));
    }

    private static String save(GameState state) {
        SerializationBuffer data = new SerializationBuffer();
        data.put("State", state);
        return data.toString();
    }

    private static GameState load(String serialized) {
        return GameSerialization.createRegistry().bind(SerializationParser.parse(serialized)).get("State").asObject(GameState.class);
    }

    private static CelestialBody findCelestial(GameState state, CelestialBody.Kind kind) {
        for (StarSystem system : state.universe.starSystems) {
            for (CelestialBody body : system.bodies) {
                if (body.getKind() == kind) return body;
            }
        }
        throw new IllegalArgumentException("No celestial body of kind " + kind);
    }
}
