# 10. Time, scheduling, and ownership

[Book index](ARCHITECTURE_ONBOARDING.md) · [Previous: networking](09-networking.md) · [Next: persistence](11-persistence.md)

**Wall-clock time** concerns elapsed real time. The loops use monotonic nanoseconds to measure intervals. **Simulation time** is the world clock advanced after successful physics subdivisions. **Update rate** controls when work is scheduled, while **step size** is the duration the simulation can advance per operation. **Render rate** measures paints completed. It can differ from the rates of sampling devices, preparing diagnostics, and receiving authoritative state.

## Rate hierarchy

| Activity | Current nominal behavior |
| --- | --- |
| OS input delivery | AWT events delivered asynchronously on EDT; rates depend on hardware, OS and queued work. |
| Client fixed step | Default target 240/s, dt=1/240. Swing coalesces a 4 ms timer. Elapsed contribution is capped at 250 ms, accumulated backlog at eight fixed steps. Several steps can observe the same held state. |
| Gameplay/server outer tick | 240/s in normal launchers, separate independent Engine scheduling. It runs every whole owed step in a batch. An owed render callback (set to 1 Hz no-op) runs once after the batch. |
| Physics subdivisions | Configurable by `spaceflight.physicsSubsteps`, default one. For rate `r`, warp `w` and `n` subdivisions, a substep covers `w/(r*n)` simulation seconds. Jolt uses two internal collision steps per subdivision. Pause runs none. |
| Snapshots | `spaceflight.snapshotHz` default 30, driven by phase accumulation based on scheduled outer dt, at most one publication per tick. Observers must exist, and initial or replacement publication bypasses the phase wait. This is nominal wall-clock scheduling and runs late when the loop runs late. |
| UI updates and paints | Pointer handlers and interactive updates run during client steps. `WorldView.refresh` requests repaint once per timer callback. Swing coalesces and may also paint for resize/exposure. No hard FPS target in desktop config. UI preparation and raster share a paint. |
| Diagnostics | Force diagnostics default to 10 Hz refresh limit and accept 0.1–60 Hz. Enabled network HUD probes at most once per second; server applies a 250 ms per-peer reply guard. TCP I/O runs as work arrives. Offline diagnostics use their own configured cadence. |
| Audio | No audio callback or mixer. |

At 1×, 240 updates of 1/240 s advance roughly one second if all finish. At 10× with one subdivision each outer tick attempts roughly 41.67 ms of simulation time, about 20.83 ms per internal collision step. At 10× with two subdivisions the Java physics step is about 20.83 ms. Warp changes numerical integration and contact demands as well as elapsed world time. The effective multiplier is the lowest of admitted peers' requests, so a default 1× observer can keep a 10× requester at 1×. The clock starts/resumes with the world state independently of camera UI timing. [`ServerLoop`](../../server/src/main/java/com/angellight/spacegame/server/ServerLoop.java), [`GameSimulation`](../../shared/src/main/java/com/angellight/spacegame/GameSimulation.java).

## Thread ownership

```mermaid
flowchart LR
    OS[AWT device queue] --> E[EDT input and client step and paint]
    E -->|commands, probes| Q[Transport events and TCP outboxes]
    Q --> S[Server scheduler]
    S -->|results and publications| Q
    Q --> E
    E -->|local save queue| S
    S -->|completed future| E
    S --> J[Native Jolt jobs]
    J -->|update returns and export| S
    T[TCP accept, reader and writer] <--> Q
```

