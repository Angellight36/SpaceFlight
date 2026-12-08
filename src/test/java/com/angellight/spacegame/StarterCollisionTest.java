package com.angellight.spacegame;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import com.angellight.spacegame.physics.CircleCollider;
import com.angellight.spacegame.physics.Collider;
import com.angellight.spacegame.physics.PhysicalBody;
import com.angellight.spacegame.physics.CollisionMaterial;
import com.angellight.spacegame.physics.CollisionSolver;
import com.angellight.spacegame.physics.StructuralIntegrity;
import com.angellight.spacegame.physics.StructuralMaterial;
import com.angellight.spacegame.math.Angle2D;
import com.angellight.spacegame.serialization.SaveStorage;
import com.angellight.spacegame.ship.SpaceShipIntent;
import com.angellight.spacegame.math.Vec2;
import com.angellight.spacegame.math.VectorMath;
import com.angellight.spacegame.world.SimulationEnvironment;
import com.angellight.spacegame.world.BodyFactory;

class StarterCollisionTest {
    @Test
    void denseOpposingContactsAreIndependentOfRegistryOrder() {
        PhysicalBody[] forward = denseContacts(false);
        PhysicalBody[] reverse = denseContacts(true);
        for (int i = 0; i < forward.length; i++) {
            assertEquals(forward[i].getVelocity().x, reverse[i].getVelocity().x, 1e-10);
            assertEquals(forward[i].getVelocity().y, reverse[i].getVelocity().y, 1e-10);
            assertTrue(forward[i].getCollider().containsEffective(0, 0));
        }
        assertEquals(0, forward[0].getVelocity().x, 1e-10);
        assertEquals(0, forward[0].getVelocity().y, 1e-10);
    }

    private static PhysicalBody[] denseContacts(boolean reverse) {
        GameState state = GameInitializer.createWorld(SimulationEnvironment.EMPTY_SPACE);
        PhysicalBody[] bodies = new PhysicalBody[9];
        for (int i = 0; i < bodies.length; i++) {
            bodies[i] = new PhysicalBody(state.identification, 1);
            double radius = i == 0 ? 1 : 0.1;
            var collider = new CircleCollider(radius, 0, 0);
            collider.setMaterial(new CollisionMaterial(100, 0, radius * 0.3, false, 1));
            bodies[i].setCollider(collider);
            if (i != 0) {
                double angle = (i - 1) * Math.PI / 4;
                bodies[i].setPosition(1.08 * Math.cos(angle), 1.08 * Math.sin(angle));
            }
        }
        for (int i = 0; i < bodies.length; i++) state.physics.bodies.add(bodies[reverse ? bodies.length - 1 - i : i]);
        new CollisionSolver(state.physics).advance(0.05);
        return bodies;
    }

    @Test
    void starterMaterialsCoverAllEntityKinds() {
        IDGenerator ids = new IDGenerator();
        var star = BodyFactory.star(ids).build().physicalBody.getCollider();
        var planet = BodyFactory.planet(ids).build().physicalBody.getCollider();
        var moon = BodyFactory.moon(ids).build().physicalBody.getCollider();
        var asteroid = BodyFactory.asteroid(ids).build().physicalBody.getCollider();
        assertEquals(0, star.getMaterial().maxCompression());
        assertFalse(star.getMaterial().breakable());
        for (var surface : new Collider[] {planet, moon, asteroid}) {
            assertTrue(surface.getMaterial().maxCompression() > 0);
            assertFalse(surface.getMaterial().breakable());
        }
        var ship = GameInitializer.create(SimulationEnvironment.EMPTY_SPACE).getFirstPlayer().spacecraft();
        assertTrue(ship.physicalBody.getCollider().getMaterial().breakable());
    }

