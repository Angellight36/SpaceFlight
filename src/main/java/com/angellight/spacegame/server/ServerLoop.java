package com.angellight.spacegame.server;

// TODO [DAMAGE-REWORK] Review this code when reworking damage and collision results.

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

import com.angellight.engine.Engine;
import com.angellight.spacegame.network.DiagnosticCapturePacket;
import com.angellight.spacegame.network.DiagnosticCaptureStatusPacket;
import com.angellight.spacegame.network.FireProjectilePacket;
import com.angellight.spacegame.network.PacketSerializer;
import com.angellight.spacegame.network.PingPacket;
import com.angellight.spacegame.network.PlayerAssignmentPacket;
import com.angellight.spacegame.network.PongPacket;
import com.angellight.spacegame.network.RespawnRequestPacket;
import com.angellight.spacegame.network.SpaceShipIntentPacket;
import com.angellight.spacegame.network.TimeAccelerationPacket;
import com.angellight.spacegame.network.WorldSnapshotPacket;
import com.angellight.spacegame.GameInitializer;
import com.angellight.spacegame.GameSimulation;
import com.angellight.spacegame.GameState;
import com.angellight.spacegame.diagnostics.DiagnosticRecorder;
import com.angellight.spacegame.physics.PhysicalBody;
import com.angellight.spacegame.physics.RigidContactTrace;
import com.angellight.spacegame.network.transport.Transport;
import com.angellight.spacegame.network.transport.InProcessTransport;
import com.angellight.spacegame.network.transport.TransportEvent;
import com.angellight.spacegame.ship.SpaceShipIntent;
import com.angellight.spacegame.ship.SpaceShip;
import com.angellight.spacegame.physics.CollisionResolutionException;
import com.angellight.spacegame.serialization.SaveStorage;
import com.angellight.spacegame.snapshot.SnapshotContext;
import com.angellight.spacegame.snapshot.SnapshotGenerator;
import com.angellight.spacegame.combat.StarterProjectileLauncher;
import com.angellight.spacegame.combat.Projectile;
import com.angellight.spacegame.world.CelestialBody;
import com.angellight.spacegame.world.StarSystem;

/** Owns the authoritative simulation and its transport associations on the server update thread. */
public final class ServerLoop implements Engine.SimulationUpdate {
    /** Shared gameplay subdivision default; desktop and dedicated entry points honor the same override. */
    public static final int DEFAULT_PHYSICS_SUBSTEPS = 10;
    /** Default authoritative publication frequency in hertz. */
    public static final int DEFAULT_SNAPSHOT_HZ = 30;
    /** Default wall-clock interval in milliseconds allowed for a client to complete protocol verification. */
    public static final long DEFAULT_HANDSHAKE_TIMEOUT_MILLIS = ConnectionManager.DEFAULT_HANDSHAKE_TIMEOUT_MILLIS;
    private static final System.Logger LOGGER = System.getLogger(ServerLoop.class.getName());
    private static final float DEFAULT_ACCELERATION = 1;
    private GameSimulation simulation;
    private final Transport transport;
    private final ConnectionManager connections;
    private final MessageHandler messageHandler;
    private final int substeps;
    private final int snapshotHz;
    private final Map<Long, SpaceShipIntent> intents = new HashMap<>();
    private final Set<Long> requiresTargetedIntents = new HashSet<>();
    private final Map<Long, Long> acceptedSequences = new HashMap<>();
    private final Map<Long, Long> appliedSequences = new HashMap<>();
    private final Map<Long, Long> acceptedFireSequences = new HashMap<>();
    private final Map<Long, Long> lastFirePacketNanos = new HashMap<>();
    private final Map<Long, Double> lastFireSimulationSeconds = new HashMap<>();
    private final Map<Long, Long> probeTimes = new HashMap<>();
    private final ServerTelemetryMeter telemetry = new ServerTelemetryMeter();
    private final Map<Long, Float> timeAccelerationRequests = new HashMap<>();
    private SnapshotGenerator snapshots = new SnapshotGenerator();
    private final ArrayDeque<LocalCommand> localCommands = new ArrayDeque<>();
    private boolean localCommandsClosed;
    private long snapshotUpdate;
    private double publicationPhase;
    private boolean publishForNewPeer;
    private long lastSlowPhysicsWarning;
    private CollisionResolutionException simulationFault;
    private DiagnosticRecorder diagnosticRecorder;
    private long diagnosticRecorderOwnerConnection = -1;
    private long diagnosticRecorderReportedWreckBodyId = -1;
    private static final long MINIMUM_FIRE_PACKET_INTERVAL_NANOS = 50_000_000L;

    /**
     * Adopts an existing world. The caller owns the transport's lifetime.
     *
     * @param state initial authoritative state adopted by the server
     * @param transport connected or listening endpoint used for asynchronous packet exchange
     * @param substeps positive number of rigid physics subdivisions per update
     */
    public ServerLoop(GameState state, Transport transport, int substeps) {
        this(state, transport, substeps, DEFAULT_SNAPSHOT_HZ);
    }

