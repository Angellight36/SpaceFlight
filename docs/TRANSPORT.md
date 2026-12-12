# SpaceFlight transport

The transport exchanges strings. It can carry the output of `PacketSerializer`
or any other UTF-8 text that satisfies the frame rules. Applications choose
when to serialize, interpret, and act on a payload.

## Open an endpoint

```java
InetSocketAddress bind = new InetSocketAddress(InetAddress.getLoopbackAddress(), 0);
try (TcpTransport server = TcpTransport.listen(bind, TransportOptions.DEFAULT);
     Transport client = TcpTransport.connect(server.localAddress(), TransportOptions.DEFAULT)) {
    // Poll both endpoints for Connected events before sending.
}
```

The bind address determines where the server listens. Port zero selects a free
port. A TCP client has one persistent connection. A listener accepts multiple
peers and remains open when one disconnects.

Use `InProcessTransport.listen(options)` and `server.connect()` for local
connections. Both backends expose the same `Transport` API. In-process delivery
queues the event directly at the destination, with the same payload validation.

## Send, receive, and close

| API | Behavior |
| --- | --- |
| `pollEvent()` | Retrieves the next queued event, or returns null immediately. |
| `pollEvent(timeout, unit)` | Waits up to the specified time for an event. |
| `send(id, payload)` | Queues a payload for one peer. Returns false if the peer is absent or its TCP outbox is full. |
| `broadcast(payload)` | Tries each connected peer and returns the number of queues that accepted the message. |
| `publishLatest(ids, payload)` | Offers one encoded publication to the specified peers. Each peer has one replaceable pending publication. |
| `disconnect(id)` | Closes one peer and returns whether it was connected. |
| `statistics()` | Samples framed byte counters, current and peak queue depth, and TCP buffer and writer measurements. |
| `close()` | Stops acceptance and closes the endpoint's peers. Queued events remain available to drain. |

Events are `Connected`, `Message`, `Disconnected`, and `ListenerFailure`.
Connection IDs are assigned by the endpoint and are never reused within it.
The two ends of a connection can assign different IDs. A peer's connected
event precedes its messages and its disconnected event comes last.
`Message` carries the payload's UTF-8 length and its receipt timestamp on the
destination endpoint's monotonic clock.
`ListenerFailure` reports an unexpected accept error and closes the endpoint.

Event and outbound queues are thread-safe. Each TCP peer keeps a FIFO of up to
256 accepted reliable messages and one separate replaceable publication.
Reliable packets keep their relative order and take priority at the next
write boundary. An in-flight frame stays intact. New publications replace the
older waiting publication for that peer. Local transport removes an older
replaceable event from the peer's inbox before enqueueing the replacement.
Closing a connection discards its unsent messages. A successful reliable send
indicates queue acceptance. The event queue is unbounded, so the consumer
should drain it regularly.

## Wire framing

TCP writes `<packet>`, the UTF-8 payload, then `</packet>`, without padding or
line separators. The byte limit excludes the markers and defaults to 1 MiB.
Both markers are reserved inside payload text. An empty payload is valid.
Frame delimiters and multibyte characters can span reads, and a read can
contain several frames.

Outgoing text with a marker, invalid Unicode, or excessive byte length is
rejected before enqueueing. Invalid UTF-8, unexpected bytes between frames,
nested opening markers, incomplete frames, and oversized inbound payloads
disconnect the offending peer. Enable full outgoing and incoming payload logs
with `new TransportOptions(maxPayloadBytes, true)`.

## Authoritative server loop

`GameInitializer.createWorld(environment)` generates a world with no local
player. Pass that state, or an existing state, to `ServerLoop`. Transport
workers queue events. The server update thread consumes them before advancing
physics. The caller owns the transport and Engine lifetimes.

```java
GameState state = GameInitializer.createWorld(SimulationEnvironment.SOLAR_SYSTEM);
try (TcpTransport server = TcpTransport.listen(bind, TransportOptions.DEFAULT)) {
    Engine engine = new Engine();
    ServerLoop loop = new ServerLoop(state, server, 100);
    loop.configure(engine, 240);
    engine.run();
}
```

Each new connection first receives a `HANDSHAKE_CHALLENGE` containing a random
256-bit challenge and the protocol version. It must return the matching
`HANDSHAKE_RESPONSE` before the server creates a player or spacecraft. The
current protocol version is 3. Malformed, unexpected, mismatched and
incompatible responses are rejected, and incomplete handshakes expire after 10
seconds. Configure the deadline for desktop and dedicated servers with
`-Dspaceflight.handshakeTimeoutMillis=15000`; the value must be positive and is
measured from the server's monotonic clock. This prevents ordinary TCP scans
and unrelated traffic from creating gameplay entities, but it is not user
authentication.

Only verified connections receive assignments or world snapshots and may
submit gameplay packets. After verification, spawn starts at the usual surface
point or the origin, then moves outward along the X axis if the spot is
occupied. The assignment packet contains the persistent player and spacecraft
IDs. The simulation still uses the player's state-local control key for
intent lookup. Disconnecting removes the connection and clears its intent,
while the player and craft stay registered and continue to simulate. A
reconnection creates a new player.

