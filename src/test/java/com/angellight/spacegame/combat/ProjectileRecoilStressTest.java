package com.angellight.spacegame.combat;

// TODO [DAMAGE-REWORK] Review this code when reworking damage and collision results.

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import java.util.Random;

import org.junit.jupiter.api.Test;

import com.angellight.spacegame.GameInitializer;
import com.angellight.spacegame.GameSimulation;
import com.angellight.spacegame.GameState;
import com.angellight.spacegame.geometry.Circle;
import com.angellight.spacegame.math.Vec2;
import com.angellight.spacegame.math.Angle2D;
import com.angellight.spacegame.physics.ConvexContact;
import com.angellight.spacegame.physics.Collider;
import com.angellight.spacegame.physics.PhysicalBody;
import com.angellight.spacegame.ship.SpaceShip;
import com.angellight.spacegame.world.SimulationEnvironment;

/** Exercises the starter gun's actual recoil and projectile bodies over production-sized ticks. */
class ProjectileRecoilStressTest {
    private static final double UPDATE_SECONDS = 1.0 / 240;
    private static final int PHYSICS_SUBSTEPS = 10;

    @Test
    void ninthShotReachesExpectedSpinAndContinuesThroughTheProductionTimeWindow() {
        GameState state = GameInitializer.create(SimulationEnvironment.EMPTY_SPACE);
        SpaceShip ship = state.getFirstPlayer().spacecraft();
        GameSimulation simulation = new GameSimulation(state);
        simulation.enableCollisionDiagnostics();
        double inertia = ship.physicalBody.getMomentOfInertia();
        double expectedAngularVelocity = 0;
        long impactEvents = 0;

        for (int shot = 1; shot <= 9; shot++) {
            Vec2 velocityBefore = copy(ship.physicalBody.getVelocity());
            double angularVelocityBefore = ship.physicalBody.getAngularVelocity();
            double heading = ship.physicalBody.getHeading().getTheta();
            Vec2 direction = ship.physicalBody.getHeading().rotate(new Vec2(1, 0));
            Projectile projectile = StarterProjectileLauncher.fire(state, ship);
            Vec2 offset = subtract(projectile.getPhysicalBody().getPosition(), ship.physicalBody.getPosition());
            double torqueImpulse = offset.x * -StarterProjectileLauncher.PROJECTILE_MASS_KILOGRAMS * direction.y * StarterProjectileLauncher.MUZZLE_SPEED_METERS_PER_SECOND
                    - offset.y * -StarterProjectileLauncher.PROJECTILE_MASS_KILOGRAMS * direction.x * StarterProjectileLauncher.MUZZLE_SPEED_METERS_PER_SECOND;
            expectedAngularVelocity = angularVelocityBefore + torqueImpulse / inertia;

            double separation = ConvexContact.separation(ship.physicalBody.getCollider().getGeometry(), heading, 0, 0, new Circle(StarterProjectileLauncher.PROJECTILE_RADIUS_METERS), 0, offset.x, offset.y);
            assertTrue(separation > 0, "Shot " + shot + " must start outside the ship geometry");
            assertEquals(expectedAngularVelocity, ship.physicalBody.getAngularVelocity(), 1e-10, "Shot " + shot + " must apply the mount's physical recoil torque");
            assertMuzzleImpulseIsEqualAndOpposite(ship, projectile, velocityBefore, angularVelocityBefore, offset, direction);

            for (int update = 0; update < 60; update++) {
                simulation.advance(UPDATE_SECONDS, PHYSICS_SUBSTEPS, Map.of());
                impactEvents += simulation.rigidCollisionWork().impactEvents();
                assertFiniteShip(ship, shot, update);
            }
        }

        assertEquals(9, state.projectileCount());
        assertEquals(178.6764705882353, ship.physicalBody.getAngularVelocity(), 1e-8);

        for (int update = 0; update < 20_100; update++) {
            simulation.advance(UPDATE_SECONDS, PHYSICS_SUBSTEPS, Map.of());
            impactEvents += simulation.rigidCollisionWork().impactEvents();
            assertFiniteShip(ship, 9, update);
        }

        assertTrue(state.getSimulationSeconds() >= 86.0 && state.getSimulationSeconds() <= 86.1);
        assertEquals(0, impactEvents, "Freely separating shots in empty space must not collide back into their ship");
    }

