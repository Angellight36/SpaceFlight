package com.angellight.spacegame.physics;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import org.junit.jupiter.api.Test;

import com.angellight.spacegame.GameSerialization;
import com.angellight.spacegame.GameSimulation;
import com.angellight.spacegame.GameState;
import com.angellight.spacegame.serialization.SerializationBuffer;
import com.angellight.spacegame.serialization.SerializationParser;
import com.angellight.spacegame.world.SimulationEnvironment;

class CompliantCollisionTest {
    @Test
    void splitsCompressionByStiffnessAndAddsOneEqualOppositeForce() {
        Fixture fixture = new Fixture();
        PhysicalBody soft = fixture.body(100, 0, 0, new CollisionMaterial(100, 0, 0.8, false, 1));
        PhysicalBody stiff = fixture.body(1, 1.6, 0, new CollisionMaterial(300, 0, 0.8, false, 1));
        fixture.collisions.resolve();
        assertEquals(0.3, soft.getCollider().getContactPlanes().get(0).compression(), 1e-12);
        assertEquals(0.1, stiff.getCollider().getContactPlanes().get(0).compression(), 1e-12);
        assertFalse(soft.getCollider().containsEffective(0.8, 0));
        assertTrue(soft.getCollider().containsEffective(0, 1));
        fixture.collisions.observePreparedForces(0.001, 0, new PairForceCheck(soft, stiff));
        assertEquals(0, stiff.getAccumulatedForce().x);
        assertEquals(0, stiff.getVelocity().x);
        fixture.collisions.advance(0.001);
        assertTrue(stiff.getVelocity().x > 0);
        assertEquals(0, 100 * soft.getVelocity().x + stiff.getVelocity().x, 1e-12);
    }

    @Test
    void combinesOpposingCutsAndRedistributesCompressionPastASideLimit() {
        Fixture fixture = new Fixture();
        PhysicalBody center = fixture.body(1, 0, 0, new CollisionMaterial(10, 0, 0.1, false, 0));
        PhysicalBody right = fixture.body(1, 1.7, 0, new CollisionMaterial(100, 0, 0.6, false, 0));
        fixture.body(1, -1.7, 0, new CollisionMaterial(100, 0, 0.6, false, 0));
        fixture.collisions.resolve();
        assertEquals(2, center.getCollider().getContactPlanes().size());
        assertEquals(0.2, right.getCollider().getContactPlanes().get(0).compression(), 1e-12);
        assertTrue(center.getCollider().containsEffective(0, 0));
        assertTrue(center.getCollider().containsEffective(0, 1));
        assertFalse(center.getCollider().containsEffective(0.95, 0));
        assertFalse(center.getCollider().containsEffective(-0.95, 0));
        assertEquals(0, center.getPosition().x);
        right.setPosition(3, 0);
        fixture.collisions.resolve();
        assertEquals(1, center.getCollider().getContactPlanes().size());
        assertTrue(right.getCollider().getContactPlanes().isEmpty());
    }

    @Test
    void breaksOnceOnlyAfterTheOtherSideRunsOutOfCompression() {
        Fixture fixture = new Fixture();
        PhysicalBody brittle = fixture.body(1, 0, 0, new CollisionMaterial(10, 0, 0.1, true, 0));
        PhysicalBody other = fixture.body(1, 1.75, 0, new CollisionMaterial(100, 0, 0.3, false, 0));
        fixture.collisions.resolve();
        assertFalse(brittle.getCollider().isFailed());
        assertTrue(fixture.collisions.drainFailures().isEmpty());
        other.setPosition(1.5, 0);
        fixture.collisions.resolve();
        assertTrue(brittle.getCollider().isFailed());
        assertEquals(brittle.getID(), fixture.collisions.drainFailures().get(0).bodyId());
        assertFalse(brittle.getCollider().containsEffective(0, 0));
        assertEquals(1.5, other.getPosition().x);
        fixture.collisions.resolve();
        assertTrue(fixture.collisions.drainFailures().isEmpty());
    }

