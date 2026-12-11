package com.angellight.spacegame.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Color;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.angellight.engine.geometry.Bounds;
import com.angellight.engine.input.KeyboardKey;
import com.angellight.engine.input.KeyboardState;
import com.angellight.engine.input.MouseButton;
import com.angellight.engine.input.MouseInput;
import com.angellight.engine.render.transform.WorldScale;
import com.angellight.spacegame.network.HandshakeChallengePacket;
import com.angellight.spacegame.network.HandshakeTestSupport;
import com.angellight.spacegame.server.LocalSaves;
import com.angellight.spacegame.network.Packet;
import com.angellight.spacegame.network.PacketSerializer;
import com.angellight.spacegame.network.PlayerAssignmentPacket;
import com.angellight.spacegame.network.RespawnRequestPacket;
import com.angellight.spacegame.network.SpaceShipIntentPacket;
import com.angellight.spacegame.network.WorldSnapshotPacket;
import com.angellight.spacegame.server.ServerLoop;
import com.angellight.spacegame.GameInitializer;
import com.angellight.spacegame.client.camera.Camera;
import com.angellight.spacegame.client.inspection.InspectionPanel;
import com.angellight.spacegame.network.transport.InProcessTransport;
import com.angellight.spacegame.network.transport.Transport;
import com.angellight.spacegame.network.transport.TransportEvent;
import com.angellight.spacegame.network.transport.TransportOptions;
import com.angellight.spacegame.client.render.BodyRenderable;
import com.angellight.spacegame.client.render.RenderableRegistry;
import com.angellight.spacegame.client.render.ShipRenderable;
import com.angellight.spacegame.serialization.SaveStorage;
import com.angellight.spacegame.snapshot.CelestialSnapshot;
import com.angellight.spacegame.snapshot.EntityIdentity;
import com.angellight.spacegame.snapshot.EntitySnapshot;
import com.angellight.spacegame.snapshot.PhysicsSnapshot;
import com.angellight.spacegame.snapshot.ShipSnapshot;
import com.angellight.spacegame.snapshot.StructuralSnapshot;
import com.angellight.spacegame.client.input.PlayerControls;
import com.angellight.spacegame.snapshot.SnapshotContext;
import com.angellight.spacegame.snapshot.SnapshotVector;
import com.angellight.spacegame.client.ui.SaveLoadPanel;
import com.angellight.spacegame.client.ui.UIRegistry;
import com.angellight.spacegame.world.CelestialBody;
import com.angellight.spacegame.world.SimulationEnvironment;

class ClientLoopTest {
    private static final long SHIP = 50;
    private static final long BODY = 80;

    @Test
    void incompatibleOlderServerProtocolIsRejectedBeforeAssignmentWithVisibleReason() throws InterruptedException {
        try (InProcessTransport server = InProcessTransport.listen(TransportOptions.DEFAULT);
                Transport client = server.connect()) {
            long connection = connected(server);
            RenderableRegistry registry = new RenderableRegistry();
            ClientLoop loop = new ClientLoop(client, registry, new Camera(registry, new WorldScale(1)), new UIRegistry());
            send(server, connection, new HandshakeChallengePacket("a".repeat(64), HandshakeChallengePacket.PROTOCOL_VERSION - 1));

            step(loop);

            assertTrue(loop.getAssignment().isEmpty());
            assertTrue(loop.getLatestSnapshot().isEmpty());
            String status = loop.getConnectionStatus();
            assertTrue(status.toLowerCase(java.util.Locale.ROOT).contains("incompatible"), status);
            assertTrue(status.contains(Integer.toString(HandshakeChallengePacket.PROTOCOL_VERSION - 1)), status);
            boolean receivedResponse = false;
            TransportEvent event;
            while ((event = server.pollEvent()) != null) {
                if (event instanceof TransportEvent.Message message && message.connectionId() == connection) {
                    receivedResponse = true;
                }
            }
            assertFalse(receivedResponse, "An incompatible client must not answer the old server challenge");
        }
    }