    /**
     * Sets a publication rate independent of simulation ticks and substeps.
     *
     * @param state initial authoritative state adopted by the server
     * @param transport connected or listening endpoint used for asynchronous packet exchange
     * @param substeps positive number of rigid physics subdivisions per update
     * @param snapshotHz positive publication frequency in hertz
     */
    public ServerLoop(GameState state, Transport transport, int substeps, int snapshotHz) {
        this(state, transport, substeps, snapshotHz, ConnectionManager.configuredHandshakeTimeoutMillis());
    }

    /**
     * Sets the publication rate and maximum time allowed for a peer to answer its handshake challenge.
     *
     * @param state initial authoritative state adopted by the server
     * @param transport connected or listening endpoint used for asynchronous packet exchange
     * @param substeps positive number of rigid physics subdivisions per update
     * @param snapshotHz positive publication frequency in hertz
     * @param handshakeTimeoutMillis positive timeout in wall-clock milliseconds for protocol verification
     */
    public ServerLoop(GameState state, Transport transport, int substeps, int snapshotHz, long handshakeTimeoutMillis) {

        long handshakeTimeoutNanos = verifyArgumentSanity(substeps, snapshotHz, handshakeTimeoutMillis);
        // Construct the runtime around the supplied authoritative state.
        simulation = new GameSimulation(state);
        simulation.enableCollisionDiagnostics();

        this.transport = Objects.requireNonNull(transport, "transport");
        this.substeps = substeps;
        telemetry.configure(substeps);
        this.snapshotHz = snapshotHz;
        connections = new ConnectionManager(this.transport, handshakeTimeoutNanos, LOGGER);
        messageHandler = new MessageHandler(connections, new GameplayHandlerAdapter(), LOGGER);
    }
    /** Validates positive runtime rates and a handshake timeout that can be converted to nanoseconds. */
    private long verifyArgumentSanity(int substeps, int snapshotHz, long handshakeTimeoutMillis) {
        if (substeps < 1) {
            throw new IllegalArgumentException("Server physics substeps must be positive");
        }
        if (snapshotHz < 1) {
            throw new IllegalArgumentException("Snapshot frequency must be positive");
        }
        return ConnectionManager.timeoutNanos(handshakeTimeoutMillis);
    }

    /**
     * Launcher override shared by desktop and dedicated servers.
     *
     * @return launcher-configured publication rate in hertz, or the default rate
     */
    public static int configuredSnapshotHz() {
        return Integer.parseInt(System.getProperty("spaceflight.snapshotHz", Integer.toString(DEFAULT_SNAPSHOT_HZ)));
    }

    /**
     * Reads a positive subdivision count shared by the gameplay launchers.
     *
     * @return positive physics subdivision count requested by the launcher
     */
    public static int configuredPhysicsSubsteps() {
        String value = System.getProperty("spaceflight.physicsSubsteps");
        int substeps = value == null ? DEFAULT_PHYSICS_SUBSTEPS : Integer.parseInt(value);
        if (substeps < 1) {
            throw new IllegalArgumentException("spaceflight.physicsSubsteps must be a positive integer");
        }
        return substeps;
    }

    /**
     * Reads the maximum time allowed to complete application protocol verification.
     *
     * @return positive verification timeout in milliseconds
     */
    public static long configuredHandshakeTimeoutMillis() {
        return ConnectionManager.configuredHandshakeTimeoutMillis();
    }

    /**
     * Configures the independent Engine scheduler before it starts.
     *
     * @param engine scheduler used to run the server loop
     * @param updatesPerSecond number of scheduled authoritative updates per wall-clock second
     */
    public void configure(Engine engine, int updatesPerSecond) {
        LOGGER.log(System.Logger.Level.INFO, "Simulation configured: {0} updates/s, {1} physics subdivisions/tick, {2} snapshots/s", updatesPerSecond, substeps, snapshotHz);
        engine.setSimulationUpdatesPerSecond(updatesPerSecond);
        engine.setRenderFramesPerSecond(1);
        engine.setSimulationUpdate(this);
        engine.setRenderFrame(ServerLoop::noRender);
    }

    /** Applies connection changes and commands, advances physics, then publishes when due. */
    @Override
    public void update(double secondsPerUpdate) {
        List<TransportEvent.Message> messages = new ArrayList<>();
        drainEvents(messages);
        if (runLocalCommands()) {
            recordDiagnosticUpdate(simulationFault != null);
            telemetry.finishTick(System.nanoTime(), 0, 0, 0, 0, false);
            return;
        }
        processMessages(secondsPerUpdate, messages);
        connections.expireHandshakes();
        refreshRecorderTarget("state update");

        float timeAcceleration = effectiveTimeAcceleration();
        long physicsNanos = advanceSimulation(secondsPerUpdate, timeAcceleration);
        recordDiagnosticUpdate(simulationFault != null || timeAcceleration == 0);
        publishSnapshot(secondsPerUpdate, simulationFault == null ? timeAcceleration : 0, physicsNanos);
    }

    /** Applies a drained batch in arrival order before this update advances the simulation. */
    private void processMessages(double secondsPerUpdate, List<TransportEvent.Message> messages) {
        for (TransportEvent.Message message : messages)
            messageHandler.routeMessage(message, secondsPerUpdate, simulationFault != null);
    }

