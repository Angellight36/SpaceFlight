package com.angellight.spacegame.network;

// TODO [DAMAGE-REWORK] Review this code when reworking damage and collision results.

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;

import com.angellight.engine.input.KeyboardState;
import com.angellight.engine.input.MouseButton;
import com.angellight.engine.input.MouseInput;
import com.angellight.engine.render.transform.WorldScale;
import com.angellight.spacegame.client.ClientLoop;
import com.angellight.spacegame.server.ServerLoop;
import com.angellight.spacegame.GameInitializer;
import com.angellight.spacegame.GameState;
import com.angellight.spacegame.client.camera.Camera;
import com.angellight.spacegame.client.inspection.InspectionPanel;
import com.angellight.spacegame.network.transport.InProcessTransport;
import com.angellight.spacegame.network.transport.TcpTransport;
import com.angellight.spacegame.network.transport.Transport;
import com.angellight.spacegame.network.transport.TransportEvent;
import com.angellight.spacegame.network.transport.TransportOptions;
import com.angellight.spacegame.client.render.RenderableRegistry;
import com.angellight.spacegame.client.ui.UIRegistry;
import com.angellight.spacegame.world.SimulationEnvironment;

class DiagnosticCaptureIntegrationTest {
    @Test
    void inspectionCheckboxesMatchEveryCategorySentToTheServer() throws Exception {
        try (InProcessTransport server = InProcessTransport.listen(TransportOptions.DEFAULT); Transport transport = server.connect(); RecordingScene scene = new RecordingScene(server, transport)) {
            scene.click(205, 202); // Select all in the compact panel.
            BufferedImage all = scene.paint();
            scene.click(205, 202); // Deselect all.
            BufferedImage none = scene.paint();
            scene.click(60, 286);
            assertNull(scene.client.recordingRequest());
            assertFalse(scene.client.isRecordingRequestPending());

            for (Checkbox checkbox : Checkbox.values()) {
                assertFalse(Arrays.equals(checkbox.mark(all), checkbox.mark(none)), "The check mark must be visible for " + checkbox);
                scene.click(checkbox.x, checkbox.y);
                assertCheckboxes(scene.paint(), all, none, checkbox.bit);
                scene.start(DiagnosticCapturePacket.startFollowing(checkbox.bit));
                assertCheckboxes(scene.paint(), all, none, checkbox.bit);
                scene.stop();
                scene.click(checkbox.x, checkbox.y);
                assertCheckboxes(scene.paint(), all, none, 0);
            }

            scene.click(205, 202);
            scene.click(210, 156); // Choose fixed-body mode.
            BufferedImage fixed = scene.paint();
            assertFalse(Arrays.equals(symbol(all, 30, 144), symbol(fixed, 30, 144)));
            assertFalse(Arrays.equals(symbol(all, 194, 144), symbol(fixed, 194, 144)));
            scene.click(210, 156); // Selecting the same radio leaves it selected.
            var inspection = scene.client.getInspection();
            long shipId = inspection.getObservedId();
            for (var entity : inspection.getEntities()) {
                if (entity.identity().id() != shipId) {
                    inspection.observe(entity.identity().id());
                    break;
                }
            }
            long observedId = inspection.getObservedId();
            assertNotEquals(shipId, observedId);
            scene.start(DiagnosticCapturePacket.startFixed(observedId, DiagnosticCapturePacket.ALL_CATEGORIES));
            BufferedImage before = scene.paint();
            inspection.observe(shipId);
            scene.click(60, 156);
            scene.click(205, 202);
            scene.click(60, 230);
            BufferedImage active = scene.paint();
            assertArrayEquals(symbol(fixed, 30, 144), symbol(active, 30, 144));
            assertArrayEquals(symbol(fixed, 194, 144), symbol(active, 194, 144));
            assertArrayEquals(before.getRGB(24, 170, 256, 18, null, 0, 256), active.getRGB(24, 170, 256, 18, null, 0, 256), "The fixed recording target must survive changes to the inspected body");
            assertCheckboxes(active, all, none, DiagnosticCapturePacket.ALL_CATEGORIES);
            scene.stop();
            assertCheckboxes(scene.paint(), all, none, DiagnosticCapturePacket.ALL_CATEGORIES);
            assertArrayEquals(symbol(fixed, 194, 144), symbol(scene.paint(), 194, 144));
        }
    }

