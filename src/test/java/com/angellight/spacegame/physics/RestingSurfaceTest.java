package com.angellight.spacegame.physics;

import static org.junit.jupiter.api.Assertions.*;
import java.util.Map;
import org.junit.jupiter.api.Test;
import com.angellight.spacegame.GameInitializer;
import com.angellight.spacegame.GameSimulation;
import com.angellight.spacegame.GameState;
import com.angellight.spacegame.math.Angle2D;
import com.angellight.spacegame.world.SimulationEnvironment;

class RestingSurfaceTest {
    @Test
    void surfaceWreckRemainsCollidableWhileAnotherShipRespondsToItsOwnIntent() {
        GameState state = resting(true);
        var wreck = state.getFirstPlayer().spacecraft();
        wreck.physicalBody.getCollider().fail();
        wreck.becomeWreck();
        var flying = new com.angellight.spacegame.ship.SpaceShip(state.identification, state.physics);
        state.addPlayer(2, flying);
        flying.physicalBody.setPosition(0, 510000);
        flying.physicalBody.setHeading(new Angle2D());
        flying.physicalBody.setVelocity(0, 0);
        GameSimulation simulation = new GameSimulation(state);
        for (int tick = 0; tick < 120; tick++) simulation.step(1d / 240, Map.of(2L, new com.angellight.spacegame.ship.SpaceShipIntent(1, 0)));
        assertTrue(flying.physicalBody.getVelocity().x > 2);
        assertFalse(flying.isWreck());
        assertTrue(wreck.physicalBody.getCollider().containsEffective(0, 0));
        assertEquals(0, wreck.getThrust().x);
        assertEquals(0.5, state.getSimulationSeconds(), 1e-12);
    }

    @Test
    void rotatingSurfaceRemainsBoundedOverTenSimulatedSecondsWithoutAttachingTheShip() {
        GameState state = resting(true);
        GameSimulation simulation = new GameSimulation(state);
        PhysicalBody planet = state.physics.bodies.get(0);
        PhysicalBody ship = state.getFirstPlayer().spacecraft().physicalBody;
        long checks = 0;
        for (int tick = 0; tick < 2400; tick++) {
            simulation.step(1d / 240, Map.of());
            checks += simulation.collisionWork().trajectoryChecks();
        }
        var p = ship.getPosition();
        var center = planet.getPosition();
        var v = ship.getVelocity();
        var primary = planet.getVelocity();
        double omega = planet.getAngularVelocity();
        assertTrue(Math.hypot(v.x - primary.x + omega * (p.y - center.y), v.y - primary.y - omega * (p.x - center.x)) < 2e-5);
        assertTrue(Math.abs(ship.getAngularVelocity() - omega) < 2e-5);
        assertTrue(Math.abs(planet.getCoordinateFrame().getPos(ship).y) < 0.001);
        assertFalse(state.getFirstPlayer().spacecraft().isWreck());
        assertTrue(checks < 2400 * 1000L, "Resting support should use local refinement rather than thousands of sweep searches per tick");
    }

    @Test
    void parentedAndUniverseCoordinatesProduceTheSameContactMotion() {
        GameState parented = resting(true);
        GameState inertial = resting(false);
        GameSimulation first = new GameSimulation(parented);
        GameSimulation second = new GameSimulation(inertial);
        for (int tick = 0; tick < 24; tick++) {
            first.step(1d / 240, Map.of());
            second.step(1d / 240, Map.of());
            PhysicalBody a = parented.getFirstPlayer().spacecraft().physicalBody;
            PhysicalBody b = inertial.getFirstPlayer().spacecraft().physicalBody;
            assertEquals(b.getPosition().x, a.getPosition().x, 2e-7);
            assertEquals(b.getPosition().y, a.getPosition().y, 2e-7);
            assertEquals(b.getVelocity().x, a.getVelocity().x, 2e-7);
            assertEquals(b.getVelocity().y, a.getVelocity().y, 2e-7);
            assertEquals(b.getAngularVelocity(), a.getAngularVelocity(), 2e-7);
        }
        assertTrue(first.collisionWork().trajectoryChecks() < 1000, "Resting contact must not repeatedly exhaust conservative sweep scans");
    }

    @Test
    void parentRotationDoesNotAddAnExtraTranslationOrRotateFreeFlightVelocity() {
        for (boolean contact : new boolean[] {false, true}) {
            var ids = new com.angellight.spacegame.IDGenerator();
            PhysicsRegistry registry = new PhysicsRegistry(ids);
            PhysicalBody parent = new PhysicalBody(ids, 1);
            PhysicalBody child = new PhysicalBody(ids, 1);
            parent.setAngularVelocity(0.5);
            child.setReferenceFrame(parent.getCoordinateFrame());
            child.setPosition(100, 0);
            child.setVelocity(0, 0);
            registry.bodies.add(child);
            registry.bodies.add(parent);
            if (contact) {
                parent.setCollider(new CircleCollider(1));
                child.setCollider(new CircleCollider(1));
                child.setPosition(2, 0);
                child.setVelocity(0, 0);
                new CollisionSolver(registry).advance(0.1);
            } else {
                registry.update(0.1);
            }
            assertEquals(contact ? 2 : 100, child.getPosition().x, 1e-12);
            assertEquals(0, child.getPosition().y, 1e-12);
            assertEquals(0, child.getVelocity().x, 1e-12);
            assertEquals(0, child.getVelocity().y, 1e-12);
        }
    }

    private static GameState resting(boolean parented) {
        GameState state = GameInitializer.create(SimulationEnvironment.SINGLE_PLANET);
        PhysicalBody planet = state.physics.bodies.get(0);
        PhysicalBody ship = state.getFirstPlayer().spacecraft().physicalBody;
        if (!parented) {
            ship.setReferenceFrame(ReferenceFrame.universe());
        }
        double radius = planet.getCollider().getRadius() + ship.getCollider().getGeometry().support(-1, 0) + ship.getCenterOfMass().x();
        ship.setHeading(new Angle2D());
        ship.setPosition(radius, 0);
        ship.setVelocity(0, planet.getAngularVelocity() * radius);
        ship.setAngularVelocity(planet.getAngularVelocity());
        return state;
    }
}