    @Test
    void starterPlanetSupportsLandingAndHighSpeedFailure() {
        GameState landing = TestWorlds.create(SimulationEnvironment.SINGLE_PLANET);
        PhysicalBody planet = landing.physics.bodies.get(0);
        var ship = landing.getFirstPlayer().spacecraft();
        ship.physicalBody.setHeading(new Angle2D(0));
        ship.physicalBody.setAngularVelocity(planet.getAngularVelocity());
        double radius = planet.getCollider().getRadius() + ship.physicalBody.getCollider().getGeometry().support(-1, 0);
        ship.physicalBody.setPosition(radius + 0.5, 0);
        ship.physicalBody.setVelocity(planet.getVelocity().x - 1, planet.getVelocity().y + planet.getAngularVelocity() * (radius + 0.5));
        new GameSimulation(landing).advance(3, 300, Map.of());
        double separation = VectorMath.length(VectorMath.subtract(ship.physicalBody.getPosition(), planet.getPosition()));
        assertFalse(ship.isWreck());
        assertEquals(radius, separation, 0.02);
        assertTrue(VectorMath.length(planet.getCoordinateFrame().getVel(ship.physicalBody)) < 0.1);

        GameState impact = TestWorlds.create(SimulationEnvironment.SINGLE_PLANET);
        PhysicalBody target = impact.physics.bodies.get(0);
        target.setAngularVelocity(0);
        var wreck = impact.getFirstPlayer().spacecraft();
        wreck.physicalBody.setHeading(new Angle2D(0));
        wreck.physicalBody.setAngularVelocity(0);
        wreck.physicalBody.setPosition(radius + 5, 0);
        wreck.physicalBody.setVelocity(target.getVelocity().x - 300, target.getVelocity().y);
        new GameSimulation(impact).advance(0.1, 10, Map.of());
        assertTrue(wreck.isWreck());
        assertFalse(wreck.physicalBody.getCollider().isFailed());
        assertTrue(wreck.physicalBody.getCollider().containsEffective(0, 0));
        assertTrue(wreck.physicalBody.getPosition().x - target.getPosition().x > 0);
    }

    @Test
    void starterImpactIsConsistentAcrossGlobalPhysicsIntervals() {
        ImpactOutcome coarse = impactOutcome(1);
        ImpactOutcome fine = impactOutcome(100);
        System.out.println("Starter impact at 0.1 s versus 0.001 s intervals: velocity=" + coarse.relativeVelocity() + ", " + fine.relativeVelocity() + " m/s, integrity=" + coarse.integrity() + ", " + fine.integrity());
        assertEquals(fine.relativeVelocity(), coarse.relativeVelocity(), 0.1);
        assertEquals(fine.integrity(), coarse.integrity(), 0);
        assertEquals(fine.failed(), coarse.failed());
        assertEquals(fine.failureSeconds(), coarse.failureSeconds(), 0.001);
        assertTrue(coarse.failed(), "A direct 300 m/s starter spacecraft impact must traverse the resolved collision-to-damage path");
    }

    @Test
    void simultaneousThreeBodyImpactDamageIsIndependentOfRegistryOrder() {
        SimultaneousOutcome forward = simultaneousThreeBodyImpact(false);
        SimultaneousOutcome reverse = simultaneousThreeBodyImpact(true);

        assertEquals(2, forward.impacts());
        assertEquals(forward.impacts(), reverse.impacts());
        assertTrue(forward.integrity() > 0 && forward.integrity() < 100);
        assertEquals(forward.integrity(), reverse.integrity(), 1e-10);
        assertEquals(forward.catastrophic(), reverse.catastrophic());
        assertFalse(forward.catastrophic());
    }

    private static SimultaneousOutcome simultaneousThreeBodyImpact(boolean reverseRegistry) {
        GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
        PhysicalBody left = new PhysicalBody(state.identification, 1);
        PhysicalBody middle = new PhysicalBody(state.identification, 1);
        PhysicalBody right = new PhysicalBody(state.identification, 1);
        left.setCollider(new CircleCollider(0.5));
        middle.setCollider(new CircleCollider(0.5));
        right.setCollider(new CircleCollider(0.5));
        middle.setStructuralIntegrity(new StructuralIntegrity(new StructuralMaterial(2700, 100, 1000, 20, 1000, 1000, 1e9, 1000, 10, 1, 1), 100));
        left.setPosition(-1, 0);
        middle.setPosition(0, 0);
        right.setPosition(1, 0);
        left.setVelocity(1430, 0);
        right.setVelocity(-110, 0);
        if (reverseRegistry) {
            state.physics.bodies.add(right);
            state.physics.bodies.add(middle);
            state.physics.bodies.add(left);
        } else {
            state.physics.bodies.add(left);
            state.physics.bodies.add(middle);
            state.physics.bodies.add(right);
        }
        GameSimulation simulation = new GameSimulation(state);
        simulation.step(0.001, Map.of());
        return new SimultaneousOutcome(simulation.rigidCollisionAdvance().impactsApplied(), middle.getStructuralIntegrity().integrity(), middle.getStructuralIntegrity().catastrophicFailure());
    }

