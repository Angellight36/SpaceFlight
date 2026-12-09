package com.angellight.spacegame.network;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

import com.angellight.engine.Engine;
import com.angellight.spacegame.GameInitializer;
import com.angellight.spacegame.GameSimulation;
import com.angellight.spacegame.GameState;
import com.angellight.spacegame.network.transport.Transport;
import com.angellight.spacegame.network.transport.InProcessTransport;
import com.angellight.spacegame.network.transport.TransportEvent;
import com.angellight.spacegame.ship.SpaceShipIntent;
import com.angellight.spacegame.physics.CollisionResolutionException;
import com.angellight.spacegame.serialization.SaveStorage;
import com.angellight.spacegame.snapshot.SnapshotContext;
import com.angellight.spacegame.snapshot.SnapshotGenerator;
import com.angellight.spacegame.combat.StarterProjectileLauncher;

/** Owns the authoritative simulation and its transport associations on the server update thread. */
public final class ServerLoop implements Engine.SimulationUpdate {
    /** Shared gameplay subdivision default; desktop and dedicated entry points honor the same override. */
    public static final int DEFAULT_PHYSICS_SUBSTEPS = 10;
    /** Default authoritative publication frequency in hertz. */
    public static final int DEFAULT_SNAPSHOT_HZ = 30;
    /** Default wall-clock interval in milliseconds allowed for a client to complete protocol verification. */
    public static final long DEFAULT_HANDSHAKE_TIMEOUT_MILLIS = 10_000;
    private static final System.Logger LOGGER = System.getLogger(ServerLoop.class.getName());
    private static final float DEFAULT_ACCELERATION = 1;
    private GameSimulation simulation;
    private final Transport transport;
    private final int substeps;
    private final int snapshotHz;
    private final long handshakeTimeoutNanos;
    private final SecureRandom challengeRandom = new SecureRandom();
    private final Map<Long, GameState.Player> connectedPlayers = new HashMap<>();
    private final Map<Long, PendingHandshake> pendingHandshakes = new HashMap<>();
    private final Map<Long, SpaceShipIntent> intents = new HashMap<>();
    private final Set<Long> requiresTargetedIntents = new HashSet<>();
    private final Map<Long, Long> acceptedSequences = new HashMap<>();
    private final Map<Long, Long> appliedSequences = new HashMap<>();
    private final Map<Long, Long> acceptedFireSequences = new HashMap<>();
    private final Map<Long, Long> lastFirePacketNanos = new HashMap<>();
    private final Map<Long, Double> lastFireSimulationSeconds = new HashMap<>();
    private final Map<Long, Long> probeTimes = new HashMap<>();
    private final ServerTelemetry.Meter telemetry = new ServerTelemetry.Meter();
    private final Map<Long, Float> timeAccelerationRequests = new HashMap<>();
    private SnapshotGenerator snapshots = new SnapshotGenerator();
    private final ArrayDeque<LocalCommand> localCommands = new ArrayDeque<>();
    private boolean localCommandsClosed;
    private long snapshotUpdate;
    private double publicationPhase;
    private boolean publishForNewPeer;
    private long lastSlowPhysicsWarning;
    private CollisionResolutionException simulationFault;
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
        this(state, transport, substeps, snapshotHz, configuredHandshakeTimeoutMillis());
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

        verifyArgumentSanity(substeps, snapshotHz, handshakeTimeoutMillis);
        // Construct the runtime around the supplied authoritative state.
        simulation = new GameSimulation(state);
        simulation.enableCollisionDiagnostics();

