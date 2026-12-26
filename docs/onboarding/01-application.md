# 1. Projects, entry points, and lifecycle

[Book index](ARCHITECTURE_ONBOARDING.md) · [Next: gameplay](02-gameplay.md)

A **Gradle project** defines a compilation and dependency boundary. A **Java package** gives classes a namespace and controls package-private access. The `com.angellight.spacegame` namespace spans several Gradle projects. These JARs run on a classpath, with no Java module descriptors enforcing runtime encapsulation. A **library** exposes code for other projects to call. A **subsystem** is a cooperating set of responsibilities and can cross JAR boundaries. A **runtime service** such as the authoritative server has state and a lifecycle. In single-player it happens to share the JVM with its client.

## What lives where

| Location | Contents and ownership |
| --- | --- |
| Root `src/main` | `Main` composes client and server. `LocalSaves` and `SaveLoadPanel` connect local-only UI to the server queue. |
| `client/src/main` | `ClientMain` opens TCP desktop mode. `ClientLoop` owns replica intake, presentation, inspection, camera and workshop routing. Camera, render, UI, inspection, and input packages provide game-specific presentation. |
| `server/src/main` | `ServerMain` runs hosted TCP. `ServerLoop` owns authority, peers, construction service, snapshot cadence and local operations. `HeadlessMain` runs the same simulation core in a different, offline runner. |
| `shared/src/main` | Identity and reference frames, construction and geometry, world, physics and orbit computation, save codec and storage, snapshot DTOs and exporter, packets and transport. It contains the simulation implementation that server and offline runners drive. |
| `src/test`, `src/benchmark` | Root integration, unit, and offscreen tests can see all project JARs. The separate benchmark source set measures native phases, full world steps, construction, rendering, diagnostics, parsing, payload and delivery. |
| `lib/repository`, `gradle/wrapper` | Versioned Engine Maven artifacts and checksum sidecars. The wrapper and Gradle scripts define the build. The optional local import script does not build Engine. |
| `dist`, `build`, `bin`, IDE files | Distribution JARs/runtime libraries and client ZIP, generated build and diagnostic outputs, and IDE build outputs/configuration. Scripts cover running, connecting, packaging, server deployment, and diagnostic echo. The distribution includes optional `assets` if present; the inspected 3D scene uses generated meshes and colors. |
| `docs`, `investigations`, `recordings`, `SpaceFlight-tasklist` | Current design notes alongside migration history and benchmark records, named investigations, local recordings, and project task tooling. Save data is normally outside the checkout under the user's SpaceFlight saves directory. |

Java compilation targets 17. The root test configuration uses JUnit Jupiter 6.1.3 and a launcher. The build resolves Angellight from the checked-in local Maven repository, and other dependencies from Maven Central. Jolt JNI 8.0.0 exposes native physics through Java. The runtime includes the Windows x64 `ReleaseDp` classifier and Snaploader 1.2.0-stable. The pin does not depend on the sibling checkout at build time. [Settings](../../settings.gradle), [root build](../../build.gradle), [shared](../../shared/build.gradle), [client](../../client/build.gradle), [server](../../server/build.gradle).

```mermaid
flowchart TD
    App["Root application, tests and benchmarks"] --> C[Client]
    App --> S[Server]
    App --> H[Shared]
    C --> H
    S --> H
    App --> E[Pinned Angellight Engine]
    C --> E
    S --> E
    H --> E
    H --> J[Jolt JNI and Snaploader]
    J --> N[Windows x64 ReleaseDp]
```

