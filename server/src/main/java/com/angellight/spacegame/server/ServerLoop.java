package com.angellight.spacegame.server;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;

import com.angellight.engine.Engine;
import com.angellight.spacegame.GameSimulation;
import com.angellight.spacegame.GameState;
import com.angellight.spacegame.ID;
import com.angellight.spacegame.construction.ForceComponent;
import com.angellight.spacegame.network.ComponentAssignmentPacket;
import com.angellight.spacegame.network.ComponentControlPacket;
import com.angellight.spacegame.network.ConstructionRequest;
import com.angellight.spacegame.network.PacketSerializer;
import com.angellight.spacegame.network.PingPacket;
import com.angellight.spacegame.network.PongPacket;
import com.angellight.spacegame.network.ServerTelemetry;
import com.angellight.spacegame.network.TimeAccelerationPacket;
import com.angellight.spacegame.network.WorldSnapshotPacket;
import com.angellight.spacegame.network.transport.InProcessTransport;
import com.angellight.spacegame.network.transport.Transport;
import com.angellight.spacegame.network.transport.TransportEvent;
import com.angellight.spacegame.serialization.SaveStorage;
import com.angellight.spacegame.snapshot.SnapshotContext;
import com.angellight.spacegame.snapshot.SnapshotGenerator;

/** Owns the authoritative celestial simulation, authenticated observers, and world publications. */
public final class ServerLoop implements Engine.SimulationUpdate, AutoCloseable {
    /** Shared default number of physics subdivisions in one scheduled update. */
    public static final int DEFAULT_PHYSICS_SUBSTEPS = 1;
    /** Default authoritative publication frequency in hertz. */
    public static final int DEFAULT_SNAPSHOT_HZ = 30;
    /** Default wall-clock interval allowed for protocol verification. */
    public static final long DEFAULT_HANDSHAKE_TIMEOUT_MILLIS = ConnectionManager.DEFAULT_HANDSHAKE_TIMEOUT_MILLIS;
    private static final System.Logger LOGGER = System.getLogger(ServerLoop.class.getName());
    private static final float DEFAULT_ACCELERATION = 1;
    private final Transport transport;
    private final ConnectionManager connections;
    private final MessageHandler messageHandler;
    private final int substeps;
    private final int snapshotHz;
    private final ServerTelemetryMeter telemetry = new ServerTelemetryMeter();
    private final Map<Long, Float> timeAccelerationRequests = new HashMap<>();
    private final Map<Long, Long> probeTimes = new HashMap<>();
    private final ConstructionService construction;
    private final boolean training;
    private final Map<Long, ControlAssignment> assignments = new HashMap<>();
    private final ArrayDeque<LocalCommand> localCommands = new ArrayDeque<>();
    private GameSimulation simulation;
    private SnapshotGenerator snapshots = new SnapshotGenerator();
    private boolean localCommandsClosed;
    private boolean closed;
    private long snapshotUpdate;
    private double publicationPhase;
    private boolean publishForNewPeer;

    /** Adopts the supplied world and uses the default publication frequency. */
    public ServerLoop(GameState state, Transport transport, int substeps) {
        this(state, transport, substeps, DEFAULT_SNAPSHOT_HZ);
    }

    /** Adopts a world and configures its publication and handshake rates. */
    public ServerLoop(GameState state, Transport transport, int substeps, int snapshotHz) {
        this(state, transport, substeps, snapshotHz, ConnectionManager.configuredHandshakeTimeoutMillis());
    }

    /** Creates the authoritative loop around an existing world and transport. */
    public ServerLoop(GameState state, Transport transport, int substeps, int snapshotHz, long handshakeTimeoutMillis) {
        this(state, transport, substeps, snapshotHz, handshakeTimeoutMillis, false);
    }

    /** Creates a training session with the preassembled demonstration craft. */
    public static ServerLoop training(GameState state, Transport transport, int substeps, int snapshotHz) {
        return new ServerLoop(state, transport, substeps, snapshotHz, ConnectionManager.configuredHandshakeTimeoutMillis(), true);
    }

