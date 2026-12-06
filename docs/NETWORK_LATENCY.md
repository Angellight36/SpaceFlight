# Multiplayer latency diagnostics

Press **F3** in a SpaceFlight client to show the network HUD and send one probe
per second. The HUD works with in-process single-player and TCP. Use matching
builds for the full panel. A server that predates the diagnostics can still
publish snapshots, but it cannot respond to the new probes or acknowledge
numbered intents.

## What is measured

| Reading | Boundaries |
| --- | --- |
| Application RTT | Client queues a ping → client transport receives the full pong frame. The server answers on its simulation thread before advancing physics. |
| Input to authoritative snapshot | Client samples a changed intent → transport receipt of the newest usable snapshot the client decoded that acknowledges that intent. The server acknowledges after physics advances with the command. A paused server waits until it advances again. |
| Input to presentation | Same input sample → first completed world paint using an applied snapshot with that acknowledgement. This ends in the game paint callback. Monitor scanout and device-to-tick time are outside the measurement. |
| Server TPS and substeps/s | Actual completed scheduler ticks and executed physics substeps in a wall-clock window. Physics time includes force sampling at the final substep. Snapshot generation and text serialization have separate timings. |
| Client FPS and arrivals/s | Actual paint callbacks and transport arrival spacing for decoded snapshot frames. Application, decode, dispatch wait and snapshots skipped by client coalescing are shown separately. |
| Throughput and buffers | Framed application bytes received or flushed per second, including packet markers. In-process bytes are logical transfer sizes. The HUD reports current incoming and outgoing depths, observed peaks, outbox rejection count, and the most recent writer queue and write/flush timings. TCP buffer values are socket capacities. |
| Snapshot delivery | Actual publications/s, arrivals/s and decoded/s, skip count, and the writer's last queue delay for a snapshot. The server reports a cumulative count of pending publications superseded across peers. |
| Snapshot age | Paint time minus estimated server publication time. The client aligns the server's monotonic clock using the midpoint of its lowest recent ping RTT. Asymmetric delay can bias this estimate. The client separately reports time since local receipt. |

Timing uses a monotonic clock on each endpoint. The client compares timestamps
only on its own clock. The server publishes elapsed durations and counters in
pong responses. Per-stage work on the server is averaged over a wall-clock
window. The HUD reports the last matched acknowledgement, so an old value can
remain visible if input is held steady or the corresponding snapshot is missed.
A command superseded in the same simulation tick receives no false timing
sample. When a newer acknowledgement supersedes an older snapshot, only the
newest usable snapshot contributes timing. Paint latency requires an applied snapshot.

## Standalone echo through the existing tunnel

Run the echo server on `friend-server` only while port 25565 is free. The
script binds IPv4 loopback exclusively, refuses an occupied port, and exits
after the requested connections or an idle accept timeout. It leaves the
SSH tunnel and other services alone. The scripts use their own bounded
length-prefixed echo protocol and must be run together.

```powershell
# On friend-server, from the directory containing the script
.\echo-server.ps1 -Connections 3

# Locally, against the existing public tunnel
32, 16384, 32768 | ForEach-Object {
    .\echo-client.ps1 -PayloadBytes $_ -Requests 100 -RequestsPerSecond 60
}
```

For a loopback baseline, set both scripts to an unused port and pass
`-ServerHost 127.0.0.1` to the client. For a TCP_NODELAY comparison, repeat with
`-NoDelay` on both scripts. `-RequestsPerSecond 0` sends the next request after
the previous response without pacing. The client uses one persistent connection
per invocation and at most one outstanding request. It reports achieved
frequency, connection time, minimum, median, average, maximum and 95th
percentile RTT. Jitter is the mean absolute difference between consecutive RTTs.

## Repeatable SpaceFlight comparison

The probe uses the production client and server with 240 configured server
ticks/s, the desktop default from `ServerLoop.DEFAULT_PHYSICS_SUBSTEPS` (10 at
present), and a fresh Solar System. Historical measurements below used 1,000
substeps per tick; rerun the probe for measurements of the current default. The probe's
off-screen client aims for 240 updates and 60 paints per second and creates
one mouse intent change every 100 ms. It discards the first two seconds and
reports per-window metrics and matched latency percentiles.