    @Test
    void appliesOnlyTheNewestPublicationOnTheUpdateThreadAndReusesLiveVisuals() {
        try (InProcessTransport server = InProcessTransport.listen(TransportOptions.DEFAULT);
                Transport client = server.connect()) {
            long connection = connected(server);
            var registry = new RenderableRegistry();
            var camera = new Camera(registry, new WorldScale(1));
            Bounds followBounds = camera.getFollowBounds();
            var loop = new ClientLoop(client, registry, camera, new UIRegistry());

            SnapshotContext first = context(1);
            send(server, connection, new PlayerAssignmentPacket(70, SHIP));
            send(server, connection, new WorldSnapshotPacket(first, List.of(body(first, 8, 15, CelestialBody.Kind.PLANET), ship(first, 1e12, 0))));
            assertFalse(registry.iterator().hasNext());
            assertTrue(loop.getAssignment().isEmpty());
            assertTrue(loop.getLatestSnapshot().isEmpty());
            step(loop);

            var visuals = registry.iterator();
            BodyRenderable body = assertInstanceOf(BodyRenderable.class, visuals.next());
            ShipRenderable ship = assertInstanceOf(ShipRenderable.class, visuals.next());
            assertSame(ship, camera.getFollowTarget());
            assertSame(ship, registry.getFollowTarget());
            assertEquals(1e12, followBounds.getCenterXDouble());
            assertEquals(64, camera.getWorldScale().getPixelsPerWorldUnit());
            assertEquals(new PlayerAssignmentPacket(70, SHIP), loop.getAssignment().orElseThrow());

            SnapshotContext skipped = context(2);
            SnapshotContext recent = context(3);
            send(server, connection, new WorldSnapshotPacket(skipped, List.of()));
            send(server, connection, new WorldSnapshotPacket(recent, List.of(body(recent, 11, 25, CelestialBody.Kind.MOON), ship(recent, 1e12 + 0.25, Math.PI / 2))));
            send(server, connection, new WorldSnapshotPacket(first, List.of()));
            step(loop);

            visuals = registry.iterator();
            assertSame(body, visuals.next());
            assertSame(ship, visuals.next());
            assertFalse(visuals.hasNext());
            assertSame(followBounds, camera.getFollowBounds());
            assertEquals(1e12 + 0.25, followBounds.getCenterXDouble());
            assertEquals(1, ship.getHeadingSin(), 1e-12);
            assertEquals(25, body.getRadius());
            assertEquals(50, body.getRenderBounds().getWidth());
            assertEquals(Color.LIGHT_GRAY, body.getColor());
            assertEquals(11, body.getRenderBounds().getCenterXDouble());
            assertEquals(3, loop.getLatestSnapshot().orElseThrow().context().update());
            loop.diagnostics().updateRates(System.nanoTime() + 1_000_000_000L);
            var rates = loop.diagnostics().reading().rates();
            assertTrue(rates.decoded() > 0);
            assertEquals(rates.applied(), rates.decoded());
            assertEquals(rates.applied(), rates.coalesced());

            SnapshotContext fallback = context(4);
            send(server, connection, new WorldSnapshotPacket(fallback, List.of(ship(fallback, 25, 0))));
            String malformed = PacketSerializer.serialize(new WorldSnapshotPacket(context(5), List.of())).replace("Entities{", "Unknown{");
            assertTrue(server.send(connection, malformed));
            step(loop);
            assertEquals(4, loop.getLatestSnapshot().orElseThrow().context().update());
        }
    }

    @Test
    void followsWhenAssignmentArrivesAndRemovesDisappearedOrDisconnectedVisuals() {
        try (InProcessTransport server = InProcessTransport.listen(TransportOptions.DEFAULT);
                Transport client = server.connect()) {
            long connection = connected(server);
            var registry = new RenderableRegistry();
            var camera = new Camera(registry, new WorldScale(1));
            var loop = new ClientLoop(client, registry, camera, new UIRegistry());
            SnapshotContext first = context(1);
            send(server, connection, new WorldSnapshotPacket(first, List.of(ship(first, 1, 0))));
            step(loop);
            assertNull(camera.getFollowTarget());
            send(server, connection, new PlayerAssignmentPacket(70, SHIP));
            step(loop);
            assertSame(registry.iterator().next(), camera.getFollowTarget());

            camera.pan(2, 0);
            SnapshotContext next = context(2);
            send(server, connection, new WorldSnapshotPacket(next, List.of(ship(next, 10, 0))));
            step(loop);
            assertNull(camera.getFollowTarget());
            assertEquals(3, camera.getX());

            send(server, connection, new WorldSnapshotPacket(context(3), List.of()));
            step(loop);
            assertFalse(registry.iterator().hasNext());
            assertNull(registry.getFollowTarget());
            SnapshotContext returned = context(4);
            send(server, connection, new WorldSnapshotPacket(returned, List.of(ship(returned, 5, 0))));
            step(loop);
            assertSame(registry.iterator().next(), camera.getFollowTarget());
            assertTrue(server.disconnect(connection));
            step(loop);
            assertTrue(loop.getAssignment().isEmpty());
            assertTrue(loop.getLatestSnapshot().isEmpty());
            assertFalse(registry.iterator().hasNext());
            assertNull(camera.getFollowTarget());
            assertEquals(5, camera.getX());
            assertTrue(loop.getConnectionStatus().contains("Restart the client to reconnect"));
        }
    }