    private ServerLoop(GameState state, Transport transport, int substeps, int snapshotHz, long handshakeTimeoutMillis, boolean training) {
        verifyArgumentSanity(substeps, snapshotHz, handshakeTimeoutMillis);
        simulation = new GameSimulation(Objects.requireNonNull(state, "state"));
        construction = new ConstructionService(state);
        this.training = training;
        this.transport = Objects.requireNonNull(transport, "transport");
        this.substeps = substeps;
        this.snapshotHz = snapshotHz;
        telemetry.configure(substeps);
        connections = new ConnectionManager(transport, ConnectionManager.timeoutNanos(handshakeTimeoutMillis), LOGGER);
        messageHandler = new MessageHandler(connections, new ObserverHandler(), LOGGER);
    }

    private static void verifyArgumentSanity(int substeps, int snapshotHz, long handshakeTimeoutMillis) {
        if (substeps < 1) {
            throw new IllegalArgumentException("Server physics substeps must be positive");
        }
        if (snapshotHz < 1) {
            throw new IllegalArgumentException("Snapshot frequency must be positive");
        }
        ConnectionManager.timeoutNanos(handshakeTimeoutMillis);
    }

    /** Returns the configured publication frequency or its default. */
    public static int configuredSnapshotHz() {
        return Integer.parseInt(System.getProperty("spaceflight.snapshotHz", Integer.toString(DEFAULT_SNAPSHOT_HZ)));
    }

    /** Returns the validated configured physics subdivision count. */
    public static int configuredPhysicsSubsteps() {
        String value = System.getProperty("spaceflight.physicsSubsteps");
        int configured = value == null ? DEFAULT_PHYSICS_SUBSTEPS : Integer.parseInt(value);
        if (configured < 1) {
            throw new IllegalArgumentException("spaceflight.physicsSubsteps must be a positive integer");
        }
        return configured;
    }

    /** Returns the configured protocol verification timeout. */
    public static long configuredHandshakeTimeoutMillis() {
        return ConnectionManager.configuredHandshakeTimeoutMillis();
    }

    /** Configures the independent Engine scheduler before it starts. */
    public void configure(Engine engine, int updatesPerSecond) {
        LOGGER.log(System.Logger.Level.INFO, "Simulation configured: {0} updates/s, {1} physics subdivisions/tick, {2} snapshots/s", updatesPerSecond, substeps, snapshotHz);
        engine.setSimulationUpdatesPerSecond(updatesPerSecond);
        engine.setRenderFramesPerSecond(1);
        engine.setSimulationUpdate(this);
        engine.setRenderFrame(ServerLoop::noRender);
    }

    /** Drains network and local work, advances the world, and publishes when a snapshot is due. */
    @Override
    public synchronized void update(double secondsPerUpdate) {
        // A scheduler can still deliver callbacks from its current catch-up batch after stop.
        if (closed) return;
        List<TransportEvent.Message> messages = new ArrayList<>();
        drainEvents(messages);
        if (runLocalCommands()) {
            publishSnapshot(secondsPerUpdate, effectiveTimeAcceleration(), 0);
            return;
        }
        for (TransportEvent.Message message : messages) {
            messageHandler.routeMessage(message, secondsPerUpdate);
        }
        connections.expireHandshakes();
        float acceleration = effectiveTimeAcceleration();
        long start = System.nanoTime();
        if (acceleration > 0) {
            simulation.advance(secondsPerUpdate * acceleration, substeps, this::capturePreparedForces);
        }
        else {
            snapshots.capturePreparedForces(simulation.getState().physics, simulation.getState().identities, simulation.getState().getSimulationSeconds());
        }
        long physicsNanos = System.nanoTime() - start;
        publishSnapshot(secondsPerUpdate, acceleration, physicsNanos);
    }

