package com.angellight.spacegame.network;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import com.angellight.spacegame.combat.StarterProjectileLauncher;
import com.angellight.spacegame.GameInitializer;
import com.angellight.spacegame.GameState;
import com.angellight.spacegame.math.Angle2D;
import com.angellight.spacegame.physics.PhysicalBody;
import com.angellight.spacegame.network.transport.InProcessTransport;
import com.angellight.spacegame.network.transport.Transport;
import com.angellight.spacegame.network.transport.TransportOptions;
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
            for (int shot = 1; shot <= 9; shot++) {
                if (shot > 1) {
                    Thread.sleep(35);
                }
                assertTrue(client.send(peer, PacketSerializer.serialize(new FireProjectilePacket(assignment.spacecraftId(), shot))));
                server.update(updateSeconds);
                assertEquals(projectileAllocationStart + 2 * shot, state.identification.getCurrentCount(), "Each accepted projectile allocates its entity and body identities before its later collision lifecycle");
                for (int tick = 1; tick <= 60; tick++) server.update(updateSeconds);
                assertNull(server.getSimulationFault(), "Local authoritative server paused after shot " + shot);
            }

            assertEquals(projectileAllocationStart + 18, state.identification.getCurrentCount(), "All nine fire requests should allocate one round each");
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
}