    @Test
    void integrityHudTracksAssignedShipAcrossDamageLoadRespawnAndDisappearance() {
        try (InProcessTransport server = InProcessTransport.listen(TransportOptions.DEFAULT);
                Transport client = server.connect()) {
            long connection = connected(server);
            RenderableRegistry registry = new RenderableRegistry();
            UIRegistry ui = new UIRegistry();
            ClientLoop loop = new ClientLoop(client, registry, new Camera(registry, new WorldScale(1)), ui);

            SnapshotContext initial = context(1);
            send(server, connection, new PlayerAssignmentPacket(70, SHIP));
            send(server, connection, new WorldSnapshotPacket(initial, List.of(body(initial, 8, 15, CelestialBody.Kind.PLANET), shipWithIntegrity(initial, SHIP, "Ship", 100, 0, -1))));
            step(loop);
            loop.getInspection().observe(BODY);
            assertEquals(BODY, loop.getInspection().getObservedId());
            assertEquals(new Color(105, 215, 140), integrityPixel(ui), "The HUD should show the assigned ship at full integrity while inspecting a body");

            SnapshotContext damaged = new SnapshotContext(2, 1, 1, "single-planet");
            send(server, connection, new WorldSnapshotPacket(damaged, List.of(body(damaged, 8, 15, CelestialBody.Kind.PLANET), shipWithIntegrity(damaged, SHIP, "Ship", 70, 30, 1))));
            step(loop);
            assertEquals(BODY, loop.getInspection().getObservedId(), "Updating the integrity HUD must not replace the inspection selection");
            assertEquals(new Color(255, 105, 85), integrityPixel(ui), "A recent integrity loss should be visibly highlighted");

            SnapshotContext recoveredView = new SnapshotContext(3, 7, 1, "single-planet");
            send(server, connection, new WorldSnapshotPacket(recoveredView, List.of(body(recoveredView, 8, 15, CelestialBody.Kind.PLANET), shipWithIntegrity(recoveredView, SHIP, "Ship", 70, 30, 1))));
            step(loop);
            assertEquals(new Color(105, 215, 140), integrityPixel(ui), "The transient hit highlight should expire while the integrity reading remains");

            SnapshotContext loaded = context(1);
            send(server, connection, new PlayerAssignmentPacket(70, SHIP));
            send(server, connection, new WorldSnapshotPacket(loaded, List.of(body(loaded, 8, 15, CelestialBody.Kind.PLANET), shipWithIntegrity(loaded, SHIP, "Ship", 100, 0, -1))));
            step(loop);
            assertEquals(new Color(105, 215, 140), integrityPixel(ui), "A same-ID load should bind the HUD to the newly published ship state");

            long replacementId = SHIP + 1;
            SnapshotContext respawned = context(1);
            send(server, connection, new PlayerAssignmentPacket(70, replacementId));
            send(server, connection, new WorldSnapshotPacket(respawned, List.of(shipWithIntegrity(respawned, replacementId, "Replacement", 50, 0, -1))));
            step(loop);
            assertEquals(new Color(255, 190, 75), integrityPixel(ui), "Respawn should switch the display to the replacement ship's integrity");
            assertEquals(replacementId, loop.getInspection().getObservedId());

            SnapshotContext missingShip = context(2);
            send(server, connection, new WorldSnapshotPacket(missingShip, List.of(body(missingShip, 8, 15, CelestialBody.Kind.PLANET))));
            step(loop);
            assertEquals(new Color(13, 17, 25), integrityPixel(ui), "A publication without the assigned ship should clear the previous bar");
        }
    }

