package com.angellight.spacegame.network;

// TODO [DAMAGE-REWORK] Review this code when reworking damage and collision results.

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.angellight.spacegame.server.ServerLoop;
import com.angellight.spacegame.combat.Projectile;
import com.angellight.spacegame.combat.StarterProjectileLauncher;
import com.angellight.spacegame.GameInitializer;
import com.angellight.spacegame.GameState;
import com.angellight.spacegame.math.Angle2D;
import com.angellight.spacegame.math.Vec2;
import com.angellight.spacegame.physics.PhysicalBody;
import com.angellight.spacegame.network.transport.InProcessTransport;
import com.angellight.spacegame.network.transport.Transport;
import com.angellight.spacegame.network.transport.TransportOptions;
import com.angellight.spacegame.ship.SpaceShipIntent;
import com.angellight.spacegame.world.CelestialBody;
import com.angellight.spacegame.world.SimulationEnvironment;
import com.angellight.spacegame.world.StarSystem;

class ProjectileIntegrationTest {
    @Test
    void localSinglePlayerServerAcceptsNineProductionLauncherShotsWithoutNumericalPause() throws InterruptedException {
        GameState state = GameInitializer.createWorld(SimulationEnvironment.SOLAR_SYSTEM);
        double updateSeconds = 1.0 / 240;
        try (InProcessTransport serverTransport = InProcessTransport.listen(TransportOptions.DEFAULT); Transport client = serverTransport.connect()) {
            long peer = HandshakeTestSupport.connected(client);
            ServerLoop server = new ServerLoop(state, serverTransport, 10);
            server.update(updateSeconds / 2);
            HandshakeTestSupport.respond(client, peer, HandshakeTestSupport.challenge(client));
            server.update(updateSeconds / 2);
            PlayerAssignmentPacket assignment = HandshakeTestSupport.assignment(client);
            GameState.Player player = server.playerForConnection(peer).orElseThrow();
            assertEquals(assignment.spacecraftId(), player.spacecraft().getID());
            placeAtDeterministicStarterSurface(state, player.spacecraft().physicalBody);

            long projectileAllocationStart = state.identification.getCurrentCount();
            List<Projectile> launchedProjectiles = new ArrayList<>();
            for (int shot = 1; shot <= 9; shot++) {
                if (shot > 1) {
                    Thread.sleep(35);
                }
                assertTrue(client.send(peer, PacketSerializer.serialize(new FireProjectilePacket(assignment.spacecraftId(), shot))));
                server.update(updateSeconds);
                captureNewProjectiles(state, launchedProjectiles);
                assertEquals(shot, launchedProjectiles.size(), "Each accepted fire request creates one inspectable projectile");
                assertEquals(projectileAllocationStart + 2 * shot, state.identification.getCurrentCount(), "Each accepted projectile allocates its entity and body identities before its later collision lifecycle");
                for (int tick = 1; tick <= 60; tick++) server.update(updateSeconds);
                assertNull(server.getSimulationFault(), "Local authoritative server paused after shot " + shot);
            }

            assertEquals(projectileAllocationStart + 18, state.identification.getCurrentCount(), "All nine fire requests should allocate one round each");
            assertProjectileCollisionLifecycle(state, launchedProjectiles);
            int ticksAfterShots = 0;
            while (state.getSimulationSeconds() < 86.014) {
                server.update(updateSeconds);
                while (client.pollEvent() != null) { }
                assertNull(server.getSimulationFault(), "Local authoritative server paused at update " + ticksAfterShots + " after the ninth shot");
                ticksAfterShots++;
            }
            assertEquals(0, state.projectileCount(), "All starter projectiles should reach their configured 30-second lifetime");
            assertTrue(state.getSimulationSeconds() >= 86.014);
        }
    }

    private static void captureNewProjectiles(GameState state, List<Projectile> launchedProjectiles) {
        for (Projectile projectile : state.projectiles) {
            if (!launchedProjectiles.contains(projectile)) {
                launchedProjectiles.add(projectile);
            }
        }
    }

