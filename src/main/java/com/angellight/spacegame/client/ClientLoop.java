package com.angellight.spacegame.client;

// TODO [DAMAGE-REWORK] Review this code when reworking damage and collision results.

import java.awt.Color;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;

import com.angellight.engine.SimulationLoop;
import com.angellight.engine.input.KeyboardKey;
import com.angellight.engine.input.KeyboardState;
import com.angellight.engine.input.MouseInput;
import com.angellight.engine.render.Renderable;
import com.angellight.engine.render.transform.WorldScale;
import com.angellight.spacegame.network.DiagnosticCapturePacket;
import com.angellight.spacegame.network.DiagnosticCaptureStatusPacket;
import com.angellight.spacegame.network.FireProjectilePacket;
import com.angellight.spacegame.network.HandshakeChallengePacket;
import com.angellight.spacegame.network.HandshakeResponsePacket;
import com.angellight.spacegame.network.Packet;
import com.angellight.spacegame.network.PacketSerializer;
import com.angellight.spacegame.network.PlayerAssignmentPacket;
import com.angellight.spacegame.network.PongPacket;
import com.angellight.spacegame.network.RespawnRequestPacket;
import com.angellight.spacegame.network.SpaceShipIntentPacket;
import com.angellight.spacegame.network.TimeAccelerationPacket;
import com.angellight.spacegame.network.WorldSnapshotPacket;
import com.angellight.spacegame.client.camera.Camera;
import com.angellight.spacegame.client.camera.CameraControls;
import com.angellight.spacegame.client.inspection.EntityInspection;
import com.angellight.spacegame.client.inspection.DiagnosticRecordingControl;
import com.angellight.spacegame.client.inspection.InspectionObservation;
import com.angellight.spacegame.math.Angle2D;
import com.angellight.spacegame.math.Vec2;
import com.angellight.spacegame.network.transport.Transport;
import com.angellight.spacegame.network.transport.TransportEvent;
import com.angellight.spacegame.client.render.ContactOverlay;
import com.angellight.spacegame.client.render.RenderableRegistry;
import com.angellight.spacegame.client.render.GridControls;
import com.angellight.spacegame.client.render.OrbitControls;
import com.angellight.spacegame.client.render.OrbitOverlay;
import com.angellight.spacegame.client.render.PhysicsHud;
import com.angellight.spacegame.client.render.SnapshotPresentation;
import com.angellight.spacegame.client.render.WorldGrid;
import com.angellight.spacegame.client.input.PlayerControls;
import com.angellight.spacegame.client.input.WeaponControls;
import com.angellight.spacegame.ship.SpaceShipIntent;
import com.angellight.spacegame.ship.SpaceShipView;
import com.angellight.spacegame.snapshot.EntityIdentity;
import com.angellight.spacegame.snapshot.EntitySnapshot;
import com.angellight.spacegame.snapshot.PhysicsSnapshot;
import com.angellight.spacegame.snapshot.ShipSnapshot;
import com.angellight.spacegame.client.ui.UIRegistry;
import com.angellight.spacegame.client.ui.ActionButton;
import com.angellight.spacegame.client.ui.SpacecraftDestroyedOverlay;
import com.angellight.spacegame.world.SimulationEnvironment;

/** Receives one server's publications and reconciles its visuals on the desktop update thread. */
public final class ClientLoop implements SimulationLoop, DiagnosticRecordingControl {
    private static final System.Logger LOGGER = System.getLogger(ClientLoop.class.getName());
    private static final EntityIdentity NO_SHIP = new EntityIdentity(-1, "");
    private final Transport transport;
    private final RenderableRegistry renderables;
    private final Camera camera;
    private final SnapshotPresentation presentation;
    private final UIRegistry uiElements;
    private final EntityInspection inspection;
    private final PlayerControls controls;
    private final WeaponControls weaponControls = new WeaponControls();
    private final CameraControls cameraControls;
    private final GridControls gridControls;
    private final OrbitControls orbitControls;
    private final ContactOverlay contactOverlay;
    private final NetworkDiagnostics networkDiagnostics;
    private final SpacecraftDestroyedOverlay destroyedNotice;
    private final ActionButton respawnButton;
    private final ClientStatus status = new ClientStatus();
    private boolean awaitingAssignedShip;
    private boolean contactsKeyWasDown;
    private boolean networkKeyWasDown;
    private boolean respondedToChallenge;
    private String protocolCompatibilityFailure;
    private Long connectionId;
    private PlayerAssignmentPacket assignment;
    private WorldSnapshotPacket latest;
    private Renderable assignedVisual;
    private Long respawnRequestSpacecraftId;
    private SpaceShipIntent queuedIntent = SpaceShipIntent.NONE;
    private SpaceShipIntent sampledIntent = SpaceShipIntent.NONE;
    private long sampledIntentNanos;
    private long fireSequence;
    private float requestedAcceleration = 1;
    private float queuedAcceleration = 1;
    private CompletableFuture<Void> localLoad;
    private boolean diagnosticRecordingActive;
    private boolean diagnosticRecordingPending;
    private DiagnosticCapturePacket diagnosticRecordingRequest;
    private String diagnosticRecordingStatus = "Recording is local-development only.";