| Thread/owner | Work and shared state | Crossing or shutdown |
| --- | --- | --- |
| Launching thread | Creates registries, application composition and transports. TCP client connects synchronously. Dedicated and paced headless use the calling thread for Engine scheduling. | Publishes desktop setup to the EDT. Dedicated installs JVM shutdown hook. Unrestricted headless steps directly on caller. |
| AWT EDT | Listener delivery, host timer, keyboard and mouse sampling, client receive/decode and reconcile, widget state, camera, scene render and Swing paint. Local file listing on UI action/future display where invoked. | Order of callbacks serializes access to retained client objects. Sends transport strings and submits local save requests. `SwingWorldHost.close` removes listeners and disposes window here. |
| Independent Engine scheduler | `Engine-Loop` non-daemon in integrated mode, caller in dedicated. Owns world, construction policy, admission, probes and snapshot export. `ServerLoop.update`, `close` and local command enqueue are synchronized. Disk state capture and loading are done inside this boundary. | Transport queues deliver connection/message values, save commands arrive via synchronized deque, futures carry results back. Engine stop flag and wake request can leave callbacks from a catch-up batch; closed guard prevents work after closure. |
| TCP workers | Daemon accept per listener, read and write per peer. Reader frames and posts events, writer uses synchronized `TcpOutbox`. Endpoint lock protects links/lifecycle and `LinkedBlockingQueue` protects inbound events; stats use additional volatile/atomic fields. | Socket close unblocks I/O, writer interrupt/wakeup releases wait. Application code decodes packet text on loop threads. In-process has no workers and uses shared endpoint lock and event queues. |
| Native workers | `JobSystemThreadPool` created lazily by the physics space; default configured count is capped at four and at least one. Jolt handles contact callbacks inside its update. Native cleaner/factory are process-level infrastructure. | The Java server waits for the native update result before export. Per-world teardown then frees shared job/temporary resources. No independent native game-state publisher. |
| Dedicated JVM hook | Requests scheduler stop and closes simulation and listener. | `ServerLoop.close` waits for the monitor when an update already holds it. Try-with-resources also closes on normal unwinding. |

Snapshots and packet values cross as serialized strings or frozen records, rather than aliases to the mutable Java world. The live `KeyboardState` belongs to the host and stays on the desktop path. Mouse sampling takes synchronized copies. The render registry iterator is live and expects client-thread structural updates outside traversal. `ServerLoop.getState` exposes the live world to its documented local owner thread; the getter does not make arbitrary concurrent reads safe.

## Timing scenarios

1. **Key pressed between server ticks.** The next eligible client fixed step observes the level. For thrust it may enqueue a changed value. A later authoritative tick drains that event before `advance`. Local camera motion can appear on the next paint without going through the server. The raw AWT event does not itself run a physics step.
2. **Release before the next paint.** If client steps catch both edges, a release can be sent even if no intermediate frame depicts the hold. If the server drains both messages in one outer tick, the final latched throttle can be zero before any force is produced. A fast press/release with no intervening client step can be missed entirely; an AWT-held snapshot is not an edge log.
3. **Simulation overloaded.** The server runs the owed fixed steps, increasing latency until it catches up or accumulates more debt. A slow save, pairwise gravity or synchronous serialization can delay message processing and publication. In the desktop, the eight-step cap discards excess debt. Because decode and paint run on the EDT, expensive paint or large snapshot work can also delay device sampling.
4. **Rendering faster than publication.** The camera and UI can move frame to frame while the craft pose remains the latest snapshot. The next snapshot updates that craft without interpolation. Frame count therefore cannot establish physics or input responsiveness.
5. **Late snapshot.** Pending updates may be replaced by transport or coalesced by the client. Update numbers prevent older snapshots from replacing the current publication, and the welcome packet establishes the new world's valid floor. A late but still newest valid publication can be displayed. If none arrive, status reports age and the replica can look stationary while camera still moves.
6. **Edit during camera motion.** Client routes pointer, updates camera, then reads workshop commands. The preview uses a local frame and current pose proposal, with picking based on the last paint. The authoritative operation is evaluated later on live server state. An accepted result can recenter/follow after manual camera motion. The user-visible jump depends on interleaving and world motion.
7. **Time warp or pause.** The packet changes a server request, and the effective minimum determines this tick's duration. At zero, queued operations and publications continue. Java registries can show an accepted joint before resumption creates its native constraint. With warp, client UI and normal publication phase do not speed up by the simulation multiplier.
8. **Focus loss.** Engine clears held keys, mouse press anchors and wheel state. On a subsequent sample, pointer capture releases and cached throttle transitions toward zero. Focus loss itself does not directly send the zero. A severely stalled EDT or network may defer it until processing resumes or the server observes disconnect. There is no general activity timeout on admitted throttle state in this path.
9. **Shutdown during an edit or save.** Once `update` started, it holds the close monitor through work including I/O. Queued local operations fail when closed if they did not reach the boundary. An in-flight edit can commit before shutdown while its result/publication is lost with transport closure. The regular server has no automatic persistent edit log or save on shutdown. A client timeout indicates absence of a timely result, which does not prove the edit never happened.

Engine code references are `src/main/java/com/angellight/engine/Engine.java` (`runLoops`, `runPendingUpdates`, `stop`) and `window/backend/swing/SwingWorldHost.java` (`tick`, `currentMouseInput`, `close`) beneath the Engine package. The two hosting modes intentionally schedule different types of work. Measuring both requires counting completed ticks and paints separately under the relevant workload.