    /** Starts authentication, removes disconnected observers, and preserves message arrival order. */
    private void drainEvents(List<TransportEvent.Message> messages) {
        TransportEvent event;
        while ((event = transport.pollEvent()) != null) {
            if (event instanceof TransportEvent.Connected connected) {
                connections.beginHandshake(connected.connectionId());
            }
            else if (event instanceof TransportEvent.Disconnected disconnected) {
                forgetConnection(disconnected.connectionId(), disconnected.reason());
            }
            else if (event instanceof TransportEvent.Message message && messages != null) {
                messages.add(message);
            }
            else if (event instanceof TransportEvent.ListenerFailure failure) {
                LOGGER.log(System.Logger.Level.WARNING, failure.reason());
            }
        }
    }

    /** Returns the authoritative state for local callers on the server update thread. */
    public GameState getState() {
        return simulation.getState();
    }

    /** Closes the authoritative native physics space and rejects queued local operations. */
    @Override
    public synchronized void close() {
        if (closed) return;
        closed = true;
        closeLocalSaveRequests();
        construction.close();
        for (ControlAssignment assignment : assignments.values()) {
            for (long id : assignment.components()) deactivate(id);
        }
        assignments.clear();
        simulation.close();
    }

    /** Queues a local save request for a server tick boundary. */
    public synchronized CompletableFuture<Void> requestLocalSave(SaveStorage storage, String filename, boolean overwrite) {
        return enqueueLocal(storage, filename, overwrite ? LocalOperation.OVERWRITE : LocalOperation.SAVE);
    }

    /** Queues a local load request for a server tick boundary. */
    public synchronized CompletableFuture<Void> requestLocalLoad(SaveStorage storage, String filename) {
        return enqueueLocal(storage, filename, LocalOperation.LOAD);
    }

    private CompletableFuture<Void> enqueueLocal(SaveStorage storage, String filename, LocalOperation operation) {
        CompletableFuture<Void> completion = new CompletableFuture<>();
        if (!(transport instanceof InProcessTransport)) {
            completion.completeExceptionally(new IllegalStateException("Save operations require an in-process server"));
        }
        else if (localCommandsClosed) {
            completion.completeExceptionally(new IllegalStateException("Local server is stopped"));
        }
        else {
            localCommands.addLast(new LocalCommand(storage, filename, operation, completion));
        }
        return completion;
    }

    /** Rejects new local operations and fails requests that have not reached a tick boundary. */
    public synchronized void closeLocalSaveRequests() {
        localCommandsClosed = true;
        LocalCommand command;
        while ((command = localCommands.pollFirst()) != null) {
            command.completion().completeExceptionally(new IllegalStateException("Local server is stopped"));
        }
    }

    private synchronized LocalCommand pollLocalCommand() {
        return localCommands.pollFirst();
    }

    /** Runs queued disk operations before network and physics work. */
    private boolean runLocalCommands() {
        LocalCommand command;
        while ((command = pollLocalCommand()) != null) {
            try {
                if (runLocalCommand(command)) {
                    return true;
                }
            }
            catch (IOException | IllegalArgumentException | IllegalStateException | SecurityException failure) {
                command.completion().completeExceptionally(failure);
            }
        }
        return false;
    }

    /** Executes one queued operation on the simulation thread. */
    private boolean runLocalCommand(LocalCommand command) throws IOException {
        if (command.operation() == LocalOperation.LOAD) {
            installLocalState(command.storage().load(command.filename()));
            command.completion().complete(null);
            return true;
        }
        if (command.operation() == LocalOperation.OVERWRITE) {
            command.storage().save(command.filename(), getState());
        }
        else {
            command.storage().saveNew(command.filename(), getState());
        }
        command.completion().complete(null);
        return false;
    }

