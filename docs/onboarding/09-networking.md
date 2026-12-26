# 9. Networking and snapshots

[Book index](ARCHITECTURE_ONBOARDING.md) · [Previous: audio](08-audio.md) · [Next: time](10-time.md)

An authoritative server makes the final decision about world state. A transport moves bytes or equivalent payloads. A protocol describes what messages mean. The rules for placement and permission are SpaceFlight policy, even though the requests that invoke those rules are also wire records. The client is an observer of published world state and the owner of local presentation.

## Two transports, one application protocol

[`Transport`](../../shared/src/main/java/com/angellight/spacegame/network/transport/Transport.java) exposes asynchronous `send`, `publishLatest`, endpoint stats, event polling and disconnect/close. `QueuedTransport` owns the lock-protected peer map, monotonically allocated endpoint-local IDs, counters and a blocking input event queue. An ID exposed on the server is local to its endpoint. The session packet conveys the server-side owner ID to the client. A client's own endpoint connection ID is a routing token. Compare them only deliberately.

| Aspect | In-process | TCP |
| --- | --- | --- |
| Setup | `InProcessTransport.listen/connect` attaches paired links under a shared lock | `TcpTransport.listen` starts an accept worker; each peer has an independent reader and writer |
| Ordinary send | Validates strict UTF-8 and delivers a String message to the peer queue, with logical byte accounting | Validates/encodes then enqueues up to 256 reliable frames per peer; socket writer sends in FIFO order |
| Latest world | Replaces the previous unread publication for the peer in its inbound events | One replaceable pending frame per peer. Reliable frames take priority; in-flight or kernel-buffered bytes cannot be superseded |
| Lifecycle | Link close removes the partner and enqueues disconnect events | EOF, framing failures and I/O exceptions remove/close a link; closing listener wakes the accept worker, closing peer socket/outbox unblocks workers |

TCP is an ordered byte stream. It has no application message boundaries. [`PacketFraming`](../../shared/src/main/java/com/angellight/spacegame/network/transport/PacketFraming.java) adds `<packet>` and `</packet>` around strict UTF-8 text. It rejects embedded reserved markers when sending and invalid, nested, incomplete or oversized frames when receiving. Both launch modes use a 1 MiB default payload limit. The in-process endpoint still invokes validation. [`PacketSerializer`](../../shared/src/main/java/com/angellight/spacegame/network/PacketSerializer.java) binds `PacketType` to explicit codecs over the game's structured text format. Transport framing has no knowledge of game fields. The current TCP path has no compression or TLS layer. `spaceflight.tcpNoDelay` changes TCP configuration for comparison; default behavior leaves it off.

## Admission and identity

[`ConnectionManager`](../../server/src/main/java/com/angellight/spacegame/server/ConnectionManager.java) calls the process authentication. In application terms it verifies protocol compatibility and a timely echo of a fresh challenge. `beginHandshake` sends the random challenge and version 6, then blocks gameplay dispatch until `completeHandshake` accepts the response. Default timeout is ten seconds, measured with a local monotonic clock. A mismatched response/version, malformed response or expiry closes the connection. This is observer admission. There is no account credential, persistent principal, or encrypted channel in the shown path. Dedicated `ServerMain` binds to IPv4 loopback, and deployment infrastructure can provide a remote path separately.

Admission calls `ObserverHandler.authenticated`, which sends `ConstructionSession(generation, owner, firstUpdate, universe, orbitFrame, orbitPosition)`, stores a default 1× request for the peer and marks a first publication due. `ConstructionService` maintains strictly increasing per-peer edit sequences. World replacement changes generation, resets peer edit sequences and delivers new sessions. `firstUpdate` is a lower publication bound the client applies at a session transition. These are distinct fields: generation scopes edits and results, sequence orders one peer's construction commands, and update orders publications across the running server. No general per-input replay, acknowledgement or client prediction mechanism is exposed by the current construction flight path.

## Request and publication flow

```mermaid
sequenceDiagram
    participant U as Workshop on EDT
    participant T as Transport
    participant S as ServerLoop
    participant G as ConstructionService and world
    participant P as Client presentation
    U->>T: ClientLoop.send serialized Place
    T->>S: Message event at next server intake
    S->>S: Admission gate and gameplay decode
    S->>G: Apply with peer ID, generation and sequence
    G-->>S: ConstructionResult with new ID or failure
    S->>T: Ordinary result message
    S->>G: Advance GameSimulation if unpaused
    S->>T: If due, publish latest complete world
    T->>P: Poll result and newest valid snapshot
    P->>P: Resolve new ID, reconcile visuals and paint
```