    /**
     * Uses the same registry and camera as the client frame. The caller owns the transport.
     *
     * @param transport connected or listening endpoint used for asynchronous packet exchange
     * @param renderables client render registry for the published entity visuals
     * @param camera client camera receiving visual tracking and orientation updates
     * @param uiElements client UI registry used for input routing and screen overlays
     */
    public ClientLoop(Transport transport, RenderableRegistry renderables, Camera camera, UIRegistry uiElements) {
        this.transport = Objects.requireNonNull(transport, "transport");
        this.renderables = Objects.requireNonNull(renderables, "renderables");
        this.camera = Objects.requireNonNull(camera, "camera");
        controls = new PlayerControls(camera);
        presentation = new SnapshotPresentation(renderables);
        this.uiElements = Objects.requireNonNull(uiElements, "uiElements");
        inspection = new EntityInspection(this::getEntitySnapshots, NO_SHIP);
        InspectionObservation observation = new InspectionObservation(inspection);
        WorldGrid grid = new WorldGrid();
        OrbitOverlay orbit = new OrbitOverlay(observation);
        contactOverlay = new ContactOverlay(observation);
        networkDiagnostics = new NetworkDiagnostics(transport);
        uiElements.register(observation);
        uiElements.register(grid);
        uiElements.register(orbit);
        uiElements.register(contactOverlay);
        uiElements.register(new PhysicsHud(observation, this::getRequestedAcceleration, this::assignedShip));
        uiElements.register(networkDiagnostics);
        uiElements.register(status);
        uiElements.register(controls);
        destroyedNotice = new SpacecraftDestroyedOverlay();
        uiElements.registerScreenOverlay(destroyedNotice);
        respawnButton = new ActionButton(0, 72, 200, 42, true, "Respawn", this::requestRespawn) {
            @Override
            public void drawScreen(java.awt.Graphics2D graphics, int width, int height) {
                setPosition(Math.max(12, width - 212), 72);
                super.drawScreen(graphics, width, height);
            }
        };
        respawnButton.setVisible(false);
        respawnButton.setColors(new Color(165, 38, 38), new Color(112, 20, 20));
        uiElements.registerScreenOverlay(respawnButton);
        cameraControls = new CameraControls(camera);
        uiElements.register(cameraControls);
        gridControls = new GridControls(grid);
        orbitControls = new OrbitControls(orbit);
    }