    @Test
    void sweptLimitPreventsTunnellingAndConservesInertialMomentum() {
        Fixture fixture = new Fixture();
        PhysicalBody a = fixture.body(2, -2, 0, new CollisionMaterial(100, 0, 0.1, false, 0));
        PhysicalBody b = fixture.body(1, 2, 0, new CollisionMaterial(100, 0, 0.2, false, 0));
        a.setVelocity(300, 0);
        b.setVelocity(-100, 0);
        fixture.collisions.beginUpdate(true);
        fixture.collisions.advance(0.1);
        assertTrue(b.getPosition().x - a.getPosition().x >= 1.7 - 1e-9);
        assertEquals(500, 2 * a.getVelocity().x + b.getVelocity().x, 1e-10);
        assertTrue(fixture.collisions.captureDiagnostics().get(a.getID()).lastRigidTransfer().isPresent());
    }

    @Test
    void rigidBounceUsesConfiguredRestitutionWithoutAnElasticForce() {
        Fixture fixture = new Fixture();
        PhysicalBody a = fixture.body(1, -2, 0, new CollisionMaterial(0, 0, 0, false, 0.5));
        PhysicalBody b = fixture.body(1, 2, 0, CollisionMaterial.RIGID);
        a.setVelocity(100, 0);
        b.setVelocity(-100, 0);
        fixture.collisions.advance(0.1);
        assertEquals(-50, a.getVelocity().x, 1e-12);
        assertEquals(50, b.getVelocity().x, 1e-12);
        assertEquals(11, b.getPosition().x - a.getPosition().x, 1e-12);
    }

    @Test
    void denseCoincidentBodiesSeparateWithoutCreatingMomentum() {
        Fixture fixture = new Fixture();
        for (int index = 0; index < 24; index++) fixture.body(1, 0, 0, CollisionMaterial.RIGID);
        fixture.collisions.resolve();
        for (int i = 0; i < fixture.state.physics.bodies.size(); i++) {
            PhysicalBody a = fixture.state.physics.bodies.get(i);
            assertEquals(0, a.getVelocity().x);
            for (int j = i + 1; j < fixture.state.physics.bodies.size(); j++) {
                PhysicalBody b = fixture.state.physics.bodies.get(j);
                assertTrue(Math.abs(a.getPosition().x - b.getPosition().x) >= 2 - 1e-9);
            }
        }
    }

    @Test
    void sweptFailurePersistsWithoutReplayingTheEventAfterLoad() {
        Fixture fixture = new Fixture();
        PhysicalBody brittle = fixture.body(1, -2, 0, new CollisionMaterial(100, 0, 0.2, true, 0));
        PhysicalBody other = fixture.body(1, 2, 0, CollisionMaterial.RIGID);
        brittle.setVelocity(100, 0);
        other.setVelocity(-100, 0);
        GameSimulation simulation = new GameSimulation(fixture.state);
        simulation.step(0.1, Map.of());
        assertEquals(brittle.getID(), simulation.drainMaterialFailures().get(0).bodyId());
        assertTrue(brittle.getVelocity().x > 0 && brittle.getVelocity().x < 100);
        assertEquals(0, brittle.getVelocity().x + other.getVelocity().x, 1e-12);
        GameState restored = GameSerialization.createRegistry().bind(SerializationParser.parse(save(fixture.state))).get("GameState").asObject(GameState.class);
        assertTrue(restored.physics.bodies.get(0).getCollider().isFailed());
        GameSimulation resumed = new GameSimulation(restored);
        resumed.step(0.1, Map.of());
        assertTrue(resumed.drainMaterialFailures().isEmpty());
    }