```powershell
.\gradlew.bat probeNetworkLatency --args="in-process 8"
.\gradlew.bat probeNetworkLatency -PsnapshotHz=20 --args="local-tcp 8"
.\gradlew.bat probeNetworkLatency -PsnapshotHz=30 --args="local-tcp 8"
.\gradlew.bat probeNetworkLatency -PsnapshotHz=60 --args="local-tcp 8"
.\gradlew.bat probeNetworkLatency -PsnapshotHz=240 --args="local-tcp 8"
.\gradlew.bat probeNetworkLatency --args="angellight.ddns.net 25565 8"
.\gradlew.bat auditSnapshotPayload
```

A remote probe joins as a normal player and moves its assigned ship. Use a
temporary or test world when running it. On a dedicated server, set
`SnapshotHz` in `server.psd1`, pass `-SnapshotHz` to the Windows launcher,
or set the Java option `-Dspaceflight.snapshotHz=30`. This property also
applies to the local desktop server. The default is 30 Hz, sampled at
simulation tick boundaries, including paused ticks. Join and local load can
publish immediately outside the normal cadence.

To compare TCP_NODELAY on deployed
Java endpoints, set their JVM option `-Dspaceflight.tcpNoDelay=true` before
starting them. The default remains off. This setting affects SpaceFlight's
sockets, while the tunnel has its own TCP connections.

## Prior 240 Hz FIFO baseline

Each echo row used 100 requests on a persistent connection. Milliseconds are
shown for all latency columns. The largest sample, 41 KiB, matches the observed
40.6–42.3 KiB Solar System publications.

| Path | Payload | NODELAY | Min | Median | Mean | Max | p95 | Jitter |
| --- | ---: | --- | ---: | ---: | ---: | ---: | ---: | ---: |
| Loopback | 32 B | Off | 0.54 | 0.75 | 1.07 | 14.93 | 1.17 | 0.58 |
| Loopback | 32 KiB | Off | 0.35 | 0.68 | 0.74 | 3.13 | 0.95 | 0.19 |
| Tunnel | 32 B | Off | 49.82 | 64.88 | 72.92 | 156.24 | 108.49 | 14.86 |
| Tunnel | 16 KiB | Off | 74.41 | 78.97 | 82.76 | 195.16 | 104.49 | 6.48 |
| Tunnel | 32 KiB | Off | 76.65 | 83.64 | 87.23 | 168.68 | 99.06 | 8.31 |
| Tunnel | 41 KiB | Off | 75.91 | 84.04 | 89.59 | 274.99 | 114.50 | 7.61 |
| Tunnel | 32 B | On | 50.52 | 62.62 | 69.73 | 110.18 | 93.44 | 10.21 |
| Tunnel | 16 KiB | On | 73.52 | 78.45 | 80.78 | 121.01 | 91.06 | 5.57 |
| Tunnel | 32 KiB | On | 75.28 | 80.83 | 84.28 | 130.38 | 110.00 | 8.42 |

The echo always waits for the previous reply. With 60 requests/s configured,
the tunnel completed roughly 11–14 requests/s and the Windows loopback run
roughly 32/s. The loopback cadence includes Windows sleep granularity between
requests. Echo RTT excludes the wait between requests. TCP establishment was
27–39 ms in the warmed tunnel runs and higher on the first call in a process.
The handshake alone does not capture a complete request/reply through the tunnel.

### SpaceFlight trials

The trials used one player and the same Solar System setup. Values are
median / p95 in milliseconds. The paced off-screen client is reproducible but
has its own CPU load and scheduling. Tail percentiles from eight pings and
short input runs are indicative.