    @Test
    void localCaptureCanStartBeforeRespawnAndFollowReplacementIdentity() throws Exception {
        GameState state = GameInitializer.createWorld(SimulationEnvironment.EMPTY_SPACE);
        Path captureDirectory = null;
        ServerLoop loop = null;
        try (InProcessTransport server = InProcessTransport.listen(TransportOptions.DEFAULT); Transport client = server.connect()) {
            long connection = HandshakeTestSupport.connected(client);
            loop = new ServerLoop(state, server, 1);
            HandshakeTestSupport.authenticate(loop, client, connection, 0.001);
            PlayerAssignmentPacket initial = HandshakeTestSupport.assignment(client);
            GameState.Player player = loop.playerForConnection(connection).orElseThrow();
            long initialBodyId = player.spacecraft().physicalBody.getID();
            player.spacecraft().becomeWreck();

            assertTrue(client.send(connection, PacketSerializer.serialize(DiagnosticCapturePacket.startFollowing(DiagnosticCapturePacket.KINEMATICS | DiagnosticCapturePacket.STRUCTURE))));
            loop.update(0.001);
            DiagnosticCaptureStatusPacket started = captureStatus(client);
            assertTrue(started.active());
            captureDirectory = Path.of(started.relativePath());

            assertTrue(client.send(connection, PacketSerializer.serialize(new RespawnRequestPacket(initial.spacecraftId()))));
            loop.update(0.001);
            PlayerAssignmentPacket replacementAssignment = HandshakeTestSupport.assignment(client);
            assertEquals(initial.playerId(), replacementAssignment.playerId());
            assertNotEquals(initial.spacecraftId(), replacementAssignment.spacecraftId());
            DiagnosticCaptureStatusPacket newShipStatus = captureStatus(client);
            assertTrue(newShipStatus.active());
            assertTrue(newShipStatus.message().contains("New ship"));
            assertEquals(replacementAssignment.spacecraftId(), player.spacecraft().getID());
            long replacementBodyId = player.spacecraft().physicalBody.getID();

            player.spacecraft().becomeWreck();
            loop.update(0.001);
            DiagnosticCaptureStatusPacket wreckStatus = captureStatus(client);
            assertTrue(wreckStatus.active());
            assertTrue(wreckStatus.message().contains("destroyed"));
            assertTrue(wreckStatus.message().contains("continues"));

            assertTrue(client.send(connection, PacketSerializer.serialize(new RespawnRequestPacket(replacementAssignment.spacecraftId()))));
            loop.update(0.001);
            PlayerAssignmentPacket finalAssignment = HandshakeTestSupport.assignment(client);
            assertNotEquals(replacementAssignment.spacecraftId(), finalAssignment.spacecraftId());
            DiagnosticCaptureStatusPacket nextShipStatus = captureStatus(client);
            assertTrue(nextShipStatus.active());
            assertTrue(nextShipStatus.message().contains("New ship"));
            long finalBodyId = player.spacecraft().physicalBody.getID();

            assertTrue(client.send(connection, PacketSerializer.serialize(DiagnosticCapturePacket.stop())));
            loop.update(0.001);
            DiagnosticCaptureStatusPacket stopped = captureStatus(client);
            assertFalse(stopped.active());
            assertEquals(started.relativePath(), stopped.relativePath());

            assertIdentityTransition(captureDirectory.resolve("events.csv"), initialBodyId, replacementBodyId);
            assertIdentityTransition(captureDirectory.resolve("events.csv"), replacementBodyId, finalBodyId);
            assertShipDestroyed(captureDirectory.resolve("events.csv"), replacementBodyId);
            assertBodySample(captureDirectory.resolve("kinematics.csv"), initialBodyId);
            assertBodySample(captureDirectory.resolve("kinematics.csv"), replacementBodyId);
            assertBodySample(captureDirectory.resolve("kinematics.csv"), finalBodyId);
            assertTrue(Files.readAllLines(captureDirectory.resolve("structure.csv")).size() > 1);
        } finally {
            if (loop != null) loop.stopDiagnosticRecording();
            if (captureDirectory != null) deleteTree(captureDirectory);
        }
    }

