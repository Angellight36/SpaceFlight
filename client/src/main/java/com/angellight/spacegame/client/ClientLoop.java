package com.angellight.spacegame.client;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;

import com.angellight.engine.SimulationLoop;
import com.angellight.engine.input.KeyboardKey;
import com.angellight.engine.input.KeyboardState;
import com.angellight.engine.input.MouseInput;
import com.angellight.engine.render.transform.WorldScale;
import com.angellight.spacegame.client.camera.Camera;
import com.angellight.spacegame.client.construction.WorkshopControls;
import com.angellight.spacegame.network.ConstructionSession;
import com.angellight.spacegame.network.ConstructionResult;
import com.angellight.spacegame.client.camera.CameraControls;
import com.angellight.spacegame.client.input.ThrustControls;
import com.angellight.spacegame.client.inspection.EntityInspection;
import com.angellight.spacegame.client.inspection.InspectionObservation;
import com.angellight.spacegame.client.render.PhysicsHud;
import com.angellight.spacegame.client.render.RenderableRegistry;
import com.angellight.spacegame.client.render.SnapshotPresentation;
import com.angellight.spacegame.client.render.ScenePicker;
import com.angellight.spacegame.client.ui.UIRegistry;
import com.angellight.spacegame.network.HandshakeChallengePacket;
import com.angellight.spacegame.network.ComponentAssignmentPacket;
import com.angellight.spacegame.network.ComponentControlPacket;
import com.angellight.spacegame.network.HandshakeResponsePacket;
import com.angellight.spacegame.network.Packet;
import com.angellight.spacegame.network.PacketSerializer;
import com.angellight.spacegame.network.PongPacket;
import com.angellight.spacegame.network.TimeAccelerationPacket;
import com.angellight.spacegame.network.WorldSnapshotPacket;
import com.angellight.spacegame.network.transport.Transport;
import com.angellight.spacegame.network.transport.TransportEvent;
import com.angellight.spacegame.snapshot.EntityIdentity;
import com.angellight.spacegame.snapshot.EntitySnapshot;
import com.angellight.spacegame.world.SimulationEnvironment;

/** Receives server publications and presents them with local camera and inspection controls. */
public final class ClientLoop implements SimulationLoop {
    private static final System.Logger LOGGER = System.getLogger(ClientLoop.class.getName());
    private static final EntityIdentity NO_ENTITY = new EntityIdentity(-1, "");
    private final Transport transport;
    private final Camera camera;
    private final SnapshotPresentation presentation;
    private final UIRegistry uiElements;
    private final EntityInspection inspection;
    private final NetworkDiagnostics networkDiagnostics;
    private final ClientStatus status = new ClientStatus();
    private final CameraControls cameraControls;
    private final WorkshopControls workshop;
    private long firstConstructionUpdate;
    private final ThrustControls thrustControls = new ThrustControls();
    private ComponentAssignmentPacket assignment;
    private boolean followAssignment;
    private final double[] queued = new double[ComponentAssignmentPacket.CONTROL_COUNT];
    private final RenderableRegistry renderables;
    private boolean debugWasDown;
    private boolean debug;
    private boolean respondedToChallenge;
    private boolean increaseTimeWasDown;
    private boolean decreaseTimeWasDown;
    private boolean networkKeyWasDown;
    private String protocolCompatibilityFailure;
    private Long connectionId;
    private WorldSnapshotPacket latest;
    private float requestedAcceleration = 1;
    private float queuedAcceleration = 1;
    private CompletableFuture<Void> localLoad;