    /** Replaces the state at an update boundary and schedules a fresh publication. */
    private void installLocalState(GameState state) throws IOException {
        if (!(transport instanceof InProcessTransport)) {
            throw new IOException("Save loading requires an in-process server");
        }
        GameSimulation replacement = new GameSimulation(state);
        GameSimulation previous = simulation;
        simulation = replacement;
        previous.close();
        assignments.clear();
        construction.install(state);
        for (long connectionId : connections.authenticatedConnectionIds()) {
            transport.send(connectionId, PacketSerializer.serialize(construction.join(connectionId, snapshotUpdate + 1)));
        }
        snapshots = new SnapshotGenerator();
        publicationPhase = 0;
        publishForNewPeer = true;
    }

    /** Captures the final prepared forces before the physics registry consumes them. */
    private void capturePreparedForces(double simulationSeconds) {
        snapshots.capturePreparedForces(simulation.getState().physics, simulation.getState().identities, simulationSeconds);
    }

    /** Applies a validated request from an authenticated observer. */
    private void applyTimeAcceleration(long connectionId, TimeAccelerationPacket packet, double secondsPerUpdate) {
        if (!connections.isAuthenticated(connectionId)) {
            return;
        }
        validateAcceleration(packet.multiplier(), secondsPerUpdate);
        timeAccelerationRequests.put(connectionId, packet.multiplier());
    }

    /** Ensures a requested multiplier produces a finite, representable physics interval. */
    private void validateAcceleration(float acceleration, double secondsPerUpdate) {
        if (acceleration == 0) {
            return;
        }
        double duration = secondsPerUpdate * acceleration;
        double now = simulation.getState().getSimulationSeconds();
        double end = now + duration;
        if (duration / substeps <= 0 || !Double.isFinite(end) || end <= now) {
            throw new IllegalArgumentException("Requested acceleration does not produce a representable step");
        }
    }

    /** Returns the lowest connected observer request, matching the existing multiplayer control rule. */
    private float effectiveTimeAcceleration() {
        if (timeAccelerationRequests.isEmpty()) {
            return DEFAULT_ACCELERATION;
        }
        float lowest = Float.POSITIVE_INFINITY;
        for (float requested : timeAccelerationRequests.values()) {
            lowest = Math.min(lowest, requested);
        }
        return lowest;
    }

    /** Rate-limits an authenticated peer's diagnostic ping response. */
    private void replyToProbe(TransportEvent.Message message, PingPacket ping) {
        long now = System.nanoTime();
        Long previous = probeTimes.get(message.connectionId());
        if (previous != null && now - previous < 250_000_000L) {
            return;
        }
        probeTimes.put(message.connectionId(), now);
        PongPacket response = new PongPacket(ping.sequence(), telemetry.latest(), transport.statistics(), now - message.receivedNanos(), now);
        transport.send(message.connectionId(), PacketSerializer.serialize(response));
    }

    /** Advances independent publication timing and measures snapshot generation and serialization. */
    private void publishSnapshot(double secondsPerUpdate, float acceleration, long physicsNanos) {
        snapshotUpdate++;
        if (!publicationDue(secondsPerUpdate)) {
            telemetry.finishTick(System.nanoTime(), acceleration == 0 ? 0 : substeps, physicsNanos, 0, 0, false);
            return;
        }
        long start = System.nanoTime();
        WorldSnapshotPacket packet = createPublication(snapshotUpdate, acceleration);
        long generated = System.nanoTime();
        String encoded = PacketSerializer.serialize(packet);
        long serialized = System.nanoTime();
        transport.publishLatest(connections.authenticatedConnectionIds(), encoded);
        telemetry.finishTick(System.nanoTime(), acceleration == 0 ? 0 : substeps, physicsNanos, generated - start, serialized - generated, true);
    }

    /** Publishes immediately for new observers, otherwise at the configured wall-clock rate. */
    private boolean publicationDue(double secondsPerUpdate) {
        if (connections.authenticatedConnectionCount() == 0) {
            return false;
        }
        if (publishForNewPeer) {
            publicationPhase = 0;
            publishForNewPeer = false;
            return true;
        }
        publicationPhase += secondsPerUpdate * snapshotHz;
        double elapsedPeriods = Math.floor(publicationPhase + 1e-9);
        if (elapsedPeriods == 0) {
            return false;
        }
        publicationPhase = Math.max(0, publicationPhase - elapsedPeriods);
        return true;
    }