    /** Processes queued packets and applies only the newest complete publication seen this tick. */
    @Override
    public void step(double secondsPerStep, KeyboardState keyboard, MouseInput mouse) {
        if (localLoad != null && localLoad.isDone()) {
            localLoad = null;
        }
        PlayerAssignmentPacket previous = assignment;
        EntitySnapshot previousShip = assignedShip();
        boolean worldReplaced = receivePublications();
        if (respawnRequestSpacecraftId != null && (assignment == null || assignment.spacecraftId() != respawnRequestSpacecraftId.longValue())) {
            respawnRequestSpacecraftId = null;
        }
        followAssignedSpacecraft();

        EntitySnapshot ship = assignedShip();
        if (worldReplaced || !Objects.equals(previous, assignment) || (previousShip == null) != (ship == null)) {
            uiElements.cancelPointerInteractions(mouse);
            inspection.resetSelection(ship == null ? NO_SHIP : ship.identity());
        }
        boolean wreck = ship != null && ship.component(ShipSnapshot.class).map(ShipSnapshot::wreck).orElse(false);
        if (wreck && (previousShip == null || !previousShip.component(ShipSnapshot.class).map(ShipSnapshot::wreck).orElse(false))) {
            uiElements.cancelPointerInteractions(mouse);
        }
        respawnButton.setVisible(wreck);
        destroyedNotice.setVisible(wreck);
        respawnButton.setCaption(respawnRequestSpacecraftId == null ? "Respawn" : "Respawning...");
        if (respawnRequestSpacecraftId != null) {
            respawnButton.setColors(new Color(80, 80, 80), new Color(55, 55, 55));
        } else {
            respawnButton.setColors(new Color(165, 38, 38), new Color(112, 20, 20));
        }

        orbitControls.update(keyboard);
        gridControls.update(keyboard);
        boolean contactsKeyDown = keyboard.isDown(KeyboardKey.C);
        if (contactsKeyDown && !contactsKeyWasDown) {
            contactOverlay.toggle();
        }
        contactsKeyWasDown = contactsKeyDown;
        boolean networkKeyDown = keyboard.isDown(KeyboardKey.F3);
        if (networkKeyDown && !networkKeyWasDown) {
            networkDiagnostics.toggle();
        }
        networkKeyWasDown = networkKeyDown;
        uiElements.beginInputTick();
        long inputNanos = System.nanoTime();
        cameraControls.preparePointerRouting(keyboard.isDown(KeyboardKey.CONTROL), keyboard.isDown(KeyboardKey.SHIFT));
        double cameraWheel = uiElements.routeMouse(mouse);
        uiElements.update();
        cameraControls.update(secondsPerStep, keyboard, cameraWheel);

        requestedAcceleration = controls.collectTimeAcceleration(keyboard);
        boolean fireRequested = weaponControls.collectFireRequest(keyboard);
        if (connectionId != null && assignment != null) {
            if (localLoad == null) {
                sendRequests(keyboard, ship, inputNanos, fireRequested);
            }
            networkDiagnostics.probe(connectionId, System.nanoTime());
        }
        networkDiagnostics.updateRates(System.nanoTime());
    }

    /** Suppresses gameplay requests until the local server's pending load completes. */
    public void suspendGameplayUntil(CompletableFuture<Void> load) {
        localLoad = load;
    }

