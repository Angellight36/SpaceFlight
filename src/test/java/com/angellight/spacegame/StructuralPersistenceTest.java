package com.angellight.spacegame;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;

import org.junit.jupiter.api.Test;

import com.angellight.spacegame.GameSimulation;
import com.angellight.spacegame.geometry.Circle;
import com.angellight.spacegame.math.Angle2D;
import com.angellight.spacegame.physics.Collider;
import com.angellight.spacegame.physics.CollisionMaterial;
import com.angellight.spacegame.physics.ImpactStressEstimator;
import com.angellight.spacegame.physics.PhysicalBody;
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
        assertTrue(wreck.physicalBody.getCollider().getMaterial().breakable());
    }

    @Test
    void legacyFailedColliderLoadsAsAnUnbreakableCollidableWreck() {
        GameState original = GameInitializer.create(SimulationEnvironment.EMPTY_SPACE);
        SpaceShip ship = original.getFirstPlayer().spacecraft();
        ship.physicalBody.setPosition(12, -4);
        ship.physicalBody.setVelocity(8, 3);
        ship.physicalBody.setHeading(new Angle2D(0.35));
        ship.physicalBody.setAngularVelocity(0.75);
        ship.physicalBody.setMass(7);
        ship.physicalBody.getCollider().setMaterial(new CollisionMaterial(250, 25, 0.02, true, 0.3));
        String legacySave = replaceColliderFailure(save(original));
        legacySave = replaceOnce(legacySave, "Wreck:false\n", "");

        GameState restored = load(legacySave);
        SpaceShip wreck = restored.getFirstPlayer().spacecraft();
        assertTrue(wreck.isWreck());
        assertFalse(wreck.physicalBody.getCollider().isFailed());
        assertEquals(250, wreck.physicalBody.getCollider().getMaterial().stiffness(), 0);
        assertEquals(25, wreck.physicalBody.getCollider().getMaterial().damping(), 0);
        assertEquals(0.02, wreck.physicalBody.getCollider().getMaterial().maxCompression(), 0);
        assertFalse(wreck.physicalBody.getCollider().getMaterial().breakable());
        assertEquals(0.3, wreck.physicalBody.getCollider().getMaterial().restitution(), 0);
        assertEquals(12, wreck.physicalBody.getPosition().x, 0);
        assertEquals(-4, wreck.physicalBody.getPosition().y, 0);
        assertEquals(8, wreck.physicalBody.getVelocity().x, 0);
        assertEquals(3, wreck.physicalBody.getVelocity().y, 0);
        assertEquals(0.35, wreck.physicalBody.getHeading().getTheta(), 1e-12);
        assertEquals(0.75, wreck.physicalBody.getAngularVelocity(), 0);
        assertEquals(7, wreck.physicalBody.getMass(), 0);

        PhysicalBody target = new PhysicalBody(restored.identification, 1);
        target.setCollider(new Collider(new Circle(0.25)));
        target.getCollider().setMaterial(CollisionMaterial.RIGID);
        target.setPosition(15, -2.875);
        restored.physics.bodies.add(target);
        new GameSimulation(restored).advance(0.5, 1, Map.of());
        assertTrue(target.getVelocity().x > 0, "The imported wreck must still resolve rigid collisions");
    }

    @Test
    void legacyCelestialWithoutMaterialGetsDefaultAndExplicitCustomMaterialSurvives() {
        GameState original = GameInitializer.create(SimulationEnvironment.SINGLE_PLANET);
        CelestialBody planet = findCelestial(original, CelestialBody.Kind.PLANET);
        String legacySave = removeStructuralRecord(save(original), planet.physicalBody.getID());
        GameState imported = load(legacySave);
        CelestialBody importedPlanet = findCelestial(imported, CelestialBody.Kind.PLANET);
        assertEquals(StructuralMaterials.PLANETARY_ROCK, importedPlanet.physicalBody.getStructuralIntegrity().material());
        ImpactStressEstimator.Estimate generatedEstimate = ImpactStressEstimator.estimate(planet.physicalBody.getStructuralIntegrity().material(), StructuralMaterials.STARTER_SPACECRAFT, 123, 45);
        ImpactStressEstimator.Estimate importedEstimate = ImpactStressEstimator.estimate(importedPlanet.physicalBody.getStructuralIntegrity().material(), StructuralMaterials.STARTER_SPACECRAFT, 123, 45);
        assertEquals(generatedEstimate, importedEstimate);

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

    private static String replaceColliderFailure(String serialized) {
        int breakable = serialized.indexOf("Breakable:true\n");
        int failed = serialized.indexOf("Failed:false\n", breakable);
        if (breakable < 0 || failed < 0) {
            throw new IllegalArgumentException("Saved collider material was not found");
        }
        return serialized.substring(0, failed) + "Failed:true\n" + serialized.substring(failed + "Failed:false\n".length());
    }

    private static String replaceOnce(String text, String target, String replacement) {
        int index = text.indexOf(target);
        if (index < 0 || text.indexOf(target, index + target.length()) >= 0) {
            throw new IllegalArgumentException("Expected exactly one serialized value for " + target);
        }
        return text.substring(0, index) + replacement + text.substring(index + target.length());
    }

    private static String removeStructuralRecord(String serialized, long physicalBodyId) {
        String marker = "StructuralIntegrity{";
        int markerIndex = serialized.indexOf(marker);
        while (markerIndex >= 0) {
            if (nearestDefinitionId(serialized, markerIndex) == physicalBodyId) {
                int sectionStart = serialized.lastIndexOf('\n', markerIndex) + 1;
                int depth = 0;
                int sectionEnd = -1;
                for (int index = markerIndex + marker.length() - 1; index < serialized.length(); index++) {
                    if (serialized.charAt(index) == '{') depth++;
                    if (serialized.charAt(index) == '}' && --depth == 0) {
                        sectionEnd = index + 1;
                        break;
                    }
                }
                if (sectionEnd < 0) {
                    throw new IllegalArgumentException("Unclosed structural record");
                }
                if (sectionEnd < serialized.length() && serialized.charAt(sectionEnd) == '\n') sectionEnd++;
                return serialized.substring(0, sectionStart) + serialized.substring(sectionEnd);
            }
            markerIndex = serialized.indexOf(marker, markerIndex + marker.length());
        }
        throw new IllegalArgumentException("No structural record found for physical body " + physicalBodyId);
    }

    private static long nearestDefinitionId(String serialized, int offset) {
        int lineEnd = offset;
        while (lineEnd > 0) {
            int lineStart = serialized.lastIndexOf('\n', lineEnd - 1) + 1;
            String line = serialized.substring(lineStart, lineEnd).trim();
            if (line.startsWith("ID:")) {
                return Long.parseLong(line.substring("ID:".length()));
            }
            if (lineStart == 0) {
                break;
            }
            lineEnd = lineStart - 1;
        }
        return -1;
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