| Mode | Application RTT | Input to snapshot | Input to paint |
| --- | ---: | ---: | ---: |
| In-process | 5.1 / 8.9 | 4.7 / 12.7 | 29.4 / 48.0 |
| Loopback TCP, NODELAY off | 3.2 / 14.8 | 6.1 / 14.9 | 47.2 / 163.2 |
| Loopback TCP, NODELAY on | 3.0 / 10.2 | 6.6 / 18.3 | 44.8 / 117.9 |
| Tunnel, congested trial, NODELAY off | — | 2,192 / 2,901 | 2,237 / 2,923 |
| Tunnel, higher-throughput trial, NODELAY off | 96.0 / 186.3 | 96.2 / 212.8 | 114.5 / 211.6 |
| Tunnel, congested trial, NODELAY on | 2,433 / 3,537 | 2,483 / 3,132 | 2,504 / 3,149 |

The congested trial exposed and led to a fix for a probe bookkeeping defect
that discarded pongs after sending a newer ping. Intent acknowledgements used
independent sequence tracking, so their receipt and paint samples remain valid.

### Baseline stage findings

- **Baseline path.** Standalone matched-size echo already took about 84 ms
  median. In the higher-throughput SpaceFlight trial, about 240 snapshots/s
  reached the client and the median acknowledged input took 96 ms to arrive
  and 115 ms to paint.
- **Outbound backlog.** At about 41 KiB per snapshot, 240 publications/s
  offer about 9.5 MiB/s per connected client, before TCP or tunnel overhead.
  In the congested trial, the server kept up with roughly 242 ticks/s and
  242,000 substeps/s while the client received roughly 106–163 snapshots/s.
  An in-band server sample showed 111 messages queued and a recent message
  waiting 411 ms before its write. Input latency reached three seconds as
  samples aged. The server's FIFO keeps up to 256 outgoing messages per peer.
  A newer snapshot, acknowledgement, or pong can wait behind old snapshots.
  With NODELAY on during another congested run, the peak reached all 256
  entries and one sample reported a 2.47 s writer queue wait. Later samples
  reported over 700 rejected sends while the server stayed near 240 TPS.
  A full queue can reject pongs along with other outgoing traffic, so a
  missing reading during congestion is possible.
- **Server and client work.** On the remote host, the sampled physics updates
  took about 0.6–0.8 ms, snapshot generation 0.01–0.21 ms, and text serialization
  0.4–1.0 ms. The server dispatched probes after roughly 0.5–6 ms in the
  higher-throughput trial. In a typical healthy sample the client decoded a
  snapshot in 1.2–1.5 ms, waited roughly 5–10 ms in its input/dispatch path,
  and applied it in about 0.02–0.04 ms. It regularly applied 50–69 snapshots/s
  while receiving about 240/s. The current client decodes the full text of
  superseded snapshots, which adds CPU load and can stall painting when the
  incoming queue arrives in bursts.
- **TCP and scheduling.** Both SpaceFlight endpoints reported 64 KiB socket
  send and receive buffers. There is one reader and one writer thread per TCP
  peer. The writer flushes each framed message through a buffered stream.
  Write/flush completion only shows local socket acceptance. Short writes
  sometimes followed hundreds of milliseconds in the writer FIFO.
  TCP_NODELAY changed the standalone medians by a few milliseconds and did
  not consistently improve tail latency. The short local application runs
  showed overlapping acknowledgement latency. NODELAY on both SpaceFlight
  endpoints did not prevent saturation in the separate remote trial.
  Scheduling and network variability limit what these runs can attribute to Nagle.

## Measured delivery after the changes

Each trial used a fresh Solar System and a paced off-screen client, with TCP_NODELAY
off. Rates and stage costs are representative medians of short sampling
windows after the first report. Paint p95 covers matched input samples. RTT
medians typically contain six probes. The two loopback runs at 240 Hz
varied substantially, including server and desktop contention.