    @Test
    void restingLoadSettlesAndStaticFrictionHoldsAtTheCompressedSurface() {
        Fixture fixture = new Fixture();
        PhysicalBody ground = fixture.body(1e6, 0, 0, CollisionMaterial.RIGID);
        PhysicalBody ship = fixture.body(1, 2, 0, new CollisionMaterial(1000, 2, 0.2, false, 0));
        for (int step = 0; step < 2000; step++) {
            ground.addForce(10, 0);
            ship.addForce(-10, 0);
            fixture.step(0.002);
        }
        assertEquals(1.99, ship.getPosition().x - ground.getPosition().x, 1e-7);
        assertEquals(0, ship.getVelocity().x - ground.getVelocity().x, 1e-7);
        for (int step = 0; step < 100; step++) {
            ground.addForce(10, -3);
            ship.addForce(-10, 3);
            fixture.step(0.002);
        }
        assertEquals(0, ship.getVelocity().y - ground.getVelocity().y, 1e-9);
        assertEquals(0, ship.getPosition().y - ground.getPosition().y, 1e-9);
    }

    @Test
    void stiffContactAtLargeTimestepStaysFiniteAndWithinItsLimits() {
        Fixture fixture = new Fixture();
        PhysicalBody a = fixture.body(1, 0, 0, new CollisionMaterial(1e15, 0, 0.25, false, 0));
        PhysicalBody b = fixture.body(1, 1.9, 0, CollisionMaterial.RIGID);
        for (int step = 0; step < 10; step++) fixture.step(0.1);
        assertTrue(Double.isFinite(a.getPosition().x));
        assertTrue(b.getPosition().x - a.getPosition().x >= 1.75 - 1e-9);
        assertEquals(0, a.getVelocity().x + b.getVelocity().x, 1e-12);
    }

    @Test
    void restoresMaterialAndRebuildsCutsBeforeEquivalentContinuation() {
        Fixture fixture = new Fixture();
        PhysicalBody a = fixture.body(1, 0, 0, new CollisionMaterial(120, 2, 0.25, true, 0.25));
        fixture.body(1, 1.9, 0, CollisionMaterial.RIGID);
        GameSimulation original = new GameSimulation(fixture.state);
        original.advance(0.01, 2, Map.of());
        String text = save(fixture.state);
        GameState restored = GameSerialization.createRegistry().bind(SerializationParser.parse(text)).get("GameState").asObject(GameState.class);
        GameSimulation resumed = new GameSimulation(restored);
        assertEquals(a.getCollider().getMaterial(), restored.physics.bodies.get(0).getCollider().getMaterial());
        assertEquals(a.getCollider().getContactPlanes(), restored.physics.bodies.get(0).getCollider().getContactPlanes());
        assertEquals(text, save(restored));
        original.advance(0.02, 4, Map.of());
        resumed.advance(0.02, 4, Map.of());
        assertEquals(save(fixture.state), save(restored));
    }

    private static String save(GameState state) {
        SerializationBuffer data = new SerializationBuffer();
        data.put("GameState", state);
        return data.toString();
    }

    private record PairForceCheck(PhysicalBody soft, PhysicalBody stiff) implements java.util.function.DoubleConsumer {
        @Override
        public void accept(double time) {
            assertEquals(30, stiff.getAccumulatedForce().x, 1e-10);
            assertEquals(-30, soft.getAccumulatedForce().x, 1e-10);
        }
    }

    private static final class Fixture {
        private final GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        private final CollisionSolver collisions = new CollisionSolver(state.physics);

        private PhysicalBody body(double mass, double x, double y, CollisionMaterial material) {
            PhysicalBody body = new PhysicalBody(state.identification, mass);
            CircleCollider collider = new CircleCollider(1);
            collider.setMaterial(material);
            body.setCollider(collider);
            body.setPosition(x, y);
            state.physics.bodies.add(body);
            return body;
        }

        private void step(double seconds) {
            collisions.advance(seconds);
        }
    }
}