    @Test
    void fixedBodyCaptureRemainsOnTheSelectedWreckAfterRespawn() throws Exception {
        GameState state = GameInitializer.createWorld(SimulationEnvironment.EMPTY_SPACE);
        Path captureDirectory = null;
        ServerLoop loop = null;
        try (InProcessTransport server = InProcessTransport.listen(TransportOptions.DEFAULT); Transport client = server.connect()) {
            long connection = HandshakeTestSupport.connected(client);
            loop = new ServerLoop(state, server, 1);
            HandshakeTestSupport.authenticate(loop, client, connection, 0.001);
            PlayerAssignmentPacket initial = HandshakeTestSupport.assignment(client);
            GameState.Player player = loop.playerForConnection(connection).orElseThrow();
            long selectedBodyId = initial.spacecraftId();
            long selectedPhysicalBodyId = player.spacecraft().physicalBody.getID();
            assertNotEquals(selectedBodyId, selectedPhysicalBodyId);
            player.spacecraft().becomeWreck();

            assertTrue(client.send(connection, PacketSerializer.serialize(DiagnosticCapturePacket.startFixed(selectedBodyId, DiagnosticCapturePacket.KINEMATICS))));
            loop.update(0.001);
            DiagnosticCaptureStatusPacket started = captureStatus(client);
            assertTrue(started.active());
            captureDirectory = Path.of(started.relativePath());

            assertTrue(client.send(connection, PacketSerializer.serialize(new RespawnRequestPacket(initial.spacecraftId()))));
            loop.update(0.001);
            PlayerAssignmentPacket replacement = HandshakeTestSupport.assignment(client);
            assertNotEquals(initial.spacecraftId(), replacement.spacecraftId());
            long replacementBodyId = player.spacecraft().physicalBody.getID();

            assertTrue(client.send(connection, PacketSerializer.serialize(DiagnosticCapturePacket.stop())));
            loop.update(0.001);
            assertFalse(captureStatus(client).active());

            assertBodySample(captureDirectory.resolve("kinematics.csv"), selectedPhysicalBodyId);
            assertNoBodySample(captureDirectory.resolve("kinematics.csv"), replacement.spacecraftId(), replacementBodyId);
            assertNoIdentityTransition(captureDirectory.resolve("events.csv"));
        } finally {
            if (loop != null) loop.stopDiagnosticRecording();
            if (captureDirectory != null) deleteTree(captureDirectory);
        }
    }

    @Test
    void tcpClientCanAuthenticateButCannotStartLocalRecording() throws Exception {
        GameState state = GameInitializer.createWorld(SimulationEnvironment.EMPTY_SPACE);
        InetSocketAddress address = new InetSocketAddress(InetAddress.getLoopbackAddress(), 0);
        try (TcpTransport listener = TcpTransport.listen(address, TransportOptions.DEFAULT); Transport client = TcpTransport.connect(listener.localAddress(), TransportOptions.DEFAULT)) {
            long connection = HandshakeTestSupport.connected(client);
            ServerLoop loop = new ServerLoop(state, listener, 1);
            authenticateTcp(loop, client, connection);
            assertTrue(client.send(connection, PacketSerializer.serialize(DiagnosticCapturePacket.startFollowing(DiagnosticCapturePacket.KINEMATICS))));
            DiagnosticCaptureStatusPacket status = captureStatus(loop, client);
            assertFalse(status.active());
            assertEquals("Recording is available only in the local desktop development environment.", status.message());
            assertTrue(status.relativePath().isEmpty());
        }
    }

    private static void assertCheckboxes(BufferedImage frame, BufferedImage all, BufferedImage none, int mask) {
        for (Checkbox checkbox : Checkbox.values()) {
            BufferedImage expected = (mask & checkbox.bit) == 0 ? none : all;
            assertArrayEquals(checkbox.mark(expected), checkbox.mark(frame), "Visible state for " + checkbox);
        }
    }

    private static int[] symbol(BufferedImage image, int x, int rowTop) {
        int[] pixels = image.getRGB(x, rowTop, 12, 24, null, 0, 12);
        for (int i = 0; i < pixels.length; i++) {
            pixels[i] = (pixels[i] & 0xff) > 127 ? 1 : 0;
        }
        return pixels;
    }