    private static void assertProjectileCollisionLifecycle(GameState state, List<Projectile> launchedProjectiles) {
        int collisionDestroyed = 0;
        int unaffectedAndActive = 0;
        for (Projectile projectile : launchedProjectiles) {
            PhysicalBody body = projectile.getPhysicalBody();
            if (body.getStructuralIntegrity().failed()) {
                collisionDestroyed++;
                assertTrue(body.getStructuralIntegrity().failureSource().startsWith("impact with body #"));
                assertTrue(body.getStructuralIntegrity().failureSimulationSeconds() < state.getSimulationSeconds());
                assertFalseContains(state.projectiles, projectile, "A failed projectile must be removed from active projectile membership");
                assertTrue(!containsBody(state, body), "A failed projectile body must be removed after its resolved impact");
            }
            else {
                unaffectedAndActive++;
                assertTrue(contains(state.projectiles, projectile), "Unaffected rounds must remain active after the two collision removals");
                assertTrue(containsBody(state, body), "Unaffected rounds must remain registered in the physics world");
            }
        }
        assertEquals(2, collisionDestroyed, "The two mutually colliding rounds should be removed by structural failure");
        assertEquals(7, unaffectedAndActive, "The other seven launched rounds should survive and stay active");
        assertEquals(7, state.projectileCount());
    }

    private static boolean contains(Iterable<Projectile> projectiles, Projectile target) {
        for (Projectile projectile : projectiles) {
            if (projectile == target) {
                return true;
            }
        }
        return false;
    }

    private static boolean containsBody(GameState state, PhysicalBody target) {
        for (PhysicalBody body : state.physics.bodies) {
            if (body == target) {
                return true;
            }
        }
        return false;
    }

    private static void assertFalseContains(Iterable<Projectile> projectiles, Projectile target, String message) {
        assertTrue(!contains(projectiles, target), message);
    }

    private static void placeAtDeterministicStarterSurface(GameState state, PhysicalBody ship) {
        PhysicalBody planet = null;
        for (StarSystem system : state.universe.starSystems) {
            for (CelestialBody body : system.bodies) {
                if (body.getKind() == CelestialBody.Kind.PLANET) {
                    planet = body.physicalBody;
                    break;
                }
            }
            if (planet != null) {
                break;
            }
        }
        if (planet == null) {
            throw new AssertionError("Solar-system environment has no starter planet");
        }
        ship.setHeading(new Angle2D(0));
        double roundingGap = 2 * Math.max(Math.ulp(planet.getPosition().x), Math.ulp(planet.getPosition().y));
        double radialDistance = planet.getCollider().getRadius() + ship.getCollider().getGeometry().support(-1, 0) + roundingGap;
        ship.setPosition(planet.getPosition().x + radialDistance, planet.getPosition().y);
        ship.setVelocity(planet.getVelocity().x, planet.getVelocity().y);
        ship.setAngularVelocity(0);
    }

    @Test
    void serverCreatesProjectilesOnlyForAssignedCraftAndFreshFireSequence() throws InterruptedException {
        GameState state = GameInitializer.createWorld(SimulationEnvironment.EMPTY_SPACE);
        try (InProcessTransport listener = InProcessTransport.listen(TransportOptions.DEFAULT); Transport client = listener.connect()) {
            long connection = HandshakeTestSupport.connected(client);
            ServerLoop server = new ServerLoop(state, listener, 1);
            server.update(0.001);
            HandshakeTestSupport.respond(client, connection, HandshakeTestSupport.challenge(client));
            server.update(0.001);
            PlayerAssignmentPacket assignment = HandshakeTestSupport.assignment(client);
            GameState.Player player = server.playerForConnection(connection).orElseThrow();
            assertEquals(assignment.spacecraftId(), player.spacecraft().getID());

            assertTrue(client.send(connection, PacketSerializer.serialize(new FireProjectilePacket(assignment.spacecraftId(), 1))));
            server.update(1.0 / 240);
            assertEquals(1, state.projectileCount());
            assertEquals(2, state.physics.bodies.size());

            assertTrue(client.send(connection, PacketSerializer.serialize(new FireProjectilePacket(assignment.spacecraftId(), 1))));
            server.update(1.0 / 240);
            assertEquals(1, state.projectileCount());

            assertTrue(client.send(connection, PacketSerializer.serialize(new FireProjectilePacket(assignment.spacecraftId() + 1000, 2))));
            server.update(1.0 / 240);
            assertEquals(1, state.projectileCount());
            assertEquals(StarterProjectileLauncher.MUZZLE_SPEED_METERS_PER_SECOND, state.projectiles.iterator().next().getPhysicalBody().getVelocity().x, 1e-9);
        }
    }