    /** Drains server events, replies to challenges, and applies at most the newest complete snapshot. */
    private boolean receivePublications() {
        boolean worldReplaced = false;
        WorldSnapshotPacket newest = latest;
        TransportEvent.Message newestMessage = null;
        TreeMap<Long, TransportEvent.Message> waiting = new TreeMap<>();
        TransportEvent event;
        while ((event = transport.pollEvent()) != null) {
            if (event instanceof TransportEvent.Connected connected) {
                if (connectionId == null) {
                    connectionId = connected.connectionId();
                    respondedToChallenge = false;
                    protocolCompatibilityFailure = null;
                    status.awaitingHandshake();
                }
            } else if (event instanceof TransportEvent.Disconnected disconnected && isServer(disconnected.connectionId())) {
                String reason = protocolCompatibilityFailure == null ? disconnected.reason() : protocolCompatibilityFailure;
                status.disconnected(reason, assignment != null);
                LOGGER.log(System.Logger.Level.WARNING, status.message());
                clearConnection();
                newest = null;
                newestMessage = null;
                networkDiagnostics.skippedSnapshots(waiting.size());
                waiting.clear();
            } else if (event instanceof TransportEvent.Message message && isServer(message.connectionId())) {
                long updateHint = PacketSerializer.snapshotUpdateHint(message.payload());
                if (updateHint >= 0) {
                    networkDiagnostics.snapshotArrived(message);
                    if ((newest != null && updateHint <= newest.context().update()) || waiting.put(updateHint, message) != null) {
                        networkDiagnostics.skippedSnapshots(1);
                    }
                    continue;
                }
                long decodeStart = System.nanoTime();
                Packet<?> packet = decode(message.payload());
                if (packet instanceof HandshakeChallengePacket challenge) {
                    if (respondedToChallenge) {
                        LOGGER.log(System.Logger.Level.WARNING, "Server repeated the handshake challenge on connection {0}", message.connectionId());
                        transport.disconnect(message.connectionId());
                    } else if (challenge.protocolVersion() != HandshakeChallengePacket.PROTOCOL_VERSION) {
                        protocolCompatibilityFailure = "Incompatible server protocol version " + challenge.protocolVersion() + "; this client supports " + HandshakeChallengePacket.PROTOCOL_VERSION;
                        status.disconnected(protocolCompatibilityFailure, false);
                        LOGGER.log(System.Logger.Level.WARNING, protocolCompatibilityFailure);
                        transport.disconnect(message.connectionId());
                    } else if (!transport.send(message.connectionId(), PacketSerializer.serialize(new HandshakeResponsePacket(challenge.challenge(), HandshakeChallengePacket.PROTOCOL_VERSION)))) {
                        LOGGER.log(System.Logger.Level.WARNING, "Could not respond to the handshake challenge on connection {0}", message.connectionId());
                        transport.disconnect(message.connectionId());
                    } else {
                        respondedToChallenge = true;
                    }
                } else if (packet instanceof PlayerAssignmentPacket received) {
                    networkDiagnostics.skippedSnapshots(waiting.size());
                    waiting.clear();
                    // A new assignment on the same connection starts a fresh publication.
                    if (assignment != null) {
                        clearWorld();
                        newest = null;
                        newestMessage = null;
                        worldReplaced = true;
                        awaitingAssignedShip = true;
                    }
                    assignment = received;
                    status.awaitingWorld();
                } else if (packet instanceof WorldSnapshotPacket snapshot) {
                    networkDiagnostics.snapshotArrived(message);
                    networkDiagnostics.snapshotDecoded(message, decodeStart, System.nanoTime());
                    if (acceptsSnapshot(snapshot) && (newest == null || snapshot.context().update() > newest.context().update())) {
                        if (newestMessage != null) {
                            networkDiagnostics.skippedSnapshots(1);
                        }
                        newest = snapshot;
                        newestMessage = message;
                    } else {
                        networkDiagnostics.skippedSnapshots(1);
                    }
                } else if (packet instanceof PongPacket pong) {
                    networkDiagnostics.receivedPong(pong, message.receivedNanos());
                } else if (packet instanceof DiagnosticCaptureStatusPacket captureStatus) {
                    diagnosticRecordingActive = captureStatus.active();
                    diagnosticRecordingPending = false;
                    if (!diagnosticRecordingActive) diagnosticRecordingRequest = null;
                    diagnosticRecordingStatus = captureStatus.message() + (captureStatus.relativePath().isEmpty() ? "" : " " + captureStatus.relativePath());
                }
            }
        }
        while (!waiting.isEmpty()) {
            var candidate = waiting.pollLastEntry();
            if (newest != null && candidate.getKey() <= newest.context().update()) {
                networkDiagnostics.skippedSnapshots(1 + waiting.size());
                break;
            }
            long decodeStart = System.nanoTime();
            TransportEvent.Message message = candidate.getValue();
            Packet<?> decoded = decode(message.payload());
            networkDiagnostics.snapshotDecoded(message, decodeStart, System.nanoTime());
            if (decoded instanceof WorldSnapshotPacket snapshot && snapshot.context().update() == candidate.getKey() && acceptsSnapshot(snapshot)) {
                networkDiagnostics.skippedSnapshots(waiting.size() + (newestMessage == null ? 0 : 1));
                newest = snapshot;
                newestMessage = message;
                break;
            }
        }
        if (newest != null && newest != latest) {
            long start = System.nanoTime();
            networkDiagnostics.acknowledge(acknowledgement(newest), newestMessage.receivedNanos());
            if (latest == null) {
                setInitialScale(newest.context().environment());
            }
            presentation.apply(newest.entities());
            latest = newest;
            status.published();
            awaitingAssignedShip = false;
            networkDiagnostics.appliedSnapshot(acknowledgement(newest), newest.producedNanos(), newestMessage.receivedNanos(), start, System.nanoTime());
        }
        return worldReplaced;
    }

    /** Rejects snapshots that move backward relative to the publication already shown to this client. */
    private boolean acceptsSnapshot(WorldSnapshotPacket snapshot) {
        if (!awaitingAssignedShip || assignment == null) {
            return true;
        }
        for (EntitySnapshot entity : snapshot.entities()) if (entity.identity().id() == assignment.spacecraftId() && entity.component(ShipSnapshot.class).isPresent()) {
            return true;
        }
        return false;
    }

    /** Finds the latest client intent sequence acknowledged by this authoritative publication. */
    private long acknowledgement(WorldSnapshotPacket snapshot) {
        return assignment == null ? 0 : snapshot.appliedIntents().getOrDefault(assignment.spacecraftId(), 0L);
    }

    /** Returns this client's network diagnostics for local integration and observation. */
    NetworkDiagnostics diagnostics() { return networkDiagnostics; }