| Mode | Hz target | Published/s | Client MiB/s | RTT median | Input to snapshot median | Input to paint median / p95 |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| In-process | 30 | 29.6 | 1.19 logical | 2.1 ms | 17.4 ms | 44.3 / 73.7 ms |
| Loopback TCP | 20 | 20.0 | 0.79 | 8.8 ms | 10.6 ms | 33.0 / 85.1 ms |
| Loopback TCP | 30 | 29.9 | 1.18 | 2.7 ms | 8.9 ms | 31.5 / 57.3 ms |
| Loopback TCP | 60 | 60.0 | 2.38 | 3.5 ms | 15.5 ms | 37.9 / 63.3 ms |
| Loopback TCP | 240 | 192–238 | 7.09–8.41 | 2.0–4.6 ms | 26.3–33.2 ms | 57.2–89.5 / 274.5–552.8 ms |
| Tunnel | 20 | 19.8 | 0.79 | 80.1 ms | 91.9 ms | 115.3 / 165.1 ms |
| Tunnel | 30 | 29.7 | 1.19 | 93.2 ms | 84.9 ms | 107.6 / 211.8 ms |
| Tunnel | 60 | 60.0 | 2.38 | 74.7 ms | 83.9 ms | 104.5 / 161.7 ms |
| Tunnel | 240 | 240.0 | 8.87 | 185.8 ms | 179.8 ms | 200.7 / 356.5 ms |

| Path and rate | Physics ms/tick | Generate ms/snapshot | Serialize ms/snapshot | Client decode ms/decoded snapshot | Peak server queue |
| --- | ---: | ---: | ---: | ---: | ---: |
| Loopback 20 | 1.124 | 0.178 | 2.291 | 2.188 | 1 |
| Loopback 30 | 0.996 | 0.164 | 1.689 | 1.875 | 1 |
| Loopback 60 | 1.202 | 0.149 | 2.003 | 2.046 | 1 |
| Loopback 240 | 1.407–1.892 | 0.117–0.184 | 1.671–2.883 | 3.513–12.295 | 1–2 |
| Tunnel 20 | 0.586 | 0.093 | 0.525 | 2.521 | 1 |
| Tunnel 30 | 0.567 | 0.069 | 0.530 | 1.799 | 1 |
| Tunnel 60 | 0.591 | 0.044 | 0.473 | 2.046 | 1 |
| Tunnel 240 | 0.606 | 0.017 | 0.430 | 2.504 | 1 |

The original 60 Hz tunnel trial grew to 55.2 KiB per snapshot, consistent
with an extra spacecraft joining the public fixture. Its 3.23 MiB/s and
135.7 ms median paint time are excluded from the one-player comparison.
The repeat confirmed four entities throughout.

- **Queueing.** The 240 Hz tunnel run replaced 105 waiting snapshots.
  It peaked at one queued packet in the sampled server telemetry, and its
  largest sampled snapshot writer wait was 10.3 ms. The prior FIFO
  congested run reached 256 and 2.47 s. The new client decoded about 47 of
  220 arrivals/s at 240 Hz. At 20–60 Hz, the one-player tunnel trials
  had zero replacements and sampled snapshot writer waits below 0.06 ms.
  Bytes already accepted by TCP or buffered inside the tunnel still travel
  in order, which explains why high-rate RTT and input latency can remain
  elevated even with a short application queue.
- **CPU and age.** Per-publication timings vary, so the savings come
  primarily from doing the work fewer times. The server stayed around
  240 TPS and 240,000 substeps/s in the
  one-player tunnel runs. Estimated snapshot age at paint in the sampled
  windows was 65 ms at 30 Hz and 91 ms at 240 Hz. On loopback the client often
  shared a CPU with the server, and 240 Hz could reduce actual TPS.
- **Default choice.** In the earlier healthy tunnel run, input painted
  in 115 ms median while receiving roughly 9.5 MiB/s. The 30 Hz run used
  1.19 MiB/s with a similar median. The 60 Hz repeat had comparable latency
  and roughly twice the traffic. Lower cadence can also add up to one
  publication interval of sampling delay, which matters most in-process.

These are short trials of a one-player temporary world. They establish the
application queue behavior and the measured link-to-client path, with
limited evidence about exact per-hop tunnel delay or larger player counts.

## Payload and input audit

The audit counted every UTF-8 byte, including indentation, wrappers, and
line endings, across 24 retained captures per case. The one-player Solar
System averaged 43,422 bytes. Entity totals were 9,328 B star, 10,640 B
planet, 9,320 B moon, 13,775 B player ship, and 358 B shared envelope.

| Component, one-player Solar System | Bytes per snapshot |
| --- | ---: |
| Orbits | 30,465 |
| Physics | 4,487 |
| Collision | 3,995 |
| ForceSample | 3,014 |
| Identity, Celestial, Ship and wrappers | 1,461 |