    private WorldSnapshotPacket createPublication(long update, float acceleration) {
        GameState state = simulation.getState();
        SnapshotContext context = new SnapshotContext(update, state.getSimulationSeconds(), acceleration, state.getEnvironment().getArgument());
        snapshots.publish(state, context, construction::ownerOf);
        return new WorldSnapshotPacket(context, snapshots.snapshots(), System.nanoTime());
    }

    /** Removes connection-owned time and probe state while retaining the world. */
    private void forgetConnection(long connectionId, String reason) {
        construction.disconnect(connectionId);
        ControlAssignment assignment = assignments.remove(connectionId);
        if (assignment != null) {
            for (long id : assignment.components()) deactivate(id);
        }
        connections.removeConnection(connectionId);
        timeAccelerationRequests.remove(connectionId);
        probeTimes.remove(connectionId);
        LOGGER.log(System.Logger.Level.INFO, "Observer connection {0} disconnected: {1}", connectionId, reason);
    }

    private void deactivate(long id) {
        if (getState().construction.getComponent(new ID(id)) instanceof ForceComponent force) {
            force.setThrottle(0);
        }
    }

    private boolean assignStarter(long connectionId) {
        ControlAssignment assignment = StarterSpawner.spawn(getState());
        if (assignment == null) return false;
        assignments.put(connectionId, assignment);
        ComponentAssignmentPacket packet = new ComponentAssignmentPacket(assignment.structure(), assignment.components());
        transport.send(connectionId, PacketSerializer.serialize(packet));
        return true;
    }

    private void controlComponent(long connectionId, ComponentControlPacket packet) {
        ControlAssignment assignment = assignments.get(connectionId);
        if (!connections.isAuthenticated(connectionId) || assignment == null || !assignment.permits(packet.component()) || !Double.isFinite(packet.throttle()) || packet.throttle() < -1 || packet.throttle() > 1) return;
        if (getState().construction.getComponent(new ID(packet.component())) instanceof ForceComponent force) {
            force.setThrottle(packet.throttle());
        }
    }

    private static void noRender() {
    }

    private final class ObserverHandler implements MessageHandler.GameplayHandlers {
        @Override
        public void authenticated(long connectionId) {
            transport.send(connectionId, PacketSerializer.serialize(construction.join(connectionId, snapshotUpdate + 1)));
            if (training) assignStarter(connectionId);
            timeAccelerationRequests.put(connectionId, DEFAULT_ACCELERATION);
            publishForNewPeer = true;
        }

        @Override
        public void construction(long connectionId, ConstructionRequest request) {
            var result = construction.apply(connectionId, request);
            if (!(request.edit() instanceof ConstructionRequest.Throttle) || !result.accepted()) {
                transport.send(connectionId, PacketSerializer.serialize(result));
            }
        }

        @Override
        public void controlComponent(long connectionId, ComponentControlPacket packet) {
            ServerLoop.this.controlComponent(connectionId, packet);
        }

        @Override
        public void applyTimeAcceleration(long connectionId, TimeAccelerationPacket packet, double secondsPerUpdate) {
            ServerLoop.this.applyTimeAcceleration(connectionId, packet, secondsPerUpdate);
        }

        @Override
        public void replyToProbe(TransportEvent.Message message, PingPacket packet) {
            ServerLoop.this.replyToProbe(message, packet);
        }
    }

    enum LocalOperation {
        SAVE,
        OVERWRITE,
        LOAD
    }

    private record LocalCommand(SaveStorage storage, String filename, LocalOperation operation, CompletableFuture<Void> completion) {
        private LocalCommand {
            Objects.requireNonNull(storage, "storage");
            Objects.requireNonNull(filename, "filename");
            Objects.requireNonNull(operation, "operation");
            Objects.requireNonNull(completion, "completion");
        }
    }
}