        this.transport = Objects.requireNonNull(transport, "transport");
        this.substeps = substeps;
        telemetry.configure(substeps);
        this.snapshotHz = snapshotHz;
        handshakeTimeoutNanos = handshakeTimeoutMillis * 1_000_000L;
    }
    /** Validates positive runtime rates and a handshake timeout that can be converted to nanoseconds. */
    private void verifyArgumentSanity(int substeps, int snapshotHz, long handshakeTimeoutMillis) {
        if (substeps < 1) {
            throw new IllegalArgumentException("Server physics substeps must be positive");
        }
        if (snapshotHz < 1) {
            throw new IllegalArgumentException("Snapshot frequency must be positive");
        }
        if (handshakeTimeoutMillis < 1 || handshakeTimeoutMillis > Long.MAX_VALUE / 1_000_000L) {
            throw new IllegalArgumentException("Handshake timeout must be positive and finite in nanoseconds");
        }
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
        long timeout = Long.parseLong(System.getProperty("spaceflight.handshakeTimeoutMillis", Long.toString(DEFAULT_HANDSHAKE_TIMEOUT_MILLIS)));
        if (timeout < 1 || timeout > Long.MAX_VALUE / 1_000_000L) {
            throw new IllegalArgumentException("spaceflight.handshakeTimeoutMillis must be positive and finite");
        }
        return timeout;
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
            telemetry.finishTick(System.nanoTime(), 0, 0, 0, 0, false);
            return;
        }
        processMessages(secondsPerUpdate, messages);
        expireHandshakes();

        float timeAcceleration = effectiveTimeAcceleration();
        long physicsNanos = advanceSimulation(secondsPerUpdate, timeAcceleration);
        publishSnapshot(secondsPerUpdate, simulationFault == null ? timeAcceleration : 0, physicsNanos);
    }

    /** Applies a drained batch in arrival order before this update advances the simulation. */
    private void processMessages(double secondsPerUpdate, List<TransportEvent.Message> messages) {
        for (TransportEvent.Message message : messages)
            routeMessage(message, secondsPerUpdate);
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
        for (GameState.Player player : connectedPlayers.values())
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
                beginHandshake(connected.connectionId());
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

    /** {@return the authoritative state for callers on the server update thread} */
    public GameState getState() {
        return simulation.getState();
    }

    /** Queues a local save/load request for the server thread and completes it with its result. */
    synchronized CompletableFuture<Void> enqueueLocal(SaveStorage storage, String filename, LocalOperation operation) {
        var completion = new CompletableFuture<Void>();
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
        }
        else {
            command.storage().saveNew(command.filename(), getState());
        }
        command.completion().complete(null);
        return false;
    }

    /** Validates, publishes, then installs a loaded state while the authoritative update thread is paused at its boundary. */
    private void installLocalState(GameState state) throws IOException {
        if (connectedPlayers.size() != 1) {
            throw new IOException("A local player must be connected to load a save");
        }
        var connection = connectedPlayers.entrySet().iterator().next();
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
        connection.setValue(player);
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
        return Optional.ofNullable(connectedPlayers.get(connectionId));
    }

    /** Selects the connection-state route before the message reaches a packet handler. */
    private void routeMessage(TransportEvent.Message message, double secondsPerUpdate) {
        PendingHandshake pending = pendingHandshakes.get(message.connectionId());
        GameState.Player player = connectedPlayers.get(message.connectionId());
        switch (determineMessageRoute(pending, player)) {
            case HANDSHAKE -> completeHandshake(message, pending);
            case UNASSIGNED -> rejectUnassignedConnection(message);
            case PAUSED -> applyPausedGameplay(message);
            case GAMEPLAY -> dispatchGameplay(message, player, secondsPerUpdate);
        }
    }

    /** Retains handshake, assignment, fault, then normal gameplay priority. */
    private MessageRoute determineMessageRoute(PendingHandshake pending, GameState.Player player) {
        if (pending != null) return MessageRoute.HANDSHAKE;
        if (player == null) return MessageRoute.UNASSIGNED;
        if (simulationFault != null) return MessageRoute.PAUSED;
        return MessageRoute.GAMEPLAY;
    }

    /** Disconnects messages that arrive before a connection has an active player assignment. */
    private void rejectUnassignedConnection(TransportEvent.Message message) {
        LOGGER.log(System.Logger.Level.WARNING, "Rejected packet from unassigned connection {0}", message.connectionId());
        transport.disconnect(message.connectionId());
    }

    /** Decodes and dispatches one authorized client gameplay request. */
    private void dispatchGameplay(TransportEvent.Message message, GameState.Player player, double secondsPerUpdate) {
        try {
            GameplayPacket<?> packet = PacketSerializer.deserializeGameplay(message.payload());
            switch (packet.getType()) {
                case SHIP_INTENT -> applyShipIntent(player, (SpaceShipIntentPacket) packet);
                case RESPAWN_REQUEST -> respawnPlayer(message, player, (RespawnRequestPacket) packet);
                case TIME_ACCELERATION -> applyTimeAcceleration(player, (TimeAccelerationPacket) packet, secondsPerUpdate);
                case FIRE_PROJECTILE -> fireProjectile(message, player, (FireProjectilePacket) packet);
                case PING -> replyToProbe(message, (PingPacket) packet);
                default -> throw new IllegalArgumentException("No gameplay handler for packet type " + packet.getType());
            }
        } catch (IllegalArgumentException invalid) {
            LOGGER.log(System.Logger.Level.WARNING, "Rejected gameplay packet from connection {0}: {1}", message.connectionId(), invalid.getMessage());
        }
    }

    /** Keeps latency probes available while refusing all gameplay changes during a numerical pause. */
    private void applyPausedGameplay(TransportEvent.Message message) {
        try {
            GameplayPacket<?> packet = PacketSerializer.deserializeGameplay(message.payload());
            switch (packet.getType()) {
                case PING -> replyToProbe(message, (PingPacket) packet);
                default -> { }
            }
        } catch (IllegalArgumentException invalid) {
            LOGGER.log(System.Logger.Level.WARNING, "Rejected gameplay packet while simulation is paused: {0}", invalid.getMessage());
        }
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
        }
        else {
            publishForNewPeer = true;
        }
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

    /** Verifies receipt time, protocol, and challenge before allocating a player or spacecraft. */
    private void completeHandshake(TransportEvent.Message message, PendingHandshake pending) {
        long connectionId = message.connectionId();
        // A timely response may wait behind a long physics tick. Network receipt,
        // rather than eventual simulation-thread dispatch, defines the deadline.
        if (message.receivedNanos() - pending.startedNanos() >= handshakeTimeoutNanos) {
            rejectHandshake(connectionId, "timed out before a valid response arrived");
            transport.disconnect(connectionId);
            return;
        }
        try {
            Packet<?> packet = PacketSerializer.deserialize(message.payload());
            if (!(packet instanceof HandshakeResponsePacket response)) {
                rejectHandshake(connectionId, "expected a handshake response");
                transport.disconnect(connectionId);
                return;
            }
            if (response.protocolVersion() != HandshakeChallengePacket.PROTOCOL_VERSION) {
                rejectHandshake(connectionId, "incompatible protocol version " + response.protocolVersion());
                transport.disconnect(connectionId);
                return;
            }
            if (!MessageDigest.isEqual(pending.challenge().getBytes(StandardCharsets.US_ASCII), response.challenge().getBytes(StandardCharsets.US_ASCII))) {
                rejectHandshake(connectionId, "challenge did not match");
                transport.disconnect(connectionId);
                return;
            }
            pendingHandshakes.remove(connectionId);
            LOGGER.log(System.Logger.Level.INFO, "Handshake succeeded for connection {0} using protocol {1}", connectionId, response.protocolVersion());
            assignPlayer(connectionId);
        } catch (IllegalArgumentException invalid) {
            rejectHandshake(connectionId, "malformed response: " + invalid.getMessage());
            transport.disconnect(connectionId);
        }
    }

    /** Disconnects pending peers whose challenge response missed its monotonic-clock deadline. */
    private void expireHandshakes() {
        long now = System.nanoTime();
        List<Long> expired = new ArrayList<>();
        for (Map.Entry<Long, PendingHandshake> entry : pendingHandshakes.entrySet()) {
            if (now - entry.getValue().startedNanos() >= handshakeTimeoutNanos) {
                expired.add(entry.getKey());
            }
        }
        for (long connectionId : expired) {
            rejectHandshake(connectionId, "handshake timed out before a response arrived");
            transport.disconnect(connectionId);
        }
    }

    /** Removes pending handshake state and records the reason before the caller disconnects the peer. */
    private void rejectHandshake(long connectionId, String reason) {
        pendingHandshakes.remove(connectionId);
        LOGGER.log(System.Logger.Level.WARNING, "Handshake rejected for connection {0}: {1}", connectionId, reason);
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
        if (connectedPlayers.isEmpty() || publishForNewPeer) {
            publicationPhase = 0;
            publishForNewPeer = false;
            return !connectedPlayers.isEmpty();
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
            transport.publishLatest(connectedPlayers.keySet(), payload);
        } catch (IllegalArgumentException unsendable) {
            LOGGER.log(System.Logger.Level.WARNING, "Could not queue world snapshot: " + unsendable.getMessage());
        }
    }

    /** Creates one random challenge for a newly connected peer without allocating gameplay entities. */
    private void beginHandshake(long connectionId) {
        if (connectedPlayers.containsKey(connectionId) || pendingHandshakes.containsKey(connectionId)) {
            return;
        }
        LOGGER.log(System.Logger.Level.INFO, "Connection {0} established; awaiting handshake", connectionId);
        byte[] bytes = new byte[32];
        challengeRandom.nextBytes(bytes);
        String challenge = HexFormat.of().formatHex(bytes);
        pendingHandshakes.put(connectionId, new PendingHandshake(challenge, System.nanoTime()));
        HandshakeChallengePacket packet = new HandshakeChallengePacket(challenge, HandshakeChallengePacket.PROTOCOL_VERSION);
        if (!transport.send(connectionId, PacketSerializer.serialize(packet))) {
            rejectHandshake(connectionId, "could not queue challenge");
            transport.disconnect(connectionId);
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
        connectedPlayers.put(connectionId, player);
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
        pendingHandshakes.remove(connectionId);
        GameState.Player player = connectedPlayers.remove(connectionId);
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

    private static void noRender() {
    }

    private enum MessageRoute {
        HANDSHAKE,
        UNASSIGNED,
        PAUSED,
        GAMEPLAY
    }

    enum LocalOperation {
        SAVE, OVERWRITE, LOAD
    }

    private record LocalCommand(SaveStorage storage, String filename, LocalOperation operation, CompletableFuture<Void> completion) {
    }

    private record PendingHandshake(String challenge, long startedNanos) {
    }
}