    private static ImpactOutcome impactOutcome(int steps) {
        GameState state = TestWorlds.create(SimulationEnvironment.SINGLE_PLANET);
        var planet = state.physics.bodies.get(0);
        var ship = state.getFirstPlayer().spacecraft();
        // Isolate the impact interval comparison from planetary surface rotation;
        // co-rotating surface contact is covered by the dedicated rotational tests.
        planet.setAngularVelocity(0);
        ship.physicalBody.setHeading(new Angle2D(0));
        ship.physicalBody.setAngularVelocity(0);
        double radius = planet.getCollider().getRadius() + ship.physicalBody.getCollider().getGeometry().support(-1, 0);
        ship.physicalBody.setPosition(radius + 5, 0);
        ship.physicalBody.setVelocity(planet.getVelocity().x - 300, planet.getVelocity().y);
        GameSimulation simulation = new GameSimulation(state);
        simulation.advance(0.1, steps, Map.of());
        assertTrue(simulation.rigidCollisionAdvance().impactsApplied() > 0, "Rigid impact must be applied at " + steps + " physics steps");
        double relativeVelocity = ship.physicalBody.getVelocity().x - planet.getVelocity().x;
        assertTrue(relativeVelocity > -299, "Impact response must change the projectile velocity; final relative vx=" + relativeVelocity);
        StructuralIntegrity integrity = ship.physicalBody.getStructuralIntegrity();
        return new ImpactOutcome(relativeVelocity, integrity.integrity(), integrity.failureSimulationSeconds(), integrity.failed());
    }

    private record ImpactOutcome(double relativeVelocity, double integrity, double failureSeconds, boolean failed) { }

    private record SimultaneousOutcome(int impacts, double integrity, boolean catastrophic) { }

    @Test
    void reportStarterRestingContact() {
        GameState state = TestWorlds.create(SimulationEnvironment.SOLAR_SYSTEM);
        var planet = state.physics.bodies.get(1);
        var ship = state.getFirstPlayer().spacecraft().physicalBody;
        GameSimulation simulation = new GameSimulation(state);
        double maxSpeed = 0;
        double maxCompression = 0;
        for (int i = 0; i < 20; i++) {
            simulation.advance(0.1, 100, Map.of());
            double dx = ship.getPosition().x - planet.getPosition().x;
            double dy = ship.getPosition().y - planet.getPosition().y;
            maxCompression = Math.max(maxCompression, planet.getCollider().getRadius() + ship.getCollider().getGeometry().support(-1, 0) - Math.hypot(dx, dy));
            maxSpeed = Math.max(maxSpeed, VectorMath.length(planet.getCoordinateFrame().getVel(ship)));
        }
        System.out.println("Starter rest over 2 s: max compression m=" + maxCompression + ", max center-relative speed m/s=" + maxSpeed);
        assertTrue(maxCompression < 0.0001);
        assertTrue(maxSpeed < 0.001, "A small center-relative speed is compatible with the single curved contact rolling within the point-speed test");
    }