    private enum Checkbox {
        KINEMATICS(30, 230, DiagnosticCapturePacket.KINEMATICS, "kinematics.csv"),
        FORCES(161, 230, DiagnosticCapturePacket.FORCES, "forces.csv"),
        CONTACTS(30, 258, DiagnosticCapturePacket.CONTACTS, "contacts.csv"),
        STRUCTURE(161, 258, DiagnosticCapturePacket.STRUCTURE, "structure.csv");

        private final int x;
        private final int y;
        private final int bit;
        private final String file;

        Checkbox(int x, int y, int bit, String file) {
            this.x = x;
            this.y = y;
            this.bit = bit;
            this.file = file;
        }

        private int[] mark(BufferedImage image) { return symbol(image, x, y - 12); }
    }

    private static final class RecordingScene implements AutoCloseable {
        private final ServerLoop server;
        private final UIRegistry ui = new UIRegistry();
        private final ClientLoop client;
        private final List<Path> outputs = new ArrayList<>();

        private RecordingScene(InProcessTransport listener, Transport connection) {
            server = new ServerLoop(GameInitializer.createWorld(SimulationEnvironment.SINGLE_PLANET), listener, 1);
            RenderableRegistry renderables = new RenderableRegistry();
            client = new ClientLoop(connection, renderables, new Camera(renderables, new WorldScale(1)), ui);
            new InspectionPanel(ui, client.getInspection(), client);
            for (int i = 0; i < 16 && client.getLatestSnapshot().isEmpty(); i++) exchange();
            assertTrue(client.getLatestSnapshot().isPresent());
            paint();
        }

        private void click(int x, int y) {
            client.step(1d / 240, new KeyboardState(), new MouseInput(true, 0, 0, x, y, Set.of(MouseButton.PRIMARY)));
            client.step(1d / 240, new KeyboardState(), new MouseInput(true, 0, 0, x, y, Set.of()));
            paint();
        }

        private void exchange() {
            server.update(1d / 240);
            client.step(1d / 240, new KeyboardState(), new MouseInput(false, 0, 0, Set.of()));
        }

        private BufferedImage paint() {
            BufferedImage image = new BufferedImage(800, 600, BufferedImage.TYPE_INT_RGB);
            Graphics2D graphics = image.createGraphics();
            try {
                ui.prepareFrame();
                ui.drawScreen(graphics, image.getWidth(), image.getHeight());
            } finally {
                graphics.dispose();
            }
            return image;
        }

        private void start(DiagnosticCapturePacket expected) throws IOException {
            click(60, 286);
            assertTrue(client.isRecordingRequestPending());
            assertFalse(client.isRecording());
            assertEquals(expected, client.recordingRequest());
            exchange();
            assertTrue(client.isRecording(), client.recordingStatus());
            assertEquals(expected, client.recordingRequest());
            String status = client.recordingStatus();
            int pathStart = status.indexOf(" build/investigations/diagnostic-recordings/");
            assertTrue(pathStart >= 0, status);
            Path path = Path.of(status.substring(pathStart + 1));
            outputs.add(path);
            String metadata = Files.readString(path.resolve("metadata.json"));
            assertTrue(metadata.contains("\"category_mask\": " + expected.categoryMask() + "\n"), metadata);
            assertTrue(metadata.contains("\"target\": \"" + expected.target() + "\""), metadata);
            assertTrue(metadata.contains("\"target_entity_id\": " + expected.targetEntityId() + ","), metadata);
            for (Checkbox checkbox : Checkbox.values()) {
                assertEquals((expected.categoryMask() & checkbox.bit) != 0, Files.exists(path.resolve(checkbox.file)), checkbox.file);
            }
        }

        private void stop() {
            click(60, 286);
            exchange();
            assertFalse(client.isRecording(), client.recordingStatus());
            assertNull(client.recordingRequest());
            paint();
        }

        @Override public void close() throws IOException {
            server.stopDiagnosticRecording();
            for (Path output : outputs) deleteTree(output);
        }
    }