    /** Advances one authoritative tick unless paused, returning only measured physics time in nanoseconds. */
    private long advanceSimulation(double secondsPerUpdate, float timeAcceleration) {
        if (simulationFault != null) {
            return 0;
        }

        if (timeAcceleration == 0) {
            clearSpacecraftThrust();
            return 0;
        }

        long start = System.nanoTime();

        try {
            simulation.advance(secondsPerUpdate * timeAcceleration, substeps, intents, this::capturePreparedForces);
            removeWreckIntents();
            long physicsNanos = System.nanoTime() - start;
            reportSlowPhysics(secondsPerUpdate, physicsNanos);
            appliedSequences.putAll(acceptedSequences);
            return physicsNanos;
        } catch (CollisionResolutionException failure) {
            long physicsNanos = System.nanoTime() - start;
            pauseAfterCollisionFailure(failure);
            return physicsNanos;
        }
    }

    /** Clears prepared thrust on every ship without changing its existing momentum. */
    private void clearSpacecraftThrust() {
        for (var ship : simulation.getState().spacecraft)
            ship.clearThrust();

    }

    /** Drops stored commands for ships that became uncontrollable during the completed advance. */
    private void removeWreckIntents() {
        for (GameState.Player player : connections.assignedPlayers())
            if (player.spacecraft().isWreck()) {
                intents.remove(player.id());
            }
    }

    /** Latches a numerical pause and clears unconsumed input after an interval fails to commit. */
    private void pauseAfterCollisionFailure(CollisionResolutionException failure) {
        simulationFault = failure;
        clearAllBodyForces();
        clearSpacecraftThrust();
        intents.clear();
        acceptedSequences.clear();
        LOGGER.log(System.Logger.Level.ERROR, collisionFailureMessage(simulation.getState().getSimulationSeconds(), substeps, failure));
        if (failure.getCause() != null) {
            LOGGER.log(System.Logger.Level.ERROR, "Underlying numerical cause of collision failure", failure.getCause());
        }
    }

    /** Removes prepared force and torque state so a paused tick cannot replay it after recovery. */
    private void clearAllBodyForces() {
        for (var body : simulation.getState().physics.bodies)
            body.clearForces();
    }

    /** Builds a server-facing pause diagnostic without hiding the original solver report. */
    static String collisionFailureMessage(double simulationSeconds, int physicsSubsteps, CollisionResolutionException failure) {
        return "Authoritative simulation paused after collision resolution failed at t=" + simulationSeconds + " s with " + physicsSubsteps + " physics subdivisions. The failed physics interval was not committed; earlier completed substeps remain authoritative. Collision diagnostics follow.\n" + failure.getMessage();
    }

    /** {@return the latched collision fault, or null while authoritative simulation is healthy} */
    public CollisionResolutionException getSimulationFault() {
        return simulationFault;
    }

    /** Rate-limits diagnostics when measured physics time exceeds the unscaled Engine tick budget. */
    private void reportSlowPhysics(double tickSeconds, long elapsedNanos) {
        if (elapsedNanos <= tickSeconds * 1e9) {
            return;
        }
        long now = System.nanoTime();
        if (now - lastSlowPhysicsWarning < 5_000_000_000L) {
            return;
        }
        lastSlowPhysicsWarning = now;
        var work = simulation.rigidCollisionWork();
        LOGGER.log(System.Logger.Level.WARNING, "Slow physics: {0} ms for {1} ms tick budget; {2} subdivisions, {3} bodies, {4} collision trajectory checks, {5} sweep iterations, {6} impact events, {7} constraint iterations ({8} friction), {9} overlap corrections, {10} convergence failures, {11} search limits, {12} integration segments", elapsedNanos / 1e6, tickSeconds * 1000, substeps, getState().physics.bodies.size(), work.trajectoryChecks(), work.sweepIterations(), work.impactEvents(), work.constraintIterations(), work.frictionIterations(), work.overlapCorrections(), work.convergenceFailures(), work.searchLimitHits(), work.integrationSegments());
    }

    /** Handles connection events immediately and appends messages without reordering them. */
    private void drainEvents(List<TransportEvent.Message> messages) {
        TransportEvent event;
        while ((event = transport.pollEvent()) != null) {
            if (event instanceof TransportEvent.Connected connected) {
                connections.beginHandshake(connected.connectionId());
            } else if (event instanceof TransportEvent.Disconnected disconnected) {
                forgetConnection(disconnected.connectionId(), disconnected.reason());
            } else if (event instanceof TransportEvent.Message message && messages != null) {
                messages.add(message);
            } else if (event instanceof TransportEvent.ListenerFailure failure) {
                LOGGER.log(System.Logger.Level.WARNING, failure.reason());
            }
        }
    }

    /** {@return the authoritative state for callers on the server update thread} */
    public GameState getState() {
        return simulation.getState();
    }

    /** Queues a local save/load request for the server thread and completes it with its result. */
    synchronized CompletableFuture<Void> enqueueLocal(SaveStorage storage, String filename, LocalOperation operation) {
        var completion = new CompletableFuture<Void>();
        if (!(transport instanceof InProcessTransport)) {
            completion.completeExceptionally(new IllegalStateException("Save operations require an in-process server"));
        } else if (localCommandsClosed) {
            completion.completeExceptionally(new IllegalStateException("Local server is stopped"));
        } else {
            localCommands.addLast(new LocalCommand(storage, filename, operation, completion));
        }
        return completion;
    }