The nine orbital observations contain 14,488 B of repeated reference-body
sections and 15,977 B of derived prediction data and structure. The reference
sections copy identity, radius, and physical state available elsewhere in
the same publication. Additional duplication includes mass and geometry
across Physics, ForceSample and Collision. ForceSample intentionally preserves
the earlier force-preparation phase, so its position, velocity and force
cannot always be replaced by their final Physics counterparts. Momentum
and angular momentum are derived from mass, velocity and inertia.

| Field category | One-player Solar System | Candidate traffic policy |
| --- | ---: | --- |
| Entity definitions and on-change fields | 1,322 B | Send on join or change. Mass and collider state can change. |
| Essential dynamic fields | 1,580 B | Keep on the normal state cadence. |
| Shared envelope and collection wrappers | 786 B | Retain in a conservative estimate. |
| Derived top-level momentum | 747 B | Recompute from authoritative inputs. |
| Orbital inspection | 30,465 B | Reference entities by ID, then compute locally or request the selected relationship. |
| Force and collision diagnostics | 8,522 B | Deliver at a lower rate for inspected bodies and selected overlays. |

At 30 Hz the raw audit frame costs about 1,272 KiB/s per peer. The 2,367 B
of shared and dynamic fields represent roughly 69 KiB/s if definitions and
the other fields are delivered separately. Sending all existing inspection
and diagnostics at 5 Hz instead brings the estimate to about 260 KiB/s
before definition updates and added framing. This is a size projection using
the existing text, not a negotiated protocol or a measured future bandwidth.

### Compression experiment

Each gzip frame was independent. The audit used batched elapsed timings and
aggregate Java thread CPU on the local Windows workstation, verified identical
decompression, and sampled changing snapshots. Times below are elapsed
median compress/decompress per frame.

| Scenario | Raw bytes | Gzip level 1 bytes and time | Gzip level 6 bytes and time |
| --- | ---: | --- | --- |
| Solar System, one player | 43,422 | 5,486 (12.6%), 0.400 / 0.181 ms | 3,865 (8.9%), 0.740 / 0.090 ms |
| Solar System, two players | 55,949 | 6,776 (12.1%), 0.378 / 0.157 ms | 4,558 (8.1%), 0.768 / 0.099 ms |
| Single planet | 10,933 | 1,713 (15.7%), 0.075 / 0.032 ms | 1,447 (13.2%), 0.174 / 0.030 ms |
| Empty space | 2,751 | 687 (25.0%), 0.042 / 0.016 ms | 617 (22.4%), 0.065 / 0.015 ms |

One-player CPU cost measured 0.203 / 0.149 ms at level 1 and 0.746 / 0.081 ms
at level 6. At 30 Hz the compressed payload alone would be about 161 or
113 KiB/s, respectively. An independently compressed frame could preserve the
latest-only semantics. It needs framing or encoding support for compressed
bytes and a decoded-size bound. Compression preserves the existing text
parsing and repeated derived calculations, so it addresses bandwidth faster
than it addresses CPU work.

### Client traffic

The current client sends a changed normalized power or heading intent,
including the release to zero. The following packet-count probe predates the
heading-intent protocol and is retained as a historical traffic measurement. A
repeatable gesture emitted 240 packets with 33,735 B
of payload across 240 changing samples, zero packets across 240 identical held
samples, and one 136 B release packet. The 10 Hz mouse gesture in the network
trial cost about 1.36 KiB/s of intent payload. At unusually high sample rates,
quantizing tiny changes or limiting report frequency could reduce packet
handling, with care to preserve prompt releases and authoritative thrust.
Current client traffic is small compared with snapshots, so leave it as-is
until there is a measured load problem.

## Recommended next work

Keep 30 Hz as the working default. First separate orbital references and
inspection delivery from full world updates. Then measure optional collision
and force diagnostics and move identity and stable material fields to
definition/change messages where the measurements justify it. In parallel,
an independently compressed full frame is a promising bandwidth experiment
if the payload needs to remain self-contained. Repeat the same latency probe
after each change. The current wire data remains complete and uncompressed.