    private static DiagnosticCaptureStatusPacket captureStatus(Transport client) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
        while (System.nanoTime() < deadline) {
            TransportEvent event = client.pollEvent(50, TimeUnit.MILLISECONDS);
            if (event instanceof TransportEvent.Message message) {
                Packet<?> packet = PacketSerializer.deserialize(message.payload());
                if (packet instanceof DiagnosticCaptureStatusPacket status) return status;
            }
        }
        throw new AssertionError("Missing diagnostic capture status");
    }

    private static DiagnosticCaptureStatusPacket captureStatus(ServerLoop server, Transport client) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
        while (System.nanoTime() < deadline) {
            server.update(0.001);
            TransportEvent event = client.pollEvent(20, TimeUnit.MILLISECONDS);
            if (event instanceof TransportEvent.Message message && PacketSerializer.deserialize(message.payload()) instanceof DiagnosticCaptureStatusPacket status) return status;
        }
        throw new AssertionError("Missing diagnostic capture status");
    }

    private static void authenticateTcp(ServerLoop server, Transport client, long connection) throws InterruptedException {
        HandshakeChallengePacket challenge = null;
        long challengeDeadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
        while (challenge == null && System.nanoTime() < challengeDeadline) {
            server.update(0.001);
            TransportEvent event = client.pollEvent(20, TimeUnit.MILLISECONDS);
            if (event instanceof TransportEvent.Message message) {
                Packet<?> packet = PacketSerializer.deserialize(message.payload());
                if (packet instanceof HandshakeChallengePacket received) challenge = received;
            }
        }
        if (challenge == null) throw new AssertionError("Missing TCP handshake challenge");
        HandshakeTestSupport.respond(client, connection, challenge);
        long assignmentDeadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
        while (System.nanoTime() < assignmentDeadline) {
            server.update(0.001);
            TransportEvent event = client.pollEvent(20, TimeUnit.MILLISECONDS);
            if (event instanceof TransportEvent.Message message && PacketSerializer.deserialize(message.payload()) instanceof PlayerAssignmentPacket) return;
        }
        throw new AssertionError("Missing TCP player assignment");
    }

    private static void assertIdentityTransition(Path events, long oldBodyId, long newBodyId) throws IOException {
        boolean found = false;
        for (String row : Files.readAllLines(events)) {
            String[] fields = row.split(",", -1);
            if (fields.length > 7 && fields[4].equals("IDENTITY_TRANSITION")) {
                found |= fields[6].equals(Long.toString(oldBodyId)) && fields[7].equals(Long.toString(newBodyId));
            }
        }
        assertTrue(found, "Follow mode should record the expected identity transition");
    }

    private static void assertShipDestroyed(Path events, long bodyId) throws IOException {
        boolean found = false;
        for (String row : Files.readAllLines(events)) {
            String[] fields = row.split(",", -1);
            if (fields.length > 7 && fields[4].equals("SHIP_DESTROYED") && fields[6].equals(Long.toString(bodyId)) && fields[7].equals(Long.toString(bodyId))) found = true;
        }
        assertTrue(found, "A wreck event should be recorded without stopping the capture");
    }

    private static void assertBodySample(Path kinematics, long bodyId) throws IOException {
        boolean found = false;
        for (String row : Files.readAllLines(kinematics)) {
            String[] fields = row.split(",", -1);
            if (fields.length > 4 && fields[4].equals(Long.toString(bodyId))) {
                found = true;
            }
        }
        assertTrue(found, "Per-update samples should include body " + bodyId);
    }

    private static void assertNoBodySample(Path kinematics, long spacecraftId, long physicalBodyId) throws IOException {
        for (String row : Files.readAllLines(kinematics)) {
            String[] fields = row.split(",", -1);
            if (fields.length > 4) {
                assertNotEquals(Long.toString(spacecraftId), fields[4]);
                assertNotEquals(Long.toString(physicalBodyId), fields[4]);
            }
        }
    }

    private static void assertNoIdentityTransition(Path events) throws IOException {
        for (String row : Files.readAllLines(events)) {
            String[] fields = row.split(",", -1);
            assertTrue(fields.length <= 4 || !fields[4].equals("IDENTITY_TRANSITION"));
        }
    }

    private static void deleteTree(Path root) throws IOException {
        if (!Files.exists(root)) return;
        Files.walkFileTree(root, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) throws IOException {
                Files.delete(file);
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult postVisitDirectory(Path directory, IOException failure) throws IOException {
                if (failure != null) throw failure;
                Files.delete(directory);
                return FileVisitResult.CONTINUE;
            }
        });
    }
}