    /** Closes the local command queue and fails requests that have not reached a tick boundary. */
    synchronized void closeLocalCommands() {
        localCommandsClosed = true;
        LocalCommand command;
        while ((command = localCommands.pollFirst()) != null) {
            command.completion().completeExceptionally(new IllegalStateException("Local server is stopped"));
        }
    }

    /** Removes one pending local operation while holding the queue's lifecycle lock. */
    private synchronized LocalCommand pollLocalCommand() {
        return localCommands.pollFirst();
    }

    /** Runs queued disk operations before gameplay processing; returns after a successful state replacement. */
    private boolean runLocalCommands() {
        LocalCommand command;
        while ((command = pollLocalCommand()) != null) {
            try {
                if (runLocalCommand(command)) {
                    return true;
                }
            } catch (IOException | IllegalArgumentException | IllegalStateException | SecurityException failure) {
                command.completion().completeExceptionally(failure);
            }
        }
        return false;
    }

    /** Executes one queued file operation on the simulation thread; a successful load ends this tick. */
    private boolean runLocalCommand(LocalCommand command) throws IOException {
        if (command.operation() == LocalOperation.LOAD) {
            installLocalState(command.storage().load(command.filename()));
            command.completion().complete(null);
            return true;
        }
        if (simulationFault != null) {
            throw new IOException("Cannot save while the authoritative simulation is paused after a collision failure; load a known-good save first");
        }
        if (command.operation() == LocalOperation.OVERWRITE) {
            command.storage().save(command.filename(), getState());
        } else {
            command.storage().saveNew(command.filename(), getState());
        }
        command.completion().complete(null);
        return false;
    }

    /** Validates, publishes, then installs a loaded state while the authoritative update thread is paused at its boundary. */
    private void installLocalState(GameState state) throws IOException {
        if (connections.assignedConnectionCount() != 1) {
            throw new IOException("A local player must be connected to load a save");
        }
        Map.Entry<Long, GameState.Player> connection = connections.soleAssignedConnection();
        GameState.Player player = loadedPlayer(state, connection.getValue().id());
        boolean registered = false;
        for (var body : state.physics.bodies) {
            if (body == player.spacecraft().physicalBody) {
                registered = true;
            }
        }
        if (!registered) {
            throw new IOException("The saved player's spacecraft is missing from the physics registry");
        }
        GameSimulation replacement = new GameSimulation(state);
        replacement.enableCollisionDiagnostics();
        SnapshotGenerator replacementSnapshots = new SnapshotGenerator();
        String publication = PacketSerializer.serialize(createPublication(replacement, replacementSnapshots, Map.of(), snapshotUpdate + 1, DEFAULT_ACCELERATION, Map.of(), false));
        String assignment = encodeAssignment(player);
        if (!(transport instanceof InProcessTransport local) || !local.sendBatch(connection.getKey(), List.of(assignment, publication))) {
            throw new IOException("Could not publish the loaded world to the local connection");
        }
        connections.associatePlayer(connection.getKey(), player);
        intents.clear();
        requiresTargetedIntents.clear();
        requiresTargetedIntents.add(player.id());
        acceptedSequences.clear();
        appliedSequences.clear();
        acceptedFireSequences.clear();
        lastFireSimulationSeconds.clear();
        lastFirePacketNanos.clear();
        timeAccelerationRequests.clear();
        timeAccelerationRequests.put(player.id(), DEFAULT_ACCELERATION);
        snapshots = replacementSnapshots;
        simulation = replacement;
        bindRecorder(replacement);
        refreshRecorderTarget(player, "save/load reassignment");
        simulationFault = null;
        publicationPhase = 0;
        publishForNewPeer = false;
        // Discard gameplay sent before the request, including arrivals during file I/O.
        drainEvents(null);
        snapshotUpdate++;
    }

    /** Reuses the matching saved identity, otherwise its first player, and creates one only for an empty save. */
    private static GameState.Player loadedPlayer(GameState state, long preferredKey) {
        GameState.Player first = null;
        for (GameState.Player player : state.players) {
            if (player.id() == preferredKey) {
                return player;
            }
            if (first == null) {
                first = player;
            }
        }
        return first == null ? GameInitializer.spawnPlayer(state, preferredKey) : first;
    }

    /**
     * Resolves a connection on the simulation thread. Disconnected players remain in GameState.
     *
     * @param connectionId transport-local connection identifier assigned by this server endpoint
     * @return assigned player, or an empty optional if the connection has no active assignment
     */
    public Optional<GameState.Player> playerForConnection(long connectionId) {
        return connections.playerForConnection(connectionId);
    }

    /** Applies a valid newer intent only to the connection's currently assigned spacecraft. */
    private void applyShipIntent(GameState.Player player, SpaceShipIntentPacket packet) {
        long shipId = player.spacecraft().getID();
        validateIntent(packet.intent());
        if (player.spacecraft().isWreck()) {
            return;
        }
        if (packet.spacecraftId() >= 0 && packet.spacecraftId() != shipId) {
            return;
        }
        if (packet.spacecraftId() < 0 && requiresTargetedIntents.contains(player.id())) {
            return;
        }
        Long previous = acceptedSequences.get(shipId);
        if (previous != null && packet.sequence() <= previous) {
            return;
        }
        if (packet.sequence() > 0) {
            acceptedSequences.put(shipId, packet.sequence());
        }
        intents.put(player.id(), packet.intent());
    }