After processing connection events, the server applies gameplay packets only
for assigned peers. Ship intent stays active until replaced or disconnected.
Time acceleration is the lowest connected player's request. Each new player
starts at 1×, and an empty server also runs at 1×. A request of 0× pauses
physics while the server continues processing messages. Invalid values,
malformed payloads and server-only packet types leave the last accepted
request and intent unchanged.

The server publishes complete world snapshots at 30 Hz by default, using
unscaled scheduler tick durations. The rate is configurable independently of
the scheduler and physics steps. Paused worlds continue publishing, and
assignment and local load trigger an immediate observation. Each publication
is serialized and encoded once for all assigned peers.

Numbered ship intents put the last sequence applied by physics into the
publication, keyed by spacecraft identity. The server answers client probes
with a pong containing recent measurements. Pongs use the reliable queue, and
can wait for an in-flight frame or socket backpressure. See
[network latency diagnostics](NETWORK_LATENCY.md).

## Multiplayer desktop client

From the project directory, launch the TCP client against an existing server:

```powershell
.\connect.ps1 -ServerHost localhost -Port 25565
```

See [Windows deployment](MULTIPLAYER_DEPLOYMENT.md) for the dedicated server,
the default tunnel endpoint and the PSMUX workflow.

`ClientLoop` drains queued packets during the desktop update and applies the
newest complete world snapshot from its server. A canonical header supplies the
update number so the client can skip obsolete snapshots before deserializing
their entities. It falls back to another candidate when the newest fails to
decode. The latest applied publication
and persistent assignment are available through `getLatestSnapshot()` and
`getAssignment()` on the desktop thread. Disconnecting clears both and
removes the remote visuals.

`SnapshotPresentation` reuses Engine positions and SpaceFlight renderables.
It updates the same compatible visual for a persistent ID and removes visuals
absent from a new publication. It creates no simulation entities. The camera
follows the visual matching the assigned spacecraft ID when it appears and
keeps the same live Engine follow bounds as snapshots move it. For known
environments, the first publication sets the existing environment's initial zoom.

The existing ship controls send heading and time requests to the server.
The captured screen displacement is transformed by the camera orientation at
press time, then sent as normalized thrust power and a world heading target.
The client does not calculate engine forces or inspect ship position to form
the gesture. The server applies its PD controller and bounded mounted-thruster
allocation. Releasing thrust sends a zero intent. Projectile requests are also
supported in protocol version 3; clients send only their assigned craft ID and
a sequence number, while the server chooses all launch parameters. Earlier
clients are rejected by the handshake. The client queues
changed requests and retries a request if the outgoing queue could not accept it.

Use the existing drag, camera, grid, orbit, and bracket controls. The physics
HUD shows the local time request beside the authoritative server multiplier.
The inspection panel, HUD, and orbit overlay draw from the same received
publication, with the assigned craft selected initially. Screen UI and
camera controls stay local. Save and load remain on the authoritative side.

## In-process single-player

The usual desktop launcher starts an independent Engine scheduler for
`ServerLoop` and a desktop Engine for `ClientLoop`. Their endpoints exchange
the same serialized gameplay packets and complete snapshots as TCP. The
client window closes both endpoints and stops the server scheduler.

The App module's Save games panel sends requests through `LocalSaves`, a local queue
accessible only to the in-process server. File reads, serialization and
state replacement run between simulation advances on the server thread.
Save listing stays local to the panel. The desktop can continue to draw
while the server is reading or writing the file.

A successful load reuses the saved player with the current control key when
available, otherwise the first saved player. A playerless save receives one
new craft. The server clears old intents and requests, reissues the assignment
and queues the replacement snapshot before resuming physics. The client
suspends outgoing requests while a load is pending, clears held gestures and
refreshes the world and inspection selection on reassignment. A load result
is reported after the server installs the state. The local time preference
can be sent again after the server publishes the new world.

## Integration verification

`MultiplayerIntegrationTest` runs two independent loopback TCP connections
against a scheduled `ServerLoop`. It compares complete publications, drives
client controls on the desktop event thread, and checks assignments, held and
released thrust, pause and resume, disconnect cleanup, and the remaining
client's continued control. It also checks camera tracking and inspection,
paints the HUD and orbital overlay, and opens two native client windows in
the desktop-enabled suite.

`LocalSavesTest` and `SaveLoadPanelTest` cover the in-process controls and
desktop file operations, including repeat loads and a reload with thrust held.
`InspectionDesktopTest` checks that closing the local window stops its server
scheduler. The standalone headless launcher can be smoke-tested with:

```powershell
.\gradlew.bat runHeadless --args="--environment=empty-space --duration=0.03125 --substeps=2"
```

These checks exercise loopback networking and synthesized input. Physical
input and focus switching between windows, and play on separate machines
under real network latency, remain manual checks. TCP sends full snapshots
without interpolation, and reconnecting assigns a new spacecraft.
