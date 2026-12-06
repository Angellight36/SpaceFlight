package com.angellight.spacegame;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import com.angellight.spacegame.math.Vec2;
import com.angellight.spacegame.world.SimulationEnvironment;

class CombatTestEnvironmentTest {
    @Test
    void combatScenarioProvidesNearbyPhysicalTargetsAndSafePlayerRespawns() {
        GameState state = GameInitializer.create(SimulationEnvironment.COMBAT_TEST);
        assertEquals(0, state.universe.starSystems.size());
        assertEquals(4, count(state.spacecraft));
        assertEquals(4, state.physics.bodies.size());
        assertEquals(1, count(state.players));
        GameState.Player second = GameInitializer.spawnPlayer(state, 2);
        assertEquals(5, count(state.spacecraft));
        assertNoOverlap(state, state.getFirstPlayer().spacecraft().physicalBody, second.spacecraft().physicalBody);
        assertTrue(Math.hypot(second.spacecraft().physicalBody.getPosition().x, second.spacecraft().physicalBody.getPosition().y) < 8);
        Vec2 velocity = second.spacecraft().physicalBody.getVelocity();
        assertEquals(0, velocity.x, 0);
        assertEquals(0, velocity.y, 0);
    }

    @Test
    void combatEnvironmentIsSelectableFromLaunchArgumentsWithoutChangingDefault() {
        assertEquals(SimulationEnvironment.SOLAR_SYSTEM, SimulationEnvironment.fromArguments(new String[0]));
        assertEquals(SimulationEnvironment.COMBAT_TEST, SimulationEnvironment.fromArguments(new String[] {"--environment=combat-test"}));
        assertEquals("combat-test", SimulationEnvironment.COMBAT_TEST.getArgument());
    }

    private static int count(Iterable<?> values) {
        int count = 0;
        for (Object value : values) count++;
        return count;
    }

    private static void assertNoOverlap(GameState state, com.angellight.spacegame.physics.PhysicalBody first, com.angellight.spacegame.physics.PhysicalBody second) {
        for (var body : state.physics.bodies) {
            if (body == first || body == second || body.getCollider() == null) {
                continue;
            }
            double distance = Math.hypot(body.getPosition().x - first.getPosition().x, body.getPosition().y - first.getPosition().y);
            assertFalse(distance < body.getCollider().getRadius() + first.getCollider().getRadius());
            distance = Math.hypot(body.getPosition().x - second.getPosition().x, body.getPosition().y - second.getPosition().y);
            assertFalse(distance < body.getCollider().getRadius() + second.getCollider().getRadius());
        }
        double shipDistance = Math.hypot(first.getPosition().x - second.getPosition().x, first.getPosition().y - second.getPosition().y);
        assertFalse(shipDistance < first.getCollider().getRadius() + second.getCollider().getRadius());
    }
}