    /** {@return the active server's assignment, including the persistent player and spacecraft IDs} */
    public Optional<PlayerAssignmentPacket> getAssignment() {
        return Optional.ofNullable(assignment);
    }

    /** {@return connection progress, failure, or an authoritative-publication stall warning; empty while healthy} */
    public String getConnectionStatus() { return status.message(); }

    /** {@return the latest complete publication applied on the desktop update thread} */
    public Optional<WorldSnapshotPacket> getLatestSnapshot() {
        return Optional.ofNullable(latest);
    }

    /** {@return the entity observations in the latest applied publication} */
    public List<EntitySnapshot> getEntitySnapshots() {
        return latest == null ? List.of() : latest.entities();
    }

    /** {@return the local inspection selection for the remote publication} */
    public EntityInspection getInspection() {
        return inspection;
    }

    @Override
    public void startRecording(long observedEntityId, boolean followControlledSpacecraft, int categoryMask) {
        if (diagnosticRecordingPending || diagnosticRecordingActive) return;
        if (connectionId == null || assignment == null) {
            diagnosticRecordingStatus = "Connect and wait for spacecraft assignment before recording.";
            return;
        }
        if (!followControlledSpacecraft && observedEntityId < 0) {
            diagnosticRecordingStatus = "Select a body before starting a fixed-target recording.";
            return;
        }
        if (categoryMask == 0 || (categoryMask & ~DiagnosticCapturePacket.ALL_CATEGORIES) != 0) {
            diagnosticRecordingStatus = "Select at least one supported diagnostic category before recording.";
            return;
        }
        DiagnosticCapturePacket request = followControlledSpacecraft ? DiagnosticCapturePacket.startFollowing(categoryMask) : DiagnosticCapturePacket.startFixed(observedEntityId, categoryMask);
        if (send(request)) {
            diagnosticRecordingRequest = request;
            diagnosticRecordingPending = true;
            diagnosticRecordingStatus = "Starting diagnostic recording...";
        } else {
            diagnosticRecordingStatus = "Could not send the recording request.";
        }
    }

    @Override
    public void stopRecording() {
        if (diagnosticRecordingPending || !diagnosticRecordingActive) return;
        if (send(DiagnosticCapturePacket.stop())) {
            diagnosticRecordingPending = true;
            diagnosticRecordingStatus = "Stopping diagnostic recording...";
        } else {
            diagnosticRecordingStatus = "Could not send the stop request.";
        }
    }

    @Override
    public boolean isRecording() { return diagnosticRecordingActive; }

    @Override
    public boolean isRecordingRequestPending() { return diagnosticRecordingPending; }

    @Override
    public DiagnosticCapturePacket recordingRequest() { return diagnosticRecordingRequest; }

    @Override
    public String recordingStatus() { return diagnosticRecordingStatus; }

    @Override
    public String controlledSpacecraftDescription() {
        if (assignment == null) return "unassigned";
        for (EntitySnapshot entity : getEntitySnapshots()) {
            if (entity.identity().id() == assignment.spacecraftId()) {
                ShipSnapshot ship = entity.component(ShipSnapshot.class).orElse(null);
                if (ship != null) return entity.identity().name() + (ship.wreck() ? " (wrecked)" : "");
            }
        }
        return "ship #" + assignment.spacecraftId() + " (waiting for snapshot)";
    }

    /** {@return the local requested multiplier, independent of the authoritative rate} */
    public float getRequestedAcceleration() {
        return requestedAcceleration;
    }

    /** Resolves the assigned persistent spacecraft ID inside the latest remote snapshot. */
    private EntitySnapshot assignedShip() {
        if (assignment == null) {
            return null;
        }
        for (EntitySnapshot entity : getEntitySnapshots()) {
            if (entity.identity().id() == assignment.spacecraftId() && entity.component(ShipSnapshot.class).isPresent()) {
                return entity;
            }
        }
        return null;
    }