    /** Authoritatively replaces a wreck, clears its cached commands, and refreshes the requesting peer. */
    private void respawnPlayer(TransportEvent.Message message, GameState.Player player, RespawnRequestPacket request) {
        if (!player.spacecraft().isWreck() || player.spacecraft().getID() != request.spacecraftId()) {
            return;
        }
        long previousShip = player.spacecraft().getID();
        try {
            GameInitializer.respawnPlayer(simulation.getState(), player);
        } catch (IllegalStateException unavailable) {
            LOGGER.log(System.Logger.Level.WARNING, "Respawn unavailable: " + unavailable.getMessage());
            return;
        }
        intents.remove(player.id());
        acceptedSequences.remove(previousShip);
        appliedSequences.remove(previousShip);
        acceptedFireSequences.remove(previousShip);
        lastFireSimulationSeconds.remove(previousShip);
        requiresTargetedIntents.add(player.id());
        if (!sendAssignment(message.connectionId(), player)) {
            forgetConnection(message.connectionId());
            transport.disconnect(message.connectionId());
        } else {
            publishForNewPeer = true;
        }
        refreshRecorderTarget(player, "respawn");
    }

    /** Stores a representable per-player multiplier request; server policy chooses the effective rate later. */
    private void applyTimeAcceleration(GameState.Player player, TimeAccelerationPacket packet, double secondsPerUpdate) {
        validateAcceleration(packet.multiplier(), secondsPerUpdate);
        timeAccelerationRequests.put(player.id(), packet.multiplier());
    }

    /** Enforces ship identity, sequence, packet-rate, and simulated cooldown before applying launcher recoil. */
    private void fireProjectile(TransportEvent.Message message, GameState.Player player, FireProjectilePacket request) {
        long shipId = player.spacecraft().getID();
        if (player.spacecraft().isWreck() || request.spacecraftId() != shipId) {
            return;
        }
        Long previous = acceptedFireSequences.get(shipId);
        if (previous != null && request.sequence() <= previous) {
            return;
        }
        long receivedNanos = message.receivedNanos();
        Long lastPacket = lastFirePacketNanos.get(message.connectionId());
        if (lastPacket != null && receivedNanos - lastPacket < MINIMUM_FIRE_PACKET_INTERVAL_NANOS) {
            return;
        }
        acceptedFireSequences.put(shipId, request.sequence());
        lastFirePacketNanos.put(message.connectionId(), receivedNanos);
        double now = simulation.getState().getSimulationSeconds();
        Double lastShot = lastFireSimulationSeconds.get(shipId);
        if (lastShot != null && now - lastShot < StarterProjectileLauncher.MINIMUM_GAME_TIME_BETWEEN_SHOTS) {
            return;
        }
        try {
            StarterProjectileLauncher.fire(simulation.getState(), player.spacecraft());
            lastFireSimulationSeconds.put(shipId, now);
        } catch (IllegalStateException unavailable) {
            LOGGER.log(System.Logger.Level.DEBUG, "Rejected projectile fire request: {0}", unavailable.getMessage());
        }
    }

    /** Rate-limits each peer's diagnostic probes and returns server/network timing data. */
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

    /** Rejects invalid normalized power and non-finite heading state before storing an intent. */
    private static void validateIntent(SpaceShipIntent intent) {
        if (intent == null || !Double.isFinite(intent.power()) || intent.power() < 0 || intent.power() > 1 || !Double.isFinite(intent.desiredHeadingRadians()) || !Double.isFinite(intent.headingReferenceAngularVelocity())) {
            throw new IllegalArgumentException("Invalid spacecraft flight intent");
        }
    }

    /** Chooses the lowest connected player's request, defaulting to normal speed with no players. */
    private float effectiveTimeAcceleration() {
        if (timeAccelerationRequests.isEmpty()) {
            return DEFAULT_ACCELERATION;
        }
        float lowest = Float.POSITIVE_INFINITY;
        for (float requested : timeAccelerationRequests.values())
            lowest = Math.min(lowest, requested);
        return lowest;
    }

    /** Supplies the final prepared-force sample to shared entity snapshots on the server thread. */
    private void capturePreparedForces(double simulationSeconds) {
        snapshots.capturePreparedForces(simulation.getState(), intents, simulationSeconds);
        if (diagnosticRecorder != null) {
            diagnosticRecorder.recordPreparedForces(simulationSeconds, bodyById(diagnosticRecorder.trackedBodyId()));
        }
    }