    @Test
    void receivesARealServerAssignmentAndPublication() {
        try (InProcessTransport server = InProcessTransport.listen(TransportOptions.DEFAULT);
                Transport client = server.connect()) {
            var state = GameInitializer.createWorld(SimulationEnvironment.SINGLE_PLANET);
            var authoritative = new ServerLoop(state, server, 2);
            var registry = new RenderableRegistry();
            var camera = new Camera(registry, new WorldScale(1));
            var loop = new ClientLoop(client, registry, camera, new UIRegistry());
            HandshakeTestSupport.authenticate(authoritative, loop, 0.125);
            var player = state.getFirstPlayer();
            assertEquals(player.getID(), loop.getAssignment().orElseThrow().playerId());
            assertEquals(player.spacecraft().getID(), loop.getAssignment().orElseThrow().spacecraftId());
            assertEquals(2, loop.getLatestSnapshot().orElseThrow().entities().size());
            assertInstanceOf(com.angellight.spacegame.client.render.GeometryRenderable.class, camera.getFollowTarget());
            assertEquals(0.125, state.getSimulationSeconds());
            assertEquals(player.spacecraft().getID(), loop.getInspection().get().identity().id());
            assertTrue(loop.getInspection().get().inspectedOrbit().isPresent());
        }
    }

    @Test
    void secondaryGestureUsesSnapshotHeadingAndReleaseQueuesZeroIntent() {
        try (InProcessTransport server = InProcessTransport.listen(TransportOptions.DEFAULT);
                Transport client = server.connect()) {
            long connection = connected(server);
            var registry = new RenderableRegistry();
            var camera = new Camera(registry, new WorldScale(1));
            UIRegistry ui = new UIRegistry();
            var loop = new ClientLoop(client, registry, camera, ui);
            new InspectionPanel(ui, loop.getInspection());
            SnapshotContext context = context(1);
            send(server, connection, new PlayerAssignmentPacket(70, SHIP));
            send(server, connection, new WorldSnapshotPacket(context, List.of(ship(context, 10, Math.PI / 2))));
            step(loop);

            KeyboardState keyboard = new KeyboardState();
            loop.step(0.01, keyboard, new MouseInput(true, 10, 2, 30, 20, Set.of(MouseButton.PRIMARY), -1));
            loop.step(0.01, keyboard, new MouseInput(true, 10, 2, 500, 300, Set.of(MouseButton.PRIMARY)));
            assertNull(server.pollEvent());
            assertEquals(64, camera.getWorldScale().getPixelsPerWorldUnit());
            step(loop);

            loop.step(0.01, keyboard, new MouseInput(true, 10, 2, 400, 300, Set.of(MouseButton.SECONDARY)));
            MouseInput drag = new MouseInput(true, 11, 2, 500, 200, Set.of(MouseButton.SECONDARY), -1);
            loop.step(0.01, keyboard, drag);
            var intent = assertInstanceOf(SpaceShipIntentPacket.class, readPacket(server)).intent();
            assertEquals(Math.min(1, Math.hypot(100, 100) / PlayerControls.DEFAULT_THRUST_DISTANCE_PIXELS), intent.power(), 1e-12);
            assertEquals(Math.PI / 4, intent.desiredHeadingRadians(), 1e-12);
            assertTrue(camera.getWorldScale().getPixelsPerWorldUnit() > 64);
            loop.step(0.01, keyboard, drag);
            assertNull(server.pollEvent());
            step(loop);
            assertEquals(0, assertInstanceOf(SpaceShipIntentPacket.class, readPacket(server)).intent().power());
        }
    }