There is no client-to-server Gradle dependency. The root composes both. The common JAR is broader than a protocol contract. A desktop peer needs DTOs, transforms and codecs but inherits the shared runtime Jolt dependency. Likewise the dedicated server uses the Engine scheduler from a JAR that also contains Swing and 2D APIs. The shared module declares Engine as API, but also has its own typed registries and three-dimensional physics. Those dependency declarations do not establish which library owns a responsibility. [Responsibility matrix](13-boundaries.md#engine-and-game-responsibilities).

## Launch modes

| Entry point | Source of world | Transport | Host and first useful operation |
| --- | --- | --- | --- |
| [`app.Main.main`](../../src/main/java/com/angellight/spacegame/app/Main.java#L30) | New celestial world selected by `SimulationEnvironment`. Loading happens later through local saves. | Listener and connected endpoint created before either loop starts. | Non-daemon `Engine-Loop` for authority, Swing EDT for client. Workshop requires a session and an applied world. |
| [`server.ServerMain.main`](../../server/src/main/java/com/angellight/spacegame/server/ServerMain.java#L28) | Same world factory, default Solar System. | TCP listener on IPv4 loopback, default port 25565. | `engine.run()` schedules on the calling thread. World can advance with no attached observers. |
| [`client.ClientMain.main`](../../client/src/main/java/com/angellight/spacegame/client/ClientMain.java#L28) | Server publication. | Synchronous socket connect before desktop construction. | Same client loop and renderer. Inspection is installed, while the local save panel is exclusive to the integrated launcher. |
| [`server.HeadlessMain.main`](../../server/src/main/java/com/angellight/spacegame/server/HeadlessMain.java#L24) | Fresh world or save. | Offline. | `HeadlessLoop.update` steps on caller, paced by Engine or unrestricted. Diagnostics use a periodic callback or update count. Can save at end. |

The normal desktop and dedicated paths construct a regular `ServerLoop`. The separate training factory enables [`StarterSpawner`](../../server/src/main/java/com/angellight/spacegame/server/StarterSpawner.java) and assignment-based input. Seeing that code in the build is insufficient evidence the regular launcher assigns a ship.

## Startup and first interaction

1. The launcher allocates retained registries, transport endpoints, world and server services, camera, client and panels. `Frame` installs its `SceneRenderer` into the client registry before the loops start. Registered widgets will derive screen bounds from paint dimensions.
2. The server configures the independent `Engine.SimulationUpdate` API at 240 Hz with a 1 Hz no-op render callback. The desktop configures the other API with `EngineConfig`, `SimulationLoop`, and `RenderFrameSupplier`. These are distinct modes of `com.angellight.engine.Engine`.
3. `Engine.start` starts the scheduler thread or queues `openDesktop` via `SwingUtilities.invokeLater`. The latter builds `WorldView` and `SwingWorldHost`. The host registers AWT listeners against the view, packs and shows a `JFrame`, requests focus and starts its coalescing timer. `Engine.start()` returning is not readiness.
4. The first server update may start a handshake and advance physics without any authenticated observer. The first Swing paint can occur with an empty scene and status. Desktop input begins once events are delivered and a client step samples them. Camera and interface work can run during the handshake.
5. The client answers the challenge. The server accepts a compatible response, assigns a construction session/site and marks publication due. It advances physics if unpaused and publishes. The client applies the session and eligible snapshot, populates replica frames and visual objects, and calls `WorkshopControls.published`. Normal startup can have no components to follow. Opening construction at the site with F2 sets the camera focus and preview if the session has an orbit anchor.
6. The first visible world frame is the first `Frame.drawOverlay` painting that applied publication. The first accepted edit needs a further trip through the input step, transport and server validation. A live server and visible window alone cannot satisfy that dependency.

```mermaid
sequenceDiagram
    participant M as Launcher
    participant S as Server scheduler
    participant Q as Transport events
    participant E as Swing EDT
    M->>Q: Listen and connect
    M->>S: Create world, configure and start
    M->>E: Queue Engine.openDesktop
    E->>E: Install listeners, show JFrame, start timer
    S->>Q: Poll Connected, send challenge
    E->>Q: ClientLoop receives challenge, sends response
    S->>Q: Authenticate, send ConstructionSession
    S->>S: Advance simulation if unpaused
    S->>Q: Publish first full world
    E->>E: Apply session and snapshot, paint
    E->>Q: Sample eligible gameplay input and send
    S->>S: Validate and apply request
```

The diagram shows dependencies. The windows and first ticks have no cross-thread ordering guarantee beyond the transport messages. The corresponding Engine source paths are `src/main/java/com/angellight/engine/Engine.java` and `src/main/java/com/angellight/engine/window/backend/swing/{SwingWorldHost,WorldView}.java`. See [walkthrough A](12-walkthroughs.md#a-opening-the-game) and [network admission](09-networking.md#admission-and-identity).

## Shutdown

The Swing close event stops the timer, clears input state, removes installed view listeners, disposes the frame and calls the Engine stop callback once. Off-EDT stop queues that work. Scheduler stop sets a flag and wakes its thread; the already selected catch-up batch can still deliver updates. In the integrated launcher either Engine stop callback calls `Main.Shutdown.run`. The requested order is server stop, client endpoint close, listener close, local-save close, desktop stop, authoritative loop close. Callback re-entry relies on idempotent close paths. `ServerLoop.close` is synchronized with `update`, rejects queued saves, deactivates held controls and closes native physics resources. Transport is a separate owner closed by the launcher. There is no aggregate join in `Engine.stop`.

For TCP desktop the Engine owns only the window and its stop callback closes the TCP client. Losing the connection clears client state and shows a status, without closing the window or automatically reconnecting. Dedicated mode uses try-with-resources and a JVM hook that requests Engine stop and closes authority and transport. Offline mode closes its diagnostics and simulation scope and can write a final save from the Java state after native closure. Native worlds release bodies, constraints, listener and filter resources before the simulation releases job system and allocator. [Server loop](../../server/src/main/java/com/angellight/spacegame/server/ServerLoop.java), [native owners](03-world.md#the-native-lifecycle).

The main lifecycle dependencies are registration before opening the desktop, applying a session before usable workshop edits, serializing live Java state only at a server boundary, and closing native state under the same server exclusion as updates. Thread interleavings and stalled I/O at shutdown are discussed in [chapter 10](10-time.md).