    /** Starts, stops, and authorizes one local diagnostic recording request. */
    private void recordDiagnosticCapture(TransportEvent.Message message, GameState.Player player, DiagnosticCapturePacket request) {
        if (!(transport instanceof InProcessTransport)) {
            sendCaptureStatus(message.connectionId(), false, "Recording is available only in the local desktop development environment.", "");
            return;
        }
        if (request.action() == DiagnosticCapturePacket.Action.STOP) {
            if (diagnosticRecorder == null) {
                sendCaptureStatus(message.connectionId(), false, "No diagnostic recording is active.", "");
            } else if (diagnosticRecorderOwnerConnection != message.connectionId()) {
                sendCaptureStatus(message.connectionId(), false, "Only the client that started this recording can stop it.", diagnosticRecorder.relativePath());
            } else {
                String path = diagnosticRecorder.relativePath();
                String flushFailure = stopDiagnosticRecording("requested");
                String status = flushFailure == null ? "Diagnostic recording saved." : "Recording stopped, but the output could not be fully flushed: " + flushFailure;
                sendCaptureStatus(message.connectionId(), false, status, path);
            }
            return;
        }
        if (diagnosticRecorder != null) {
            sendCaptureStatus(message.connectionId(), false, "A diagnostic recording is already active.", diagnosticRecorder.relativePath());
            return;
        }
        PhysicalBody initialBody = request.target() == DiagnosticCapturePacket.Target.CONTROLLED_SPACECRAFT ? player.spacecraft().physicalBody : physicalBodyForTargetId(request.targetEntityId());
        if (initialBody == null) {
            sendCaptureStatus(message.connectionId(), false, "The selected target is no longer available.", "");
            return;
        }
        long initialBodyId = initialBody.getID();
        try {
            diagnosticRecorder = DiagnosticRecorder.open(request, player.id(), initialBodyId);
            diagnosticRecorderOwnerConnection = message.connectionId();
            SpaceShip initialShip = spacecraftForBody(initialBody);
            diagnosticRecorderReportedWreckBodyId = initialShip != null && initialShip.isWreck() ? initialBodyId : -1;
            bindRecorder(simulation);
            String status = initialShip != null && initialShip.isWreck() ? "Recording started on a wreck; follow mode will continue with its replacement." : "Recording started; capture continues until you stop it.";
            sendCaptureStatus(message.connectionId(), true, status, diagnosticRecorder.relativePath());
        } catch (IOException | IllegalArgumentException failure) {
            LOGGER.log(System.Logger.Level.WARNING, "Could not start diagnostic recording: {0}", failure.getMessage());
            sendCaptureStatus(message.connectionId(), false, "Could not start recording: " + failure.getMessage(), "");
        }
    }

    /** Samples the selected body once per authoritative server update, including paused updates. */
    private void recordDiagnosticUpdate(boolean paused) {
        DiagnosticRecorder recorder = diagnosticRecorder;
        if (recorder == null) return;
        PhysicalBody trackedBody = bodyById(recorder.trackedBodyId());
        SpaceShip trackedShip = spacecraftForBody(trackedBody);
        if (trackedShip != null && trackedShip.isWreck() && trackedBody.getID() != diagnosticRecorderReportedWreckBodyId) {
            recorder.recordShipDestroyed(trackedBody.getID(), trackedShip.getID(), simulation.getState().getSimulationSeconds());
            diagnosticRecorderReportedWreckBodyId = trackedBody.getID();
            sendCaptureStatus(diagnosticRecorderOwnerConnection, true, "Ship destroyed: SHIP #" + trackedShip.getID() + ". Recording continues.", recorder.relativePath());
        }
        recorder.recordUpdate(simulation.getState().getSimulationSeconds(), paused, trackedBody, simulation.getState());
        String failure = recorder.failureMessage();
        if (failure != null) {
            long owner = diagnosticRecorderOwnerConnection;
            String path = recorder.relativePath();
            stopDiagnosticRecording("writer failure");
            sendCaptureStatus(owner, false, "Recording stopped after an output error: " + failure, path);
        }
    }

    /** Updates a follow-mode capture after state replacement or player reassignment. */
    private void refreshRecorderTarget(String reason) {
        if (diagnosticRecorder == null || !diagnosticRecorder.followsControlledSpacecraft()) return;
        long ownerPlayerId = diagnosticRecorder.ownerPlayerId();
        for (GameState.Player player : simulation.getState().players) {
            if (player.id() == ownerPlayerId) {
                refreshRecorderTarget(player, reason);
                return;
            }
        }
        diagnosticRecorder.transitionTarget(-1, reason, simulation.getState().getSimulationSeconds());
    }

    private void refreshRecorderTarget(GameState.Player player, String reason) {
        if (diagnosticRecorder != null && diagnosticRecorder.followsControlledSpacecraft() && diagnosticRecorder.ownerPlayerId() == player.id()) {
            long oldBodyId = diagnosticRecorder.trackedBodyId();
            long newBodyId = player.spacecraft().physicalBody.getID();
            diagnosticRecorder.transitionTarget(newBodyId, reason, simulation.getState().getSimulationSeconds());
            if (oldBodyId != newBodyId) {
                diagnosticRecorderReportedWreckBodyId = player.spacecraft().isWreck() ? newBodyId : -1;
                sendCaptureStatus(diagnosticRecorderOwnerConnection, true, "New ship: SHIP #" + player.spacecraft().getID() + ". Recording continues.", diagnosticRecorder.relativePath());
            }
        }
    }