    @Test
    void respawnAboveSavePanelSendsOneRequestAndClearsAfterOperationalAssignment(@TempDir Path directory) {
        try (InProcessTransport server = InProcessTransport.listen(TransportOptions.DEFAULT); Transport client = server.connect()) {
            long connection = connected(server);
            var registry = new RenderableRegistry();
            var camera = new Camera(registry, new WorldScale(1));
            UIRegistry ui = new UIRegistry();
            var loop = new ClientLoop(client, registry, camera, ui);
            loop.getInspection().setDetailedForcesEnabled(true);
            new InspectionPanel(ui, loop.getInspection());
            ServerLoop localServer = new ServerLoop(GameInitializer.createWorld(SimulationEnvironment.EMPTY_SPACE), server, 1);
            SaveLoadPanel savePanel = new SaveLoadPanel(ui, new LocalSaves(localServer, loop, new SaveStorage(directory)));
            SnapshotContext context = context(1);
            var wreck = new EntitySnapshot(new EntityIdentity(SHIP, "Ship"), context, Map.of(PhysicsSnapshot.class, physics(0, 0), ShipSnapshot.class, new ShipSnapshot(SnapshotVector.ZERO, true)), List.of());
            send(server, connection, new PlayerAssignmentPacket(70, SHIP));
            send(server, connection, new WorldSnapshotPacket(context, List.of(wreck)));
            step(loop);
            var wreckTarget = camera.getFollowTarget();
            assertTrue(wreckTarget != null);
            var image = new java.awt.image.BufferedImage(800, 600, java.awt.image.BufferedImage.TYPE_INT_RGB);
            var drawing = image.createGraphics();
            try {
                ui.prepareFrame();
                ui.drawScreen(drawing, 800, 600);
            } finally { drawing.dispose(); }
            Color noticePixel = new Color(image.getRGB(435, 30));
            Color buttonPixel = new Color(image.getRGB(778, 100));
            assertTrue(noticePixel.getRed() > noticePixel.getGreen() * 2, "The destruction notice must be visible beside inspection controls");
            assertTrue(buttonPixel.getRed() > buttonPixel.getGreen() * 2, "The respawn button must be visible above the save panel");
            assertTrue(savePanel.hitScreen(688, 90), "The respawn click must overlap the save panel");
            double cameraXBeforePan = camera.getX();
            KeyboardState deadCameraInput = new KeyboardState();
            deadCameraInput.setDown(KeyboardKey.RIGHT, true);
            loop.step(0.1, deadCameraInput, new MouseInput(false, 0, 0, Set.of()));
            assertTrue(camera.getX() > cameraXBeforePan, "Camera panning must remain available while the assigned ship is wrecked");
            loop.step(0.01, new KeyboardState(), new MouseInput(true, 0, 0, 688, 90, Set.of(MouseButton.PRIMARY)));
            assertEquals(new RespawnRequestPacket(SHIP), assertInstanceOf(RespawnRequestPacket.class, readPacket(server)));
            loop.step(0.01, new KeyboardState(), new MouseInput(true, 0, 0, 688, 90, Set.of()));
            loop.step(0.01, new KeyboardState(), new MouseInput(true, 0, 0, 688, 90, Set.of(MouseButton.PRIMARY)));
            assertNull(server.pollEvent());

            SnapshotContext replacementContext = context(2);
            long replacementId = SHIP + 1;
            var retainedWreck = new EntitySnapshot(new EntityIdentity(SHIP, "Ship"), replacementContext, Map.of(PhysicsSnapshot.class, physics(0, 0), ShipSnapshot.class, new ShipSnapshot(SnapshotVector.ZERO, true)), List.of());
            var replacement = new EntitySnapshot(new EntityIdentity(replacementId, "Replacement"), replacementContext, Map.of(PhysicsSnapshot.class, physics(20, 0), ShipSnapshot.class, new ShipSnapshot(SnapshotVector.ZERO)), List.of());
            send(server, connection, new PlayerAssignmentPacket(70, replacementId));
            send(server, connection, new WorldSnapshotPacket(replacementContext, List.of(retainedWreck, replacement)));
            step(loop);

            assertEquals(replacementId, loop.getAssignment().orElseThrow().spacecraftId());
            assertNotSame(wreckTarget, camera.getFollowTarget(), "The camera must switch to the replacement spacecraft");
            assertTrue(registry.contains(camera.getFollowTarget()));
            assertTrue(loop.getLatestSnapshot().orElseThrow().entities().contains(retainedWreck), "The old wreck must remain published for inspection");
            int visualCount = 0;
            for (var ignored : registry) visualCount++;
            assertEquals(2, visualCount, "The replacement and inspectable wreck must both remain rendered");

            var clearedImage = new java.awt.image.BufferedImage(800, 600, java.awt.image.BufferedImage.TYPE_INT_RGB);
            var clearedDrawing = clearedImage.createGraphics();
            try {
                ui.prepareFrame();
                ui.drawScreen(clearedDrawing, 800, 600);
            } finally { clearedDrawing.dispose(); }
            Color clearedNoticePixel = new Color(clearedImage.getRGB(435, 30));
            Color clearedButtonPixel = new Color(clearedImage.getRGB(778, 100));
            assertFalse(clearedNoticePixel.getRed() > clearedNoticePixel.getGreen() * 2, "The destruction notice must hide after reassignment");
            assertFalse(clearedButtonPixel.getRed() > clearedButtonPixel.getGreen() * 2, "The respawn button must hide after reassignment");
        }
    }

