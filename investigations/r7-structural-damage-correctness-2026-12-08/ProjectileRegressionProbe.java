package com.angellight.spacegame.network;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

import com.angellight.spacegame.GameInitializer;
import com.angellight.spacegame.GameState;
import com.angellight.spacegame.combat.Projectile;
import com.angellight.spacegame.network.transport.InProcessTransport;
import com.angellight.spacegame.network.transport.Transport;
import com.angellight.spacegame.network.transport.TransportOptions;
import com.angellight.spacegame.physics.PhysicalBody;
import com.angellight.spacegame.world.SimulationEnvironment;

public final class ProjectileRegressionProbe {
    public static void main(String[] args) throws Exception {
        GameState state = GameInitializer.createWorld(SimulationEnvironment.SOLAR_SYSTEM);
        double dt = 1.0 / 240;
        try (InProcessTransport listener = InProcessTransport.listen(TransportOptions.DEFAULT); Transport client = listener.connect()) {
            long peer = HandshakeTestSupport.connected(client);
            ServerLoop server = new ServerLoop(state, listener, 10);
            server.update(dt / 2);
            HandshakeTestSupport.respond(client, peer, HandshakeTestSupport.challenge(client));
            server.update(dt / 2);
            PlayerAssignmentPacket assignment = HandshakeTestSupport.assignment(client);
            GameState.Player player = server.playerForConnection(peer).orElseThrow();
            Method place = ProjectileIntegrationTest.class.getDeclaredMethod("placeAtDeterministicStarterSurface", GameState.class, PhysicalBody.class);
            place.setAccessible(true);
            place.invoke(null, state, player.spacecraft().physicalBody);
            List<Projectile> fired = new ArrayList<>();
            int seen = 0;
            for (int shot = 1; shot <= 9; shot++) {
                if (shot > 1) {
                    Thread.sleep(35);
                }
                client.send(peer, PacketSerializer.serialize(new FireProjectilePacket(assignment.spacecraftId(), shot)));
                server.update(dt);
                for (Projectile projectile : state.projectiles) {
                    if (!fired.contains(projectile)) {
                        fired.add(projectile);
                    }
                }
                for (int tick = 1; tick <= 60; tick++) {
                    server.update(dt);
                }
                System.out.printf("shot=%d active=%d clock=%.8f%n", shot, state.projectileCount(), state.getSimulationSeconds());
            }
            for (Projectile projectile : fired) {
                var integrity = projectile.getPhysicalBody().getStructuralIntegrity();
                if (integrity.failed()) {
                    System.out.printf("lost bodyId=%d age=%.8f failure=%.8f source=%s%n", projectile.getPhysicalBody().getID(), projectile.getAgeSeconds(), integrity.failureSimulationSeconds(), integrity.failureSource());
                }
            }
        }
    }
}