    private void bindRecorder(GameSimulation targetSimulation) {
        if (diagnosticRecorder == null) return;
        targetSimulation.setStructuralDamageTrace(diagnosticRecorder);
        RigidContactTrace contactTrace = diagnosticRecorder.contactTrace();
        if (contactTrace != null) targetSimulation.enableRigidContactTrace(contactTrace);
    }

    /** Stops and flushes the active local recording, if any. */
    public void stopDiagnosticRecording() {
        stopDiagnosticRecording("server stopped");
    }

    private String stopDiagnosticRecording(String reason) {
        if (diagnosticRecorder == null) return null;
        simulation.setStructuralDamageTrace(null);
        simulation.disableRigidContactTrace();
        DiagnosticRecorder closing = diagnosticRecorder;
        diagnosticRecorder = null;
        diagnosticRecorderOwnerConnection = -1;
        diagnosticRecorderReportedWreckBodyId = -1;
        try {
            closing.close(reason);
            return null;
        } catch (IOException failure) {
            LOGGER.log(System.Logger.Level.WARNING, "Could not flush diagnostic recording: {0}", failure.getMessage());
            return failure.getMessage() == null ? failure.getClass().getSimpleName() : failure.getMessage();
        }
    }

    private void sendCaptureStatus(long connectionId, boolean active, String message, String path) {
        if (!transport.send(connectionId, PacketSerializer.serialize(new DiagnosticCaptureStatusPacket(active, message, path)))) {
            LOGGER.log(System.Logger.Level.WARNING, "Could not queue diagnostic recording status for connection {0}", connectionId);
        }
    }

    private PhysicalBody bodyById(long bodyId) {
        if (bodyId < 0) return null;
        for (PhysicalBody body : simulation.getState().physics.bodies) {
            if (body.getID() == bodyId) return body;
        }
        return null;
    }

    /** Resolves the stable entity identity exposed by snapshots to its authoritative physical body. */
    private PhysicalBody physicalBodyForTargetId(long targetId) {
        if (targetId < 0) return null;
        GameState state = simulation.getState();
        for (SpaceShip ship : state.spacecraft) if (ship.getID() == targetId) return ship.physicalBody;
        for (StarSystem system : state.universe.starSystems) {
            for (CelestialBody body : system.bodies) if (body.getID() == targetId) return body.physicalBody;
        }
        for (Projectile projectile : state.projectiles) if (projectile.getID() == targetId) return projectile.getPhysicalBody();
        return bodyById(targetId);
    }

    private SpaceShip spacecraftForBody(PhysicalBody body) {
        if (body == null) return null;
        for (SpaceShip ship : simulation.getState().spacecraft) if (ship.physicalBody == body) return ship;
        return null;
    }

    /** Advances publication timing and measures snapshot generation, encoding, and queueing separately. */
    private void publishSnapshot(double secondsPerUpdate, float acceleration, long physicsNanos) {
        snapshotUpdate++;
        int physicsSteps = acceleration == 0 ? 0 : substeps;
        long start = System.nanoTime();
        if (!publicationDue(secondsPerUpdate)) {
            telemetry.finishTick(start, physicsSteps, physicsNanos, 0, 0, false);
            return;
        }
        WorldSnapshotPacket packet = createPublication(simulation, snapshots, intents, snapshotUpdate, acceleration, appliedSequences, simulationFault != null);
        long generated = System.nanoTime();
        String encoded = PacketSerializer.serialize(packet);
        long serialized = System.nanoTime();
        queuePublication(encoded);
        telemetry.finishTick(System.nanoTime(), physicsSteps, physicsNanos, generated - start, serialized - generated, true);
    }

    /** Accumulates unscaled Engine time so publication frequency remains independent of simulation acceleration. */
    private boolean publicationDue(double secondsPerUpdate) {
        if (connections.assignedConnectionCount() == 0 || publishForNewPeer) {
            publicationPhase = 0;
            publishForNewPeer = false;
            return connections.assignedConnectionCount() != 0;
        }
        // The Engine tick duration is unscaled, including when the game is paused.
        publicationPhase += secondsPerUpdate * snapshotHz;
        double elapsedPeriods = Math.floor(publicationPhase + 1e-9);
        if (elapsedPeriods == 0) {
            return false;
        }
        publicationPhase = Math.max(0, publicationPhase - elapsedPeriods);
        return true;
    }

    /** Builds one immutable complete snapshot and records its monotonic production timestamp. */
    private static WorldSnapshotPacket createPublication(GameSimulation simulation, SnapshotGenerator snapshots, Map<Long, SpaceShipIntent> intents, long update, float acceleration, Map<Long, Long> appliedSequences, boolean numericalFailurePaused) {
        long producedNanos = System.nanoTime();
        GameState state = simulation.getState();
        SnapshotContext context = new SnapshotContext(update, state.getSimulationSeconds(), acceleration, state.getEnvironment().getArgument(), numericalFailurePaused);
        snapshots.publish(state, intents, context, simulation.collisionDiagnostics());
        return new WorldSnapshotPacket(context, snapshots.snapshots(), appliedSequences, producedNanos);
    }

