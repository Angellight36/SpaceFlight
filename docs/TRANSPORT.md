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
    ServerLoop loop = new ServerLoop(state, server, ServerLoop.configuredPhysicsSubsteps());
    loop.configure(engine, 240);
    engine.run();
}
```

Each new connection receives a `HANDSHAKE_CHALLENGE` containing a random
256-bit challenge and protocol version 6. The matching `HANDSHAKE_RESPONSE`
must arrive within 10 seconds by default. The timeout can be configured with
`-Dspaceflight.handshakeTimeoutMillis=15000`. Protocol verification does not
authenticate a user identity.

An authenticated sandbox connection receives a construction session with the
world generation, universe frame and optional planet-relative orbit site.
Clients send sequenced construction requests for placement, relocation, removal,
point links, thruster configuration and throttle. The server validates each
request before editing the world and returns a construction result for edits.
Direct and channel throttle are scoped to components assigned to the requesting
session. Disconnecting clears its active throttle.

Time acceleration is the lowest connected client's request. A request of 0
pauses physics while message handling and publication continue. Complete
snapshots are published at 30 Hz by default and include local component
geometry and authoritative poses.

## Multiplayer desktop client

Launch the TCP client against an existing server:

```powershell
.\connect.ps1 -ServerHost localhost -Port 25565
```

Press F2 for construction mode. The CPU renderer picks published geometry, and
the same edit requests are sent from the TCP and in-process clients. See the
[construction controls](C:\Users\antho\.codex\worktrees\construction3d\SpaceFlight\docs\FLIGHT_CONTROLS.md) and
[Windows deployment](C:\Users\antho\.codex\worktrees\construction3d\SpaceFlight\docs\MULTIPLAYER_DEPLOYMENT.md).

## In-process single-player

The desktop launcher starts an independent server scheduler and a desktop
client. Both endpoints exchange the same packets and snapshots as TCP.

The Save games panel queues local operations at simulation boundaries. Saving
includes physical constructions and persistent thruster bindings. Loading
replaces the world, advances its generation and sends a fresh session to each
connection. Saved construction parts are assigned to the first local session.
The remote client does not expose local-host save operations.

## Integration verification

The multiplayer integration tests exercise independent client input, component
assignment, snapshot presentation and disconnect cleanup. The server control
tests check authorization, component type and throttle validation. Desktop
smoke checks and longer network sessions remain useful for evaluating latency
and rendering on the target machine.