    /** Samples client-only controls and sends changed intent, acceleration, and firing requests. */
    private void sendRequests(KeyboardState keyboard, EntitySnapshot ship, long inputNanos, boolean fireRequested) {
        if (requestedAcceleration != queuedAcceleration && send(new TimeAccelerationPacket(requestedAcceleration))) {
            queuedAcceleration = requestedAcceleration;
        }
        SpaceShipIntent intent = ship == null || ship.component(ShipSnapshot.class).map(ShipSnapshot::wreck).orElse(false) ? SpaceShipIntent.NONE : controls.collectIntent(keyboard, new SnapshotShipView(ship.physics()));
        if (!intent.equals(sampledIntent)) {
            sampledIntent = intent;
            sampledIntentNanos = inputNanos;
        }
        if (!intent.equals(queuedIntent)) {
            long sequence = networkDiagnostics.nextIntentSequence();
            String payload = PacketSerializer.serialize(new SpaceShipIntentPacket(intent, sequence, assignment.spacecraftId()));
            if (transport.send(connectionId, payload)) {
                queuedIntent = intent;
                networkDiagnostics.sentIntent(sequence, sampledIntentNanos, payload.length());
            }
        }
        if (fireRequested && ship != null && !ship.component(ShipSnapshot.class).map(ShipSnapshot::wreck).orElse(false)) {
            fireSequence++;
            send(new FireProjectilePacket(assignment.spacecraftId(), fireSequence));
        }
    }

    /** Requests a replacement only while the assigned craft is observably a wreck. */
    private void requestRespawn() {
        if (respawnRequestSpacecraftId != null) {
            return;
        }
        EntitySnapshot ship = assignedShip();
        if (connectionId == null || assignment == null || ship == null) {
            return;
        }
        if (!ship.component(ShipSnapshot.class).map(ShipSnapshot::wreck).orElse(false)) {
            return;
        }
        if (send(new RespawnRequestPacket(assignment.spacecraftId()))) {
            respawnRequestSpacecraftId = assignment.spacecraftId();
        }
    }

    /** Serializes and queues one reliable client request for the active connection. */
    private boolean send(Packet<?> packet) {
        return transport.send(connectionId, PacketSerializer.serialize(packet));
    }

    private record SnapshotShipView(PhysicsSnapshot physics) implements SpaceShipView {
        @Override public Angle2D getHeading() { return new Angle2D(physics.heading()); }
        @Override public Vec2 getPositionView() { return new Vec2(physics.position().x(), physics.position().y()); }
    }

    /** Distinguishes the active authoritative peer from unrelated transport events. */
    private boolean isServer(long id) {
        return connectionId != null && connectionId == id;
    }

    /** Clears connection-owned identity and presentation state after the server disconnects. */
    private void clearConnection() {
        connectionId = null;
        respondedToChallenge = false;
        assignment = null;
        awaitingAssignedShip = false;
        respawnRequestSpacecraftId = null;
        diagnosticRecordingActive = false;
        diagnosticRecordingPending = false;
        diagnosticRecordingRequest = null;
        diagnosticRecordingStatus = "Disconnected; local recording has stopped.";
        clearWorld();
        networkDiagnostics.disconnected();
    }

    /** Removes remote renderables and sampled controls without replacing local UI or camera objects. */
    private void clearWorld() {
        camera.getFollowTarget();
        presentation.clear();
        latest = null;
        assignedVisual = null;
        queuedIntent = SpaceShipIntent.NONE;
        sampledIntent = SpaceShipIntent.NONE;
        networkDiagnostics.clearIntents();
        queuedAcceleration = 1;
    }

    /** Restores the configured world scale when an initial environment appears in a snapshot. */
    private void setInitialScale(String environment) {
        for (SimulationEnvironment candidate : SimulationEnvironment.values()) {
            if (candidate.getArgument().equals(environment)) {
                camera.setWorldScale(new WorldScale(candidate.getInitialPixelsPerWorldUnit()));
                return;
            }
        }
    }

    /** Retargets local camera tracking when the server assigns or respawns the controlled craft. */
    private void followAssignedSpacecraft() {
        Renderable target = assignment == null ? null : presentation.find(assignment.spacecraftId());
        if (target == assignedVisual) {
            return;
        }
        if (assignedVisual != null && renderables.contains(assignedVisual)) {
            renderables.setFollowTarget(assignedVisual, false);
            if (target == null && camera.getFollowTarget() == assignedVisual) {
                camera.toggleFollow();
            }
        }
        assignedVisual = target;
        if (target != null) {
            renderables.setFollowTarget(target, true);
            camera.follow(target);
        }
    }

    /** Decodes either a generic handshake packet or a gameplay packet from the server. */
    private static Packet<?> decode(String text) {
        try {
            return PacketSerializer.deserialize(text);
        } catch (IllegalArgumentException invalid) {
            LOGGER.log(System.Logger.Level.DEBUG, "Ignored invalid server packet: " + invalid.getMessage());
            return null;
        }
    }
}