    /** Uses the supplied client objects; the caller owns the transport. */
    public ClientLoop(Transport transport, RenderableRegistry renderables, Camera camera, UIRegistry uiElements) {
        this.transport = Objects.requireNonNull(transport, "transport");
        this.camera = Objects.requireNonNull(camera, "camera");
        this.uiElements = Objects.requireNonNull(uiElements, "uiElements");
        this.renderables = Objects.requireNonNull(renderables, "renderables");
        presentation = new SnapshotPresentation(renderables);
        inspection = new EntityInspection(this::getEntitySnapshots, NO_ENTITY);
        InspectionObservation observation = new InspectionObservation(inspection);
        networkDiagnostics = new NetworkDiagnostics(transport);
        uiElements.register(observation);
        uiElements.register(new PhysicsHud(observation, this::getRequestedAcceleration));
        uiElements.register(networkDiagnostics);
        uiElements.register(status);
        cameraControls = new CameraControls(camera);
        uiElements.register(cameraControls);
        ScenePicker picker = new ScenePicker(renderables, inspection, presentation);
        uiElements.register(picker);
        workshop = new WorkshopControls(camera, renderables, presentation, inspection, picker, this::send);
        uiElements.register(workshop);
    }

    /** Receives network events, applies the newest snapshot, and updates local camera and time controls. */
    @Override
    public void step(double secondsPerStep, KeyboardState keyboard, MouseInput mouse) {
        if (localLoad != null && localLoad.isDone()) {
            localLoad = null;
        }
        receivePublications();
        boolean debugDown = keyboard.isDown(KeyboardKey.F4);
        if (debugDown && !debugWasDown) debug = !debug;
        debugWasDown = debugDown;
        if (renderables.renderer() != null) {
            renderables.renderer().setDebug(debug);
            renderables.renderer().setSelected(inspection.getObservedId());
        }
        boolean networkDown = keyboard.isDown(KeyboardKey.F3);
        if (networkDown && !networkKeyWasDown) {
            networkDiagnostics.toggle();
        }
        networkKeyWasDown = networkDown;
        // Route screen controls before applying free-camera movement.
        uiElements.beginInputTick();
        cameraControls.preparePointerRouting(keyboard.isDown(KeyboardKey.CONTROL), keyboard.isDown(KeyboardKey.SHIFT));
        double wheel = uiElements.routeMouse(mouse);
        uiElements.update();
        cameraControls.update(secondsPerStep, keyboard, wheel, assignment != null);
        workshop.step(secondsPerStep, keyboard, latest != null && localLoad == null);
        collectTimeAcceleration(keyboard);
        if (connectionId != null && respondedToChallenge) {
            if (assignment != null && latest != null && localLoad == null) {
                double[] settings = thrustControls.read(keyboard);
                for (int i = 0; i < settings.length; i++) {
                    if (settings[i] != queued[i] && send(new ComponentControlPacket(assignment.components().get(i), settings[i]))) queued[i] = settings[i];
                }
            }
            if (latest != null && localLoad == null && requestedAcceleration != queuedAcceleration && send(new TimeAccelerationPacket(requestedAcceleration))) {
                queuedAcceleration = requestedAcceleration;
            }
            networkDiagnostics.probe(connectionId, System.nanoTime());
        }
        networkDiagnostics.updateRates(System.nanoTime());
    }

    /** Suppresses an acceleration request while a local state load is pending. */
    public void suspendGameplayUntil(CompletableFuture<Void> load) {
        localLoad = Objects.requireNonNull(load, "load");
    }