[`MessageHandler.routeMessage`](../../server/src/main/java/com/angellight/spacegame/server/MessageHandler.java#L28) routes pending handshakes before gameplay, rejects unauthenticated traffic, and decodes admitted gameplay. Validation exceptions there are logged. Construction validations inside the service return ordinary results. Other active gameplay paths are time acceleration, optional assigned component throttle and ping. Result send can fail to queue; there's no retransmission or roll back of the edit based on that send. On a server step, lifecycle events are processed while draining, and message events are collected then dispatched. A disconnect processed in the same batch can remove admission before collected messages are handled.

`ServerLoop.publishSnapshot` increments its update tag each tick and builds one full publication for all admitted observers when due. It encodes on the server update thread, even when both endpoints are in one process. `ClientLoop.receivePublications` scans pending events, recognizes the quick update hint, filters against first-update and latest-applied values, decodes newest-first, and applies the newest usable snapshot. A malformed server payload that fails application decoding is ignored with diagnostics. A disconnect clears queued candidates and all current server-owned presentation, and the client shows status. A publication age of two seconds produces a stall report. A remote socket termination need not immediately present as a detectable local disconnect under all network faults.

## Data lifetimes and bandwidth

| Frequency or lifetime | Examples | How delivered or retained |
| --- | --- | --- |
| Static per process or installation | Packet codecs, presets, native library, default colors | Built in at both ends. |
| Infrequent world change | Entity definition geometry, mass and inertia, frame links, attachments, thruster bindings | Current full snapshots also carry definition/observation fields every publication. Saves represent durable definitions separately. |
| Frequent | Local and inertial pose, force and orbital diagnostics, time | Every published world snapshot. No spatial interest selection in this path. |
| Transient | Active throttle, command pending, logical publication age, buffer or probe clock | Commands and sampled observations, with some values only local to one side. |
| Session-specific | Handshake challenge, owner tags, control IDs, starting site, sequence and update floor | Welcome and connection state. Owner tags also appear in world construction observations. |

**Interpolation** renders between two known snapshots at a slightly delayed clock. **Extrapolation** estimates newer state from latest velocity. **Prediction** estimates the effects of unacknowledged local inputs and later reconciles. **Delta replication** sends changes relative to a known baseline. **Event replication** delivers discrete occurrences with their own order and lifetime. This revision applies complete snapshots directly; latest-only queuing and client coalescing reduce backlog, and neither synthesizes intermediate motion nor applies a world delta. The camera moves locally independently of this. A preview is an uncommitted local pose, separate from prediction of a committed server edit.

Sprint 5 measurements show roughly **41 KB/1.9 ms** at 12 bodies, **338 KB/8.2 ms** at 102, **1.66 MB/35.7 ms** at 502 and **3.30 MB/75.4 ms** at 1,002 for complete publish+encode. The larger fixtures exceed the launchers' 1 MiB configured limit before transport. The benchmark measured serialization outside the normal live send limit. The code path `publishLatest → PacketFraming.encode` throws for an oversized payload and `ServerLoop.update` has no publication-size recovery. That is a code-derived scaling boundary, and the exact triggering world depends on its data. [Construction lifecycle benchmarks](../SPRINT_5_INTERACTIVE_CONSTRUCTION.md#authoritative-edits-publication-and-disk-saves).

The earlier network report recorded about **1.18 MiB/s** at 30 Hz with one loopback Solar System client, and median input-to-paint of **31.5 ms** in that particular trial. Its matched command acknowledgement methodology belongs to that diagnostic version/fixture. Current construction uses results for discrete edits and no positive per-throttle acknowledgement. F3 reports current queue/arrival/decode/paint and RTT metrics, and snapshot age estimates use a ping-derived clock offset. Treat age as an estimate under path asymmetry. Higher publication cadence can cost more CPU and worsen tails. [Historical latency measurements](../NETWORK_LATENCY.md#measured-delivery-after-the-changes), [current diagnostics](../../client/src/main/java/com/angellight/spacegame/client/NetworkDiagnostics.java).