    @Test
    void repeatedFiringWithoutFlightInputRemainsSafeWhileInitiallyOnThePlanetSurface() {
        GameState state = GameInitializer.create(SimulationEnvironment.SOLAR_SYSTEM);
        SpaceShip ship = state.getFirstPlayer().spacecraft();
        GameSimulation simulation = new GameSimulation(state);
        simulation.enableCollisionDiagnostics();
        int shots = 0;

        for (int attempt = 0; attempt < 9 && !ship.isWreck(); attempt++) {
            StarterProjectileLauncher.fire(state, ship);
            shots++;
            for (int update = 0; update < 60; update++) {
                simulation.advance(UPDATE_SECONDS, PHYSICS_SUBSTEPS, Map.of());
                assertFiniteShip(ship, shots, update);
            }
        }

        assertEquals(9, shots, "The default solar-system launch path must reach the ninth recoil shot");

        for (int update = 0; update < 240; update++) {
            simulation.advance(UPDATE_SECONDS, PHYSICS_SUBSTEPS, Map.of());
            assertFiniteShip(ship, shots, update);
        }

        assertTrue(shots >= 1);
        if (ship.isWreck()) {
            assertTrue(ship.physicalBody.getCollider() != null);
            assertTrue(ship.physicalBody.getCollider() != null);
        }
        assertTrue(state.getSimulationSeconds() > 1);
    }

    @Test
    void seededProjectileImpactsExerciseHighSpinPropulsionAndOpposingContacts() {
        Random random = new Random(0x5F17C011L);
        double[] steps = {1.0 / 4800, 1.0 / 2400, 1.0 / 1200};
        for (int testCase = 0; testCase < 36; testCase++) {
            GameState state = GameInitializer.create(SimulationEnvironment.EMPTY_SPACE);
            SpaceShip ship = state.getFirstPlayer().spacecraft();
            double headingRadians = random.nextDouble() * 2 * Math.PI;
            Angle2D heading = new Angle2D(headingRadians);
            ship.physicalBody.setPosition(0, 0);
            ship.physicalBody.setHeading(heading);
            double initialAngularVelocity = random.nextDouble() * 460 - 230;
            ship.physicalBody.setAngularVelocity(initialAngularVelocity);
            Projectile projectile = StarterProjectileLauncher.fire(state, ship);

            Vec2 direction = new Vec2(Math.cos(headingRadians), Math.sin(headingRadians));
            Vec2 tangent = new Vec2(-direction.y, direction.x);
            double offsetDistance = ship.physicalBody.getCollider().getGeometry().support(1, 0) + StarterProjectileLauncher.PROJECTILE_RADIUS_METERS + 0.01;
            Vec2 offset = new Vec2(direction.x * offsetDistance, direction.y * offsetDistance);
            Vec2 shipPosition = ship.physicalBody.getPosition();
            projectile.getPhysicalBody().setPosition(shipPosition.x + offset.x, shipPosition.y + offset.y);
            double angularVelocity = ship.physicalBody.getAngularVelocity();
            Vec2 shipVelocity = ship.physicalBody.getVelocity();
            double closingSpeed = 25 + random.nextDouble() * 275;
            double tangentSpeed = random.nextDouble() * 80 - 40;
            projectile.getPhysicalBody().setVelocity(shipVelocity.x - angularVelocity * offset.y - closingSpeed * direction.x + tangentSpeed * tangent.x, shipVelocity.y + angularVelocity * offset.x - closingSpeed * direction.y + tangentSpeed * tangent.y);

            double rearSupport = ship.physicalBody.getCollider().getGeometry().support(-1, 0);
            PhysicalBody opposingContact = new PhysicalBody(state.identification, 1e12);
            opposingContact.setCollider(new Collider(new Circle(0.5)));
            double obstacleDistance = rearSupport + 0.5 - 0.01;
            opposingContact.setPosition(-direction.x * obstacleDistance, -direction.y * obstacleDistance);
            state.physics.bodies.add(opposingContact);

            double dt = steps[testCase % steps.length];
            GameSimulation simulation = new GameSimulation(state);
            double desiredHeading = headingRadians + random.nextDouble() * 0.6 - 0.3;
            boolean powered = testCase % 2 == 0;
            com.angellight.spacegame.ship.SpaceShipIntent intent = powered
                    ? new com.angellight.spacegame.ship.SpaceShipIntent(0.5, desiredHeading, angularVelocity)
                    : com.angellight.spacegame.ship.SpaceShipIntent.NONE;
            for (int update = 0; update < 8; update++) {
                try {
                    simulation.advance(dt, 1, Map.of(state.getFirstPlayer().id(), intent));
                } catch (com.angellight.spacegame.physics.CollisionResolutionException failure) {
                    throw new AssertionError("Seeded impact case=" + testCase + " update=" + update + " dt=" + dt + " angle=" + headingRadians + " initialOmega=" + initialAngularVelocity + " closing=" + closingSpeed + " tangent=" + tangentSpeed + " powered=" + powered + "\n" + failure.getMessage(), failure);
                }
                assertFiniteShip(ship, testCase, update);
                assertTrue(Double.isFinite(projectile.getPhysicalBody().getVelocity().x) && Double.isFinite(projectile.getPhysicalBody().getVelocity().y), "Projectile velocity case=" + testCase + " update=" + update);
            }
        }
    }