    /** Offers the encoded snapshot as replaceable per-peer state, never as a reliable gameplay message. */
    private void queuePublication(String payload) {
        try {
            // A transport peer may have connected since we drained events. Send only to assigned peers.
            transport.publishLatest(connections.assignedConnectionIds(), payload);
        } catch (IllegalArgumentException unsendable) {
            LOGGER.log(System.Logger.Level.WARNING, "Could not queue world snapshot: " + unsendable.getMessage());
        }
    }

    /** Allocates a unique control key and new spacecraft only after the connection is verified. */
    private void assignPlayer(long connectionId) {
        if (simulationFault != null) {
            LOGGER.log(System.Logger.Level.WARNING, "Rejected player assignment for connection {0} while the authoritative simulation is paused", connectionId);
            transport.disconnect(connectionId);
            return;
        }
        GameState state = simulation.getState();
        Set<Long> occupiedKeys = new HashSet<>();
        for (GameState.Player player : state.players)
            occupiedKeys.add(player.id());
        long controlKey = 1;
        while (occupiedKeys.contains(controlKey))
            controlKey++;
        GameState.Player player = GameInitializer.spawnPlayer(state, controlKey);
        connections.associatePlayer(connectionId, player);
        timeAccelerationRequests.put(player.id(), DEFAULT_ACCELERATION);
        try {
            if (sendAssignment(connectionId, player)) {
                LOGGER.log(System.Logger.Level.INFO, "Assigned player {0} and spacecraft {1} to connection {2}", player.getID(), player.spacecraft().getID(), connectionId);
                publishForNewPeer = true;
                return;
            }
        } catch (IllegalArgumentException failure) {
            LOGGER.log(System.Logger.Level.WARNING, "Could not queue player assignment for connection " + connectionId, failure);
        }
        forgetConnection(connectionId);
        transport.disconnect(connectionId);
    }

    /** Queues the persistent player and spacecraft identifiers for a verified peer. */
    private boolean sendAssignment(long connectionId, GameState.Player player) {
        return transport.send(connectionId, encodeAssignment(player));
    }

    /** Encodes only the identities needed for client-side spacecraft following and command routing. */
    private static String encodeAssignment(GameState.Player player) {
        return PacketSerializer.serialize(new PlayerAssignmentPacket(player.getID(), player.spacecraft().getID()));
    }

    /** Applies the standard disconnect reason when cleanup follows a failed assignment. */
    private void forgetConnection(long connectionId) {
        forgetConnection(connectionId, "connection removed");
    }

    /** Removes connection-owned commands and requests while retaining its player and spacecraft in the world. */
    private void forgetConnection(long connectionId, String reason) {
        if (diagnosticRecorder != null && diagnosticRecorderOwnerConnection == connectionId) {
            stopDiagnosticRecording("recording owner disconnected");
        }
        GameState.Player player = connections.removeConnection(connectionId);
        if (player == null) {
            LOGGER.log(System.Logger.Level.INFO, "Connection {0} disconnected: {1}", connectionId, reason);
            return;
        }
        probeTimes.remove(connectionId);
        acceptedSequences.remove(player.spacecraft().getID());
        appliedSequences.remove(player.spacecraft().getID());
        acceptedFireSequences.remove(player.spacecraft().getID());
        lastFireSimulationSeconds.remove(player.spacecraft().getID());
        lastFirePacketNanos.remove(connectionId);
        intents.remove(player.id());
        requiresTargetedIntents.remove(player.id());
        timeAccelerationRequests.remove(player.id());
        LOGGER.log(System.Logger.Level.INFO, "Connection {0} disconnected: {1}; player {2} and spacecraft retained", connectionId, reason, player.getID());
    }

    /** Adapts only the gameplay operations MessageHandler needs, keeping routing independent of ServerLoop. */
    private final class GameplayHandlerAdapter implements MessageHandler.GameplayHandlers {
        @Override
        public void assignPlayer(long connectionId) {
            ServerLoop.this.assignPlayer(connectionId);
        }

        @Override
        public void applyShipIntent(GameState.Player player, SpaceShipIntentPacket packet) {
            ServerLoop.this.applyShipIntent(player, packet);
        }

        @Override
        public void respawnPlayer(TransportEvent.Message message, GameState.Player player, RespawnRequestPacket packet) {
            ServerLoop.this.respawnPlayer(message, player, packet);
        }

        @Override
        public void applyTimeAcceleration(GameState.Player player, TimeAccelerationPacket packet, double secondsPerUpdate) {
            ServerLoop.this.applyTimeAcceleration(player, packet, secondsPerUpdate);
        }

        @Override
        public void fireProjectile(TransportEvent.Message message, GameState.Player player, FireProjectilePacket packet) {
            ServerLoop.this.fireProjectile(message, player, packet);
        }

        @Override
        public void replyToProbe(TransportEvent.Message message, PingPacket packet) {
            ServerLoop.this.replyToProbe(message, packet);
        }

        @Override
        public void recordDiagnosticCapture(TransportEvent.Message message, GameState.Player player, DiagnosticCapturePacket packet) {
            ServerLoop.this.recordDiagnosticCapture(message, player, packet);
        }
    }

    private static void noRender() {
    }

    enum LocalOperation {
        SAVE, OVERWRITE, LOAD
    }

    private record LocalCommand(SaveStorage storage, String filename, LocalOperation operation, CompletableFuture<Void> completion) {
    }

}