    /** Processes the server challenge, coalesces queued snapshots, and applies the newest publication. */
    private void receivePublications() {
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
            }
            else if (event instanceof TransportEvent.Disconnected disconnected && isServer(disconnected.connectionId())) {
                String reason = protocolCompatibilityFailure == null ? disconnected.reason() : protocolCompatibilityFailure;
                status.disconnected(reason, respondedToChallenge);
                LOGGER.log(System.Logger.Level.WARNING, status.message());
                clearConnection();
                newest = null;
                newestMessage = null;
                networkDiagnostics.skippedSnapshots(waiting.size());
                waiting.clear();
            }
            else if (event instanceof TransportEvent.Message message && isServer(message.connectionId())) {
                long updateHint = PacketSerializer.snapshotUpdateHint(message.payload());
                if (updateHint >= 0) {
                    networkDiagnostics.snapshotArrived(message);
                    if (updateHint < firstConstructionUpdate || (newest != null && updateHint <= newest.context().update()) || waiting.put(updateHint, message) != null) {
                        networkDiagnostics.skippedSnapshots(1);
                    }
                    continue;
                }
                long decodeStart = System.nanoTime();
                Packet<?> packet = decode(message.payload());
                if (packet instanceof HandshakeChallengePacket challenge) {
                    answerChallenge(message, challenge);
                }
                else if (packet instanceof ConstructionSession session && respondedToChallenge) {
                    clearWorld();
                    firstConstructionUpdate = session.firstUpdate();
                    newest = null;
                    newestMessage = null;
                    waiting.headMap(firstConstructionUpdate).clear();
                    renderables.frames().setUniverse(session.universe());
                    workshop.begin(session);
                }
                else if (packet instanceof ConstructionResult result && respondedToChallenge) {
                    workshop.accepted(result);
                }
                else if (packet instanceof ComponentAssignmentPacket assigned && respondedToChallenge) {
                    assignment = assigned.isAssigned() ? assigned : null;
                    followAssignment = assigned.isAssigned();
                    java.util.Arrays.fill(queued, 0);
                }
                else if (packet instanceof WorldSnapshotPacket snapshot) {
                    networkDiagnostics.snapshotArrived(message);
                    networkDiagnostics.snapshotDecoded(message, decodeStart, System.nanoTime());
                    if (respondedToChallenge && snapshot.context().update() >= firstConstructionUpdate && (newest == null || snapshot.context().update() > newest.context().update())) {
                        if (newestMessage != null) {
                            networkDiagnostics.skippedSnapshots(1);
                        }
                        newest = snapshot;
                        newestMessage = message;
                    }
                    else {
                        networkDiagnostics.skippedSnapshots(1);
                    }
                }
                else if (packet instanceof PongPacket pong) {
                    networkDiagnostics.receivedPong(pong, message.receivedNanos());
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
            if (respondedToChallenge && decoded instanceof WorldSnapshotPacket snapshot && snapshot.context().update() == candidate.getKey()) {
                networkDiagnostics.skippedSnapshots(waiting.size() + (newestMessage == null ? 0 : 1));
                newest = snapshot;
                newestMessage = message;
                break;
            }
        }
        if (newest != null && newest != latest && newestMessage != null) {
            long start = System.nanoTime();
            if (latest == null) {
                setInitialScale(newest.context().environment());
            }
            camera.beforePublication();
            presentation.apply(newest.entities());
            latest = newest;
            if (followAssignment && assignment != null && presentation.find(assignment.structure()) != null) {
                camera.follow(presentation.find(assignment.structure()));
                camera.setWorldScale(new WorldScale(12));
                followAssignment = false;
                inspection.resetSelection(new EntityIdentity(assignment.structure(), "Local spacecraft"));
            }
            inspection.refresh();
            workshop.published();
            status.published();
            networkDiagnostics.appliedSnapshot(newest.producedNanos(), newestMessage.receivedNanos(), start, System.nanoTime());
        }
    }