    @Test
    void timeRequestIsSeparateFromTheAuthoritativeRate() throws InterruptedException {
        try (InProcessTransport server = InProcessTransport.listen(TransportOptions.DEFAULT);
                Transport client = server.connect();
                Transport second = server.connect()) {
            var state = GameInitializer.createWorld(SimulationEnvironment.EMPTY_SPACE);
            var authoritative = new ServerLoop(state, server, 2);
            var registry = new RenderableRegistry();
            var loop = new ClientLoop(client, registry, new Camera(registry, new WorldScale(1)), new UIRegistry());
            long secondConnection = HandshakeTestSupport.connected(second);
            double halfTick = 0.0625;
            authoritative.update(halfTick);
            step(loop);
            HandshakeTestSupport.respond(second, secondConnection, HandshakeTestSupport.challenge(second));
            authoritative.update(halfTick);
            step(loop);

            var keyboard = new KeyboardState();
            keyboard.setDown(KeyboardKey.OPEN_BRACKET, true);
            loop.step(0.125, keyboard, new MouseInput(false, 0, 0, Set.of()));
            assertEquals(2, loop.getRequestedAcceleration());
            assertEquals(1, loop.getLatestSnapshot().orElseThrow().context().timeAcceleration());
            authoritative.update(0.125);
            step(loop);
            assertEquals(1, loop.getInspection().get().context().timeAcceleration());
            assertEquals(0.25, state.getSimulationSeconds());

            second.close();
            authoritative.update(0.125);
            step(loop);
            assertEquals(2, loop.getLatestSnapshot().orElseThrow().context().timeAcceleration());
            assertEquals(0.5, state.getSimulationSeconds());
        }
    }

    private static SnapshotContext context(long update) {
        return new SnapshotContext(update, update / 240d, 1, "single-planet");
    }

    private static EntitySnapshot ship(SnapshotContext context, double x, double heading) {
        return new EntitySnapshot(new EntityIdentity(SHIP, "Ship"), context, Map.of(PhysicsSnapshot.class, physics(x, heading), ShipSnapshot.class, new ShipSnapshot(SnapshotVector.ZERO)), List.of());
    }

    private static EntitySnapshot shipWithIntegrity(SnapshotContext context, long identity, String name, double integrity, double recentDamage, double damageSeconds) {
        boolean failed = integrity == 0;
        StructuralSnapshot structure = new StructuralSnapshot(integrity, 100, 1, 1, 2, 2, 0, 10, 0, 0, 0, -1, "none", -1, recentDamage, recentDamage > 0 ? "projectile impact" : "none", recentDamage > 0 ? damageSeconds : -1, recentDamage > 0 ? 8 : -1, failed, false, failed ? "projectile impact" : "none", failed ? 8 : -1, failed ? context.simulationSeconds() : -1);
        return new EntitySnapshot(new EntityIdentity(identity, name), context, Map.of(PhysicsSnapshot.class, physics(0, 0), ShipSnapshot.class, new ShipSnapshot(SnapshotVector.ZERO, failed), StructuralSnapshot.class, structure), List.of());
    }

    private static Color integrityPixel(UIRegistry ui) {
        var image = new java.awt.image.BufferedImage(800, 600, java.awt.image.BufferedImage.TYPE_INT_RGB);
        var drawing = image.createGraphics();
        try {
            ui.prepareFrame();
            ui.drawScreen(drawing, 800, 600);
        } finally {
            drawing.dispose();
        }
        return new Color(image.getRGB(600, 297));
    }

    private static EntitySnapshot body(SnapshotContext context, double x, double radius, CelestialBody.Kind kind) {
        return new EntitySnapshot(new EntityIdentity(BODY, "Body"), context, Map.of(PhysicsSnapshot.class, physics(x, 0), CelestialSnapshot.class, new CelestialSnapshot(kind, radius)), List.of());
    }

    private static PhysicsSnapshot physics(double x, double heading) {
        SnapshotVector zero = SnapshotVector.ZERO;
        return new PhysicsSnapshot(1, 1, new SnapshotVector(x, 0), zero, zero, zero, zero, heading, 0, 0, 0, 0, 1, OptionalDouble.empty());
    }

    private static long connected(Transport server) {
        return assertInstanceOf(TransportEvent.Connected.class, server.pollEvent()).connectionId();
    }

    private static void send(Transport server, long connection, Packet<?> packet) {
        assertTrue(server.send(connection, PacketSerializer.serialize(packet)));
    }

    private static void step(ClientLoop loop) {
        loop.step(1d / 240, new KeyboardState(), new MouseInput(false, 0, 0, Set.of()));
    }

    private static Packet<?> readPacket(Transport transport) {
        return PacketSerializer.deserialize(assertInstanceOf(TransportEvent.Message.class, transport.pollEvent()).payload());
    }
}