    @Test
    void spawnsAroundMovingPlanetWithoutOverlapsAndFacingOutward() {
        GameState state = GameInitializer.createWorld(SimulationEnvironment.SINGLE_PLANET);
        PhysicalBody planet = state.physics.bodies.get(0);
        planet.setPosition(1e8, -2e8);
        planet.setVelocity(12, -4);
        boolean positive = false;
        boolean negative = false;
        for (int i = 1; i <= 30; i++) {
            var ship = GameInitializer.spawnPlayer(state, i).spacecraft().physicalBody;
            double x = ship.getPosition().x - planet.getPosition().x;
            double y = ship.getPosition().y - planet.getPosition().y;
            double distance = Math.hypot(x, y);
            assertEquals(planet.getCollider().getRadius() + ship.getCollider().getGeometry().support(-1, 0), distance, 1e-6);
            assertEquals(x / distance, ship.getHeadingRef().getCos(), 1e-12);
            assertEquals(y / distance, ship.getHeadingRef().getSin(), 1e-12);
            assertTrue(VectorMath.length(planet.getCoordinateFrame().getVel(ship)) < 1e-8);
            for (PhysicalBody other : state.physics.bodies) {
                if (other == ship || other == planet) {
                    continue;
                }
                assertTrue(Math.hypot(other.getPosition().x - ship.getPosition().x, other.getPosition().y - ship.getPosition().y) >= 1);
            }
            positive |= y > 0;
            negative |= y < 0;
        }
        assertTrue(positive && negative);
    }

    @Test
    void failedShipRemainsCollidableAndSurvivesSaveAndRespawn(@TempDir Path directory) throws Exception {
        GameState state = GameInitializer.create(SimulationEnvironment.EMPTY_SPACE);
        var player = state.getFirstPlayer();
        var ship = player.spacecraft();
        PhysicalBody obstacle = new PhysicalBody(state.identification, 1);
        obstacle.setCollider(new CircleCollider(0.5));
        obstacle.setPosition(2, 0);
        state.physics.bodies.add(obstacle);
        ship.physicalBody.setVelocity(300, 0);
        GameSimulation simulation = new GameSimulation(state);
        simulation.step(0.1, Map.of());
        assertTrue(ship.isWreck());
        assertFalse(ship.physicalBody.getCollider().isFailed());
        assertTrue(ship.physicalBody.getCollider().containsEffective(0, 0));
        assertEquals(300, ship.physicalBody.getVelocity().x + obstacle.getVelocity().x, 1e-8);
        assertTrue(obstacle.getPosition().x - ship.physicalBody.getPosition().x >= 1 - ship.physicalBody.getCollider().getMaterial().maxCompression() - 1e-8);
        ship.physicalBody.clearForces();
        ship.updateForces(new SpaceShipIntent(1.0, 0.5));
        assertEquals(0, ship.physicalBody.getAccumulatedForce().x);

        // A later body must still collide with the wreck, not pass through it.
        ship.physicalBody.setPosition(10, 0);
        ship.physicalBody.setVelocity(0, 0);
        obstacle.setPosition(100, 0);
        PhysicalBody striker = new PhysicalBody(state.identification, 1);
        striker.setCollider(new CircleCollider(0.5));
        striker.setPosition(13, 0);
        striker.setVelocity(-10, 0);
        state.physics.bodies.add(striker);
        simulation.step(0.5, Map.of());
        assertEquals(-10, ship.physicalBody.getVelocity().x + striker.getVelocity().x, 1e-8);
        assertTrue(ship.physicalBody.getVelocity().x < -1);
        assertTrue(striker.getPosition().x > ship.physicalBody.getPosition().x);

        SaveStorage storage = new SaveStorage(directory);
        storage.save("wreck", state);
        GameState loaded = storage.load("wreck");
        var loadedPlayer = loaded.getFirstPlayer();
        var old = loadedPlayer.spacecraft();
        assertTrue(old.isWreck());
        assertTrue(old.physicalBody.getCollider().containsEffective(0, 0));
        long playerID = loadedPlayer.getID();
        var replacement = GameInitializer.respawnPlayer(loaded, loadedPlayer);
        assertEquals(playerID, loadedPlayer.getID());
        assertSame(replacement, loadedPlayer.spacecraft());
        assertTrue(old.isWreck());
        assertNotEquals(old.getID(), replacement.getID());
        storage.save("respawn", loaded);
        GameState reloaded = storage.load("respawn");
        assertEquals(replacement.getID(), reloaded.getFirstPlayer().spacecraft().getID());
        assertTrue(reloaded.spacecraft.iterator().next().isWreck());
        new GameSimulation(loaded).step(0.01, Map.of());
        new GameSimulation(reloaded).step(0.01, Map.of());
        for (int i = 0; i < loaded.physics.bodies.size(); i++) {
            GameSimulationTest.exactBody(loaded.physics.bodies.get(i), reloaded.physics.bodies.get(i));
        }
    }
}