    @Test
    void assignedProjectileRecoilsShooterDestroysRegisteredTargetAndWreckStaysInert() throws InterruptedException {
        GameState state = GameInitializer.createWorld(SimulationEnvironment.EMPTY_SPACE);
        try (InProcessTransport listener = InProcessTransport.listen(TransportOptions.DEFAULT);
                Transport shooterClient = listener.connect();
                Transport targetClient = listener.connect()) {
            long shooterClientConnection = HandshakeTestSupport.connected(shooterClient);
            long targetClientConnection = HandshakeTestSupport.connected(targetClient);
            ServerLoop server = new ServerLoop(state, listener, 8);
            server.update(0.001);
            HandshakeTestSupport.respond(shooterClient, shooterClientConnection, HandshakeTestSupport.challenge(shooterClient));
            HandshakeTestSupport.respond(targetClient, targetClientConnection, HandshakeTestSupport.challenge(targetClient));
            server.update(0.001);

            PlayerAssignmentPacket shooterAssignment = HandshakeTestSupport.assignment(shooterClient);
            PlayerAssignmentPacket targetAssignment = HandshakeTestSupport.assignment(targetClient);
            assertNotEquals(shooterAssignment.playerId(), targetAssignment.playerId());
            assertNotEquals(shooterAssignment.spacecraftId(), targetAssignment.spacecraftId());
            GameState.Player shooterPlayer = playerForSpacecraft(state, shooterAssignment.spacecraftId());
            GameState.Player targetPlayer = playerForSpacecraft(state, targetAssignment.spacecraftId());
            var shooter = shooterPlayer.spacecraft();
            var target = targetPlayer.spacecraft();
            shooter.physicalBody.setPosition(0, 0);
            shooter.physicalBody.setHeading(new Angle2D(0));
            shooter.physicalBody.setVelocity(0, 0);
            shooter.physicalBody.setAngularVelocity(0);
            target.physicalBody.setPosition(10, 0);
            target.physicalBody.setHeading(new Angle2D(0));
            target.physicalBody.setVelocity(0, 0);
            target.physicalBody.setAngularVelocity(0);
            double targetIntegrity = target.physicalBody.getStructuralIntegrity().integrity();
            Vec2 shooterVelocity = shooter.physicalBody.getVelocity();

            assertTrue(shooterClient.send(shooterClientConnection, PacketSerializer.serialize(new FireProjectilePacket(shooterAssignment.spacecraftId(), 1))));
            server.update(0.005);

            assertTrue(shooter.physicalBody.getVelocity().x < shooterVelocity.x - 10, "The accepted server shot must apply physical recoil to its assigned shooter");
            assertEquals(1, state.projectileCount(), "The server must register the shot while it is in flight");
            Projectile projectile = state.projectiles.iterator().next();
            assertTrue(containsBody(state, projectile.getPhysicalBody()), "The active projectile must remain registered in the physical world");

            int impactTicks = 0;
            while (!target.isWreck() && impactTicks < 12) {
                server.update(0.005);
                impactTicks++;
            }
            assertTrue(target.physicalBody.getStructuralIntegrity().integrity() < targetIntegrity, "Projectile impact did not reduce target integrity from " + targetIntegrity + " to " + target.physicalBody.getStructuralIntegrity().integrity() + " by age " + projectile.getAgeSeconds());
            assertTrue(target.isWreck(), "A production projectile impact must destroy the registered target spacecraft");
            int projectilesBeforeWreckRequests = state.projectileCount();

            assertTrue(targetClient.send(targetClientConnection, PacketSerializer.serialize(new FireProjectilePacket(targetAssignment.spacecraftId(), 1))));
            assertTrue(targetClient.send(targetClientConnection, PacketSerializer.serialize(new SpaceShipIntentPacket(new SpaceShipIntent(1, 0), 1, targetAssignment.spacecraftId()))));
            server.update(0.005);

            assertEquals(projectilesBeforeWreckRequests, state.projectileCount(), "A wrecked assigned ship must not create another projectile");
            assertEquals(0, target.getThrust().x, 0, "A wreck must have no prepared X thrust");
            assertEquals(0, target.getThrust().y, 0, "A wreck must have no prepared Y thrust");

            assertTrue(targetClient.send(targetClientConnection, PacketSerializer.serialize(new RespawnRequestPacket(targetAssignment.spacecraftId()))));
            server.update(0.005);
            PlayerAssignmentPacket replacement = HandshakeTestSupport.assignment(targetClient);
            assertEquals(targetAssignment.playerId(), replacement.playerId());
            assertNotEquals(targetAssignment.spacecraftId(), replacement.spacecraftId());
            assertEquals(replacement.spacecraftId(), targetPlayer.spacecraft().getID());
            assertFalse(targetPlayer.spacecraft().isWreck());
        }
    }

    private static GameState.Player playerForSpacecraft(GameState state, long spacecraftId) {
        for (GameState.Player player : state.players) {
            if (player.spacecraft().getID() == spacecraftId) {
                return player;
            }
        }
        throw new AssertionError("Missing player for spacecraft " + spacecraftId);
    }
}