    private static void assertMuzzleImpulseIsEqualAndOpposite(SpaceShip ship, Projectile projectile, Vec2 shipVelocityBefore, double angularVelocityBefore, Vec2 offset, Vec2 direction) {
        Vec2 shipVelocityAfter = ship.physicalBody.getVelocity();
        Vec2 projectileVelocity = projectile.getPhysicalBody().getVelocity();
        double muzzleX = direction.x * StarterProjectileLauncher.MUZZLE_SPEED_METERS_PER_SECOND;
        double muzzleY = direction.y * StarterProjectileLauncher.MUZZLE_SPEED_METERS_PER_SECOND;
        double inheritedX = shipVelocityBefore.x - angularVelocityBefore * offset.y;
        double inheritedY = shipVelocityBefore.y + angularVelocityBefore * offset.x;
        assertEquals(inheritedX + muzzleX, projectileVelocity.x, 1e-9);
        assertEquals(inheritedY + muzzleY, projectileVelocity.y, 1e-9);
        double shipDeltaMomentumX = ship.physicalBody.getMass() * (shipVelocityAfter.x - shipVelocityBefore.x);
        double shipDeltaMomentumY = ship.physicalBody.getMass() * (shipVelocityAfter.y - shipVelocityBefore.y);
        assertEquals(0, shipDeltaMomentumX + StarterProjectileLauncher.PROJECTILE_MASS_KILOGRAMS * muzzleX, 1e-9);
        assertEquals(0, shipDeltaMomentumY + StarterProjectileLauncher.PROJECTILE_MASS_KILOGRAMS * muzzleY, 1e-9);
        double shipAngularImpulse = ship.physicalBody.getMomentOfInertia() * (ship.physicalBody.getAngularVelocity() - angularVelocityBefore);
        double projectileMuzzleAngularMomentum = offset.x * StarterProjectileLauncher.PROJECTILE_MASS_KILOGRAMS * muzzleY - offset.y * StarterProjectileLauncher.PROJECTILE_MASS_KILOGRAMS * muzzleX;
        assertEquals(0, shipAngularImpulse + projectileMuzzleAngularMomentum, 1e-9);
        assertTrue(Double.isFinite(projectileVelocity.x) && Double.isFinite(projectileVelocity.y));
    }

    private static void assertFiniteShip(SpaceShip ship, int shot, int update) {
        Vec2 position = ship.physicalBody.getPosition();
        Vec2 velocity = ship.physicalBody.getVelocity();
        assertTrue(Double.isFinite(position.x) && Double.isFinite(position.y), "Non-finite position after shot " + shot + ", update " + update);
        assertTrue(Double.isFinite(velocity.x) && Double.isFinite(velocity.y), "Non-finite velocity after shot " + shot + ", update " + update);
        assertTrue(Double.isFinite(ship.physicalBody.getAngularVelocity()), "Non-finite spin after shot " + shot + ", update " + update);
    }

    private static Vec2 copy(Vec2 value) { return new Vec2(value.x, value.y); }
    private static Vec2 subtract(Vec2 left, Vec2 right) { return new Vec2(left.x - right.x, left.y - right.y); }
}