    /** Answers one compatible server challenge using the existing authentication mechanism. */
    private void answerChallenge(TransportEvent.Message message, HandshakeChallengePacket challenge) {
        if (respondedToChallenge) {
            LOGGER.log(System.Logger.Level.WARNING, "Server repeated the handshake challenge on connection {0}", message.connectionId());
            transport.disconnect(message.connectionId());
        }
        else if (challenge.protocolVersion() != HandshakeChallengePacket.PROTOCOL_VERSION) {
            protocolCompatibilityFailure = "Incompatible server protocol version " + challenge.protocolVersion() + "; this client supports " + HandshakeChallengePacket.PROTOCOL_VERSION;
            status.disconnected(protocolCompatibilityFailure, false);
            LOGGER.log(System.Logger.Level.WARNING, protocolCompatibilityFailure);
            transport.disconnect(message.connectionId());
        }
        else if (!transport.send(message.connectionId(), PacketSerializer.serialize(new HandshakeResponsePacket(challenge.challenge(), HandshakeChallengePacket.PROTOCOL_VERSION)))) {
            LOGGER.log(System.Logger.Level.WARNING, "Could not respond to the handshake challenge on connection {0}", message.connectionId());
            transport.disconnect(message.connectionId());
        }
        else {
            respondedToChallenge = true;
            status.awaitingWorld();
        }
    }

    /** Returns this client's network diagnostics for integration and observation. */
    NetworkDiagnostics diagnostics() {
        return networkDiagnostics;
    }

    /** Returns connection progress, failure, or an authoritative-publication stall warning. */
    public String getConnectionStatus() {
        return status.message();
    }

    /** Returns whether authentication completed and the first valid world snapshot was applied. */
    public boolean isReady() {
        return latest != null;
    }

    /** Returns the latest complete publication applied on the desktop update thread. */
    public Optional<WorldSnapshotPacket> getLatestSnapshot() {
        return Optional.ofNullable(latest);
    }

    /** Returns the entity observations in the latest applied publication. */
    public List<EntitySnapshot> getEntitySnapshots() {
        return latest == null ? List.of() : latest.entities();
    }

    /** Returns the local inspection selection for the remote publication. */
    public EntityInspection getInspection() {
        return inspection;
    }

    /** Returns the local requested multiplier, independent of the authoritative rate. */
    public float getRequestedAcceleration() {
        return requestedAcceleration;
    }

    private void collectTimeAcceleration(KeyboardState keyboard) {
        boolean increaseDown = keyboard.isDown(KeyboardKey.OPEN_BRACKET);
        boolean decreaseDown = keyboard.isDown(KeyboardKey.CLOSE_BRACKET);
        if (!workshop.isBuilding() && increaseDown && !increaseTimeWasDown) {
            requestedAcceleration++;
        }
        if (!workshop.isBuilding() && decreaseDown && !decreaseTimeWasDown) {
            requestedAcceleration--;
        }
        increaseTimeWasDown = increaseDown;
        decreaseTimeWasDown = decreaseDown;
        requestedAcceleration = Math.max(0, requestedAcceleration);
    }

    private boolean send(Packet<?> packet) {
        return connectionId != null && transport.send(connectionId, PacketSerializer.serialize(packet));
    }

    private boolean isServer(long id) {
        return connectionId != null && connectionId == id;
    }

    /** Clears server-owned presentation state after disconnecting from the active peer. */
    private void clearConnection() {
        connectionId = null;
        respondedToChallenge = false;
        clearWorld();
        networkDiagnostics.disconnected();
    }

    private void clearWorld() {
        workshop.clear();
        firstConstructionUpdate = 0;
        assignment = null;
        followAssignment = false;
        java.util.Arrays.fill(queued, 0);
        presentation.clear();
        latest = null;
        inspection.resetSelection(NO_ENTITY);
        queuedAcceleration = 1;
    }

    private void setInitialScale(String environment) {
        for (SimulationEnvironment candidate : SimulationEnvironment.values()) {
            if (candidate.getArgument().equals(environment)) {
                camera.setWorldScale(new WorldScale(candidate.getInitialPixelsPerWorldUnit()));
                return;
            }
        }
    }

    private static Packet<?> decode(String text) {
        try {
            return PacketSerializer.deserialize(text);
        }
        catch (IllegalArgumentException invalid) {
            LOGGER.log(System.Logger.Level.DEBUG, "Ignored invalid server packet: " + invalid.getMessage());
            return null;
        }
    }
}
