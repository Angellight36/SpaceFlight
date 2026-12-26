# 14. Reference manual

[Book index](ARCHITECTURE_ONBOARDING.md) · [Previous: boundaries](13-boundaries.md)

## A. Architecture atlas

Each diagram follows one responsibility. The linked chapters explain failure paths, alternate startup modes and the owner of each arrow.

| View | Diagram and reading note |
| --- | --- |
| Modules | [Compiled dependencies](01-application.md#what-lives-where). The root composes the runnable application. |
| Subsystems and physical state | [World ownership](03-world.md). A native binding is subordinate to a Java physical component. |
| Runtime data flow | [Authority and replica](09-networking.md#request-and-publication-flow). Requests and observations move in opposite directions. |
| Thread ownership | [Owners and crossings](10-time.md#thread-ownership). Local and TCP sends share event semantics. |
| Application lifecycle | [Startup](01-application.md#startup-and-first-interaction) and [disconnect](12-walkthroughs.md#i-disconnecting). Window visibility and readiness have different prerequisites. |
| Gameplay command | [Placement](12-walkthroughs.md#d-creating-a-component). Edit result and next world are separate messages. |
| Rendering | [Scene, pixel, and UI](06-rendering.md#actual-frame-in-execution-order). The client owns the image and selection buffers. |
| Input | [Device path](04-input.md#the-pinned-engine-input-path). Engine collects state, then game code interprets it. |
| Persistence | [Save and restore](11-persistence.md#load-and-reconstruct). The file represents the authoritative Java world. |
| Native joint | [Point records to constraints](12-walkthroughs.md#e-connecting-components) and the ownership diagram below. |

```mermaid
flowchart TD
    G[GameSimulation] --> S[JoltPhysicsSpace]
    S --> J[Job pool and temp allocator]
    S --> L[One or more JoltLocalSpace instances]
    L --> W[Native physics system, filters and listener]
    L --> B[Java-to-native body bindings]
    L --> C[Constraint for each selected independent point basis]
    R[ConstructionRegistry] -->|IDs, geometry, participation and point pairs| L
    B -->|export integrated state via frames| R
```

## B. Class and interface directory

SpaceFlight links lead directly to Java files. Each Engine fully qualified name is also its source path with package dots replaced by slashes and `.java` appended. Prefix it with `src/main/java/` in the sibling Engine checkout. In the pinned sources JAR, use the path without that prefix. Select the revision from the [baseline table](ARCHITECTURE_ONBOARDING.md#investigation-baseline).

### Composition and gameplay

| Class and source | Role and methods | State | Dependencies → primary consumers |
| --- | --- | --- | --- |
| [`com.angellight.spacegame.app.Main`](../../src/main/java/com/angellight/spacegame/app/Main.java) | Compose and start local game via main | Playback resource owners and shutdown callback | Engine, ServerLoop, ClientLoop, LocalSaves → local desktop |
| [`com.angellight.spacegame.app.LocalSaves`](../../src/main/java/com/angellight/spacegame/app/LocalSaves.java) | Bridge save, load and list calls | Storage and active server/client references | ServerLoop and SaveStorage → SaveLoadPanel |
| [`com.angellight.spacegame.client.ClientMain`](../../client/src/main/java/com/angellight/spacegame/client/ClientMain.java) | Connect and configure desktop via main | Endpoint and desktop scope | TcpTransport, Engine → remote desktop |
| [`com.angellight.spacegame.server.ServerMain`](../../server/src/main/java/com/angellight/spacegame/server/ServerMain.java) | Listen and run via main | Listener and server scope | TcpTransport, Engine → dedicated process |
| [`com.angellight.spacegame.server.HeadlessMain`](../../server/src/main/java/com/angellight/spacegame/server/HeadlessMain.java) | Run paced or unrestricted offline simulation | CLI options and scoped diagnostic/storage resources | HeadlessLoop, SaveStorage → CLI and probes |
| [`com.angellight.spacegame.server.HeadlessLoop`](../../server/src/main/java/com/angellight/spacegame/server/HeadlessLoop.java) | Advance via update, isComplete | Sim instance, duration, update count | GameSimulation → offline runner |
| [`com.angellight.spacegame.client.ClientLoop`](../../client/src/main/java/com/angellight/spacegame/client/ClientLoop.java) | Sample step, receivePublications, send | Connection, latest world, quit/load status and local controllers | Transport, camera, UI → Swing/paint |
| [`com.angellight.spacegame.server.ServerLoop`](../../server/src/main/java/com/angellight/spacegame/server/ServerLoop.java) | Configure, update, publishSnapshot, requestLocalLoad/Save, close | Authoritative simulation, admission orchestration, clock requests, publication phase | Engine, transport, gameplay and snapshots → app and connected peers |
| [`com.angellight.spacegame.server.ConnectionManager`](../../server/src/main/java/com/angellight/spacegame/server/ConnectionManager.java) | beginHandshake, completeHandshake, expireHandshakes | Pending and admitted connections | Transport and packet codec → server/message router |
| [`com.angellight.spacegame.server.MessageHandler`](../../server/src/main/java/com/angellight/spacegame/server/MessageHandler.java) | routeMessage and typed dispatch | References to admission and handlers | ConnectionManager, PacketSerializer → server |
| [`com.angellight.spacegame.server.ConstructionService`](../../server/src/main/java/com/angellight/spacegame/server/ConstructionService.java) | join, apply, install, disconnect | Peers, owners, generation and orbit site index | GameState, JoltPlacement, ConstructionRequest → server |
| [`com.angellight.spacegame.server.StarterSpawner`](../../server/src/main/java/com/angellight/spacegame/server/StarterSpawner.java) | spawn training assembly | Creates components and training assignment | World factory and ConstructionRegistry → training ServerLoop |
| [`com.angellight.spacegame.network.ConstructionRequest`](../../shared/src/main/java/com/angellight/spacegame/network/ConstructionRequest.java) | Typed Edit variants and wire codec | Immutable generation, sequence and edit values | Snapshot values, preset/binding → client, server, packet codec |
| [`com.angellight.spacegame.network.ConstructionSession`](../../shared/src/main/java/com/angellight/spacegame/network/ConstructionSession.java) | New participant and publication floor | Generation, owner, universe and orbit site | ConstructionService → ClientLoop and WorkshopControls |
| [`com.angellight.spacegame.network.ConstructionResult`](../../shared/src/main/java/com/angellight/spacegame/network/ConstructionResult.java) | Deliver outcome for a scoped request | Generation, sequence, success, ID and message | ConstructionService → WorkshopControls |
| [`com.angellight.spacegame.server.ControlAssignment`](../../server/src/main/java/com/angellight/spacegame/server/ControlAssignment.java) | Permit training control | Assigned structure and component IDs | StarterSpawner → training ServerLoop |

### World, construction and native physics

| Class and source | Role and methods | State | Dependencies → primary consumers |
| --- | --- | --- | --- |
| [`com.angellight.spacegame.GameInitializer`](../../shared/src/main/java/com/angellight/spacegame/GameInitializer.java) | createWorld | Factory, no retained simulation | GameState, UniverseGenerator → launchers and fixtures |
| [`com.angellight.spacegame.GameState`](../../shared/src/main/java/com/angellight/spacegame/GameState.java) | Own one simulation and GameState.Codec | IDs, registries, environment and clock | Universe, ConstructionRegistry → gameplay, simulation, saves |
| [`com.angellight.spacegame.GameSimulation`](../../shared/src/main/java/com/angellight/spacegame/GameSimulation.java) | advance, step, close | World and live Java/native solver objects | GravitySolver, PhysicsSolver, JoltPhysicsSpace → server and offline |
| [`com.angellight.spacegame.IDGenerator`](../../shared/src/main/java/com/angellight/spacegame/IDGenerator.java) | nextID and validate restored IDs | Allocator progress | World and component factories → durable IDs |
| [`com.angellight.spacegame.IdentityRegistry`](../../shared/src/main/java/com/angellight/spacegame/IdentityRegistry.java) | register, get, require, remove | Live typed object resolution | ID, Identification → frames, construction, codecs |
| [`com.angellight.spacegame.world.Universe`](../../shared/src/main/java/com/angellight/spacegame/world/Universe.java) | Celestial membership and root frame | Bodies with shared physics/collision registries | GameState and BodyFactory → gravity and motion |
| [`com.angellight.spacegame.world.CelestialBody`](../../shared/src/main/java/com/angellight/spacegame/world/CelestialBody.java) | Physical frame and codec | Kind, radius, mass, motion and gravity | Universe → Java solver, Jolt proxies, snapshots |
| [`com.angellight.spacegame.construction.ConstructionRegistry`](../../shared/src/main/java/com/angellight/spacegame/construction/ConstructionRegistry.java) | Create, registerForPhysics/Collision, remove, restore | Components, point pairs and membership revisions | ID/identity and physical registries → ConstructionService, simulation and saves |
| [`com.angellight.spacegame.construction.ComponentPreset`](../../shared/src/main/java/com/angellight/spacegame/construction/ComponentPreset.java) | create | Immutable shape, mass and labels | Geometry → WorkshopControls and ConstructionService |
| [`com.angellight.spacegame.construction.PhysicalComponent`](../../shared/src/main/java/com/angellight/spacegame/construction/PhysicalComponent.java) | Gain physical and collision enrollment | Body definition, local pose and derived properties | AbstractPhysicalBody, Geometry → registry and native binding |
| [`com.angellight.spacegame.construction.ForceComponent`](../../shared/src/main/java/com/angellight/spacegame/construction/ForceComponent.java) | generateForce, setBinding, setThrottle | Configured force model and last accepted throttle | Body and binding → game simulation |
| [`com.angellight.spacegame.construction.ThrottleBinding`](../../shared/src/main/java/com/angellight/spacegame/construction/ThrottleBinding.java) | Named logical channel and polarity | Durable assignment value | ForceComponent, edit packets → server and client controls |
| [`com.angellight.spacegame.construction.PointConnection`](../../shared/src/main/java/com/angellight/spacegame/construction/PointConnection.java) | One identified pair of anchors | Endpoint IDs, local positions and maximum force | ConstructionRegistry → JoltLocalSpace, save and snapshot |
| [`com.angellight.spacegame.physics.FrameHierarchy`](../../shared/src/main/java/com/angellight/spacegame/physics/FrameHierarchy.java) | attachNew, restoreTree, changeParent | Parent/children and depth | IdentityRegistry → simulation and SceneFrames |
| [`com.angellight.spacegame.physics.ReferenceFrameTransform`](../../shared/src/main/java/com/angellight/spacegame/physics/ReferenceFrameTransform.java) | resolveSpatial, resolveKinematic | Frame conversion operations | FrameHierarchy and identity resolution → physics, placement, rendering |
| [`com.angellight.spacegame.physics.SpatialTransform`](../../shared/src/main/java/com/angellight/spacegame/physics/SpatialTransform.java) | transformPosition/Direction/Orientation | Translation and rotation | Vec3 and Quaternion → frame assembly, preview, scene |
| [`com.angellight.spacegame.physics.KinematicTransform`](../../shared/src/main/java/com/angellight/spacegame/physics/KinematicTransform.java) | transformVelocity and transformAcceleration | Rigid transform plus motion terms | SpaceFlight math → physics and observations |
| [`com.angellight.spacegame.physics.GravitySolver`](../../shared/src/main/java/com/angellight/spacegame/physics/GravitySolver.java) | updateForces and correctCelestialVelocities | Pairwise force and acceleration scratch | Physical registry and frames → GameSimulation |
| [`com.angellight.spacegame.physics.PhysicsSolver`](../../shared/src/main/java/com/angellight/spacegame/physics/PhysicsSolver.java) | integrateForces and integrateMotion | Celestial integration over registered bodies | Universe and frames → GameSimulation |
| [`com.angellight.spacegame.physics.JoltPhysicsRuntime`](../../shared/src/main/java/com/angellight/spacegame/physics/JoltPhysicsRuntime.java) | initialize | Process-wide native initialization | Snaploader and Jolt JNI → overlap and simulation |
| [`com.angellight.spacegame.physics.JoltPhysicsSpace`](../../shared/src/main/java/com/angellight/spacegame/physics/JoltPhysicsSpace.java) | prepareStep, step, close | Local-space plans, jobs, allocator and revisions | GameState, JoltLocalSpace → GameSimulation |
| [`com.angellight.spacegame.physics.JoltLocalSpace`](../../shared/src/main/java/com/angellight/spacegame/physics/JoltLocalSpace.java) | setMembers, prepare, advance, syncJoints | World, body bindings, constraints and filter resources | Jolt JNI, state and transforms → JoltPhysicsSpace |
| [`com.angellight.spacegame.physics.JoltShapeFactory`](../../shared/src/main/java/com/angellight/spacegame/physics/JoltShapeFactory.java) | create | Geometry-to-native-shape construction | Geometry and Jolt JNI → overlap and bindings |
| [`com.angellight.spacegame.physics.JoltPlacement`](../../shared/src/main/java/com/angellight/spacegame/physics/JoltPlacement.java) | requireClear | Temporary shapes/query resources | Frames, collider registry and Jolt → ConstructionService |

### Presentation, controls and UI

| Class and source | Role and methods | State | Dependencies → primary consumers |
| --- | --- | --- | --- |
| [`com.angellight.spacegame.client.camera.Camera`](../../client/src/main/java/com/angellight/spacegame/client/camera/Camera.java) | move, zoom, follow, beforePublication | Anchor, focus, root quaternion, target and scale | SceneFrames and Engine WorldScale → controls, frame and renderer |
| [`com.angellight.spacegame.client.camera.CameraControls`](../../client/src/main/java/com/angellight/spacegame/client/camera/CameraControls.java) | preparePointerRouting, mouseDragged, update | Capture anchor and key edges | Camera and Engine input → ClientLoop and UIRegistry |
| [`com.angellight.spacegame.client.construction.WorkshopControls`](../../client/src/main/java/com/angellight/spacegame/client/construction/WorkshopControls.java) | step, adjustPose, confirm, attach, flight, published | Preview, pending edit, control caches and marked IDs | Session, scene, camera, input → desktop requests and feedback |
| [`com.angellight.spacegame.client.input.ThrustControls`](../../client/src/main/java/com/angellight/spacegame/client/input/ThrustControls.java) | read | Maps training keys to ordered thrust values | Engine keyboard and assignment count → ClientLoop |
| [`com.angellight.spacegame.client.render.SceneFrames`](../../client/src/main/java/com/angellight/spacegame/client/render/SceneFrames.java) | apply, resolve | Replica tree and frame resolver | Shared frame transforms → camera, renderer and workshop |
| [`com.angellight.spacegame.client.render.SceneObject`](../../client/src/main/java/com/angellight/spacegame/client/render/SceneObject.java) | update, center, rasterPoint | Snapshot, mesh and last raster transform | VisualSnapshot and TriangleMesh → scene rendering/picking |
| [`com.angellight.spacegame.client.render.SnapshotPresentation`](../../client/src/main/java/com/angellight/spacegame/client/render/SnapshotPresentation.java) | apply, find, clear | Retained scene by ID | SceneFrames and RenderableRegistry → ClientLoop and picker |
| [`com.angellight.spacegame.client.render.RenderableRegistry`](../../client/src/main/java/com/angellight/spacegame/client/render/RenderableRegistry.java) | add, remove, frames, renderer | Client visual membership, renderer and frame indirection | Engine Registry, SceneFrames → camera/renderer |
| [`com.angellight.spacegame.client.render.Frame`](../../client/src/main/java/com/angellight/spacegame/client/render/Frame.java) | getFrame, drawOverlay | SceneRenderer and aggregate references | UIRegistry and camera → Engine WorldView |
| [`com.angellight.spacegame.client.render.SceneRenderer`](../../client/src/main/java/com/angellight/spacegame/client/render/SceneRenderer.java) | render, pick, pickSurface, setPreview | Color, depth, IDs, view scratch and ghost | Mesh/frame math and camera → Frame, WorkshopControls, ScenePicker |
| [`com.angellight.spacegame.client.render.TriangleMesh`](../../client/src/main/java/com/angellight/spacegame/client/render/TriangleMesh.java) | build | Indexed local triangle data | Geometry → SceneObject and preview |
| [`com.angellight.spacegame.client.render.ScenePicker`](../../client/src/main/java/com/angellight/spacegame/client/render/ScenePicker.java) | mousePressed, pickedSurface | Last picked ID/surface | Renderer, presentation and inspection → UI and workshop |
| [`com.angellight.spacegame.client.inspection.EntityInspection`](../../client/src/main/java/com/angellight/spacegame/client/inspection/EntityInspection.java) | observe, refresh, snapshot/readout getters | Observed ID, reference/velocity presentation settings | Snapshot supplier and diagnostics → picker, HUD, panels |
| [`com.angellight.spacegame.client.inspection.InspectionPanel`](../../client/src/main/java/com/angellight/spacegame/client/inspection/InspectionPanel.java) | prepareFrame, drawScreen | Retained inspection widgets and formatted data | EntityInspection and widgets → user on EDT |
| [`com.angellight.spacegame.client.ui.UIRegistry`](../../client/src/main/java/com/angellight/spacegame/client/ui/UIRegistry.java) | routeMouse, update, prepareFrame, drawScreen | Registration, capture, hover and overlay order | Engine MouseInput, game UI components → ClientLoop and Frame |
| [`com.angellight.spacegame.client.ui.UIComponent`](../../client/src/main/java/com/angellight/spacegame/client/ui/UIComponent.java) | prepareFrame and drawing hooks | Interface for retained client UI objects | Java2D and WorldScale → UIRegistry |
| [`com.angellight.spacegame.client.ui.InteractiveUIComponent`](../../client/src/main/java/com/angellight/spacegame/client/ui/InteractiveUIComponent.java) | Hit interfaces and pointer callbacks | Target contract with optional per-step update | MousePosition and MouseButton → UIRegistry |
| [`com.angellight.spacegame.client.ui.Dropdown`](../../client/src/main/java/com/angellight/spacegame/client/ui/Dropdown.java) | setChoices, hitScreen and pointer handlers | Choices, open state and selection | Retained callbacks and UIRegistry → inspection and saves |
| [`com.angellight.spacegame.client.render.PhysicsHud`](../../client/src/main/java/com/angellight/spacegame/client/render/PhysicsHud.java) | drawScreen | Readouts from observed entity and requested warp | InspectionObservation → Frame overlay |
| [`com.angellight.spacegame.app.ui.SaveLoadPanel`](../../src/main/java/com/angellight/spacegame/app/ui/SaveLoadPanel.java) | saveNew, loadSelected, prepareFrame | Selection, confirmation and pending future | LocalSaves, Dropdown and action widgets → local desktop |
| [`com.angellight.spacegame.client.NetworkDiagnostics`](../../client/src/main/java/com/angellight/spacegame/client/NetworkDiagnostics.java) | probe, receivedPong, snapshotDecoded, drawScreen | Rates, queue and latency observations | Transport and telemetry → F3 display |
| [`com.angellight.spacegame.client.ClientStatus`](../../client/src/main/java/com/angellight/spacegame/client/ClientStatus.java) | awaitingHandshake, published, disconnected | Connection message and most recent publication time | ClientLoop → user status |

### Replication and storage

| Class and source | Role and methods | State | Dependencies → primary consumers |
| --- | --- | --- | --- |
| [`com.angellight.spacegame.snapshot.SnapshotGenerator`](../../shared/src/main/java/com/angellight/spacegame/snapshot/SnapshotGenerator.java) | capturePreparedForces, publish, snapshotOf | Prepared loads, identity cache and latest publication | Java world and owner lookup → ServerLoop |
| [`com.angellight.spacegame.snapshot.FrameSnapshot`](../../shared/src/main/java/com/angellight/spacegame/snapshot/FrameSnapshot.java) | Publish local pose and parent | Value record | SnapshotGenerator → SceneFrames |
| [`com.angellight.spacegame.snapshot.PhysicsSnapshot`](../../shared/src/main/java/com/angellight/spacegame/snapshot/PhysicsSnapshot.java) | Publish inertial observations | Mass, motion and load values | SnapshotGenerator → inspection/orbits |
| [`com.angellight.spacegame.snapshot.VisualSnapshot`](../../shared/src/main/java/com/angellight/spacegame/snapshot/VisualSnapshot.java) | Publish visual geometry, color and marks | Snapshot visual value | SnapshotGenerator → mesh and debug draw |
| [`com.angellight.spacegame.snapshot.ConstructionSnapshot`](../../shared/src/main/java/com/angellight/spacegame/snapshot/ConstructionSnapshot.java) | Publish owner, thruster and links | Construction observation values | SnapshotGenerator → WorkshopControls |
| [`com.angellight.spacegame.network.WorldSnapshotPacket`](../../shared/src/main/java/com/angellight/spacegame/network/WorldSnapshotPacket.java) | Codec and context/entity payload | One complete publication | SnapshotCodecs → ClientLoop and transport |
| [`com.angellight.spacegame.network.PacketSerializer`](../../shared/src/main/java/com/angellight/spacegame/network/PacketSerializer.java) | serialize, deserialize, deserializeGameplay, snapshotUpdateHint | Explicit codec bindings | SerializationBuffer/Parser → client and server |
| [`com.angellight.spacegame.network.transport.Transport`](../../shared/src/main/java/com/angellight/spacegame/network/transport/Transport.java) | send, publishLatest, pollEvent, close | Endpoint contract | TransportEvent and stats → client/server |
| [`com.angellight.spacegame.network.transport.QueuedTransport`](../../shared/src/main/java/com/angellight/spacegame/network/transport/QueuedTransport.java) | Peer and event handling | Endpoint lock, peers, shared queues/counters | PacketFraming and link implementations → transports |
| [`com.angellight.spacegame.network.transport.InProcessTransport`](../../shared/src/main/java/com/angellight/spacegame/network/transport/InProcessTransport.java) | listen, connect, sendBatch | Back-to-back endpoint links and latest entries | QueuedTransport → integrated app/test |
| [`com.angellight.spacegame.network.transport.TcpTransport`](../../shared/src/main/java/com/angellight/spacegame/network/transport/TcpTransport.java) | listen, connect and read/write workers | Socket resources, thread/link ownership | PacketFraming, TcpOutbox → hosted play |
| [`com.angellight.spacegame.network.transport.TcpOutbox`](../../shared/src/main/java/com/angellight/spacegame/network/transport/TcpOutbox.java) | offer, offerLatest, take | Reliable FIFO and one latest world slot | TCP writer and sender → transport |
| [`com.angellight.spacegame.network.transport.PacketFraming`](../../shared/src/main/java/com/angellight/spacegame/network/transport/PacketFraming.java) | encode, write, readFrame | Strict marker/UTF-8 framing and size policy | Streams and payloads → both transports |
| [`com.angellight.spacegame.serialization.SaveStorage`](../../shared/src/main/java/com/angellight/spacegame/serialization/SaveStorage.java) | saveNew, save, load, listSaves | Normalized directory and transient file handling | GameSerialization and filesystem → server and offline |
| [`com.angellight.spacegame.construction.ConstructionSave`](../../shared/src/main/java/com/angellight/spacegame/construction/ConstructionSave.java) | write, restore | Versioned Java component/link records | ConstructionRegistry and codecs → GameState.Codec |
| [`com.angellight.spacegame.serialization.SerializationParser`](../../shared/src/main/java/com/angellight/spacegame/serialization/SerializationParser.java) | parse | Structured text to DataNode | PacketSerializer and SaveStorage → parsing |
| [`com.angellight.spacegame.serialization.DeserializationContext`](../../shared/src/main/java/com/angellight/spacegame/serialization/DeserializationContext.java) | Bind scoped services and identity definitions | Per-restore references and services | SerializationRegistry and DataNode → world codecs |

### Pinned Angellight Engine

| Class and source | Role and methods | State | Dependencies → primary consumers |
| --- | --- | --- | --- |
| `com.angellight.engine.Engine` | start, run, openDesktop, stop, runLoops | Host or scheduler state and callbacks | EngineConfig and SwingWorldHost → all game launch modes |
| `com.angellight.engine.EngineConfig` | Immutable title, dt rate and input policy | Startup settings | Engine and SwingWorldHost → client hosting |
| `com.angellight.engine.SimulationLoop` | step and run condition | Desktop callback interface | KeyboardState and MouseInput → ClientLoop |
| `com.angellight.engine.RenderFrameSupplier` | getFrame, follow bounds and scale | View adapter contract | RenderFrame and WorldScale → Frame/WorldView |
| `com.angellight.engine.render.RenderFrame` | draw and drawOverlay | Renderer callback interface | Java2D world and screen graphics → Frame |
| `com.angellight.engine.window.backend.swing.SwingWorldHost` | open, tick, currentMouseInput, close | JFrame, timer, listeners and held input | WorldView, AWT, InputHandler → desktop Engine |
| `com.angellight.engine.window.backend.swing.WorldView` | refresh, paintComponent, screenToWorld | Swing panel, retained 2D camera and viewport | WorldRenderer and frame supplier → desktop Engine |
| `com.angellight.engine.render.backend.awt.WorldRenderer` | renderFrame and screenToWorld | Java2D transform and view references | Viewport, WorldScale → WorldView paint |
| `com.angellight.engine.input.backend.awt.InputHandler` | Key and mouse listener callbacks | References to mutable input state | AWT and keyboard mapper → SwingWorldHost |
| `com.angellight.engine.input.backend.awt.AwtKeyboardMapper` | fromKeyCode | Code-to-KeyboardKey mapping | AWT constants → InputHandler |
| `com.angellight.engine.input.KeyboardState` | setDown and isDown | Live held keys | KeyboardKey → client consumers |
| `com.angellight.engine.input.MouseState` | snapshot, setButtonDown, consumeWheelRotation | Coordinates, press anchors, levels and pending wheel | InputHandler → SwingWorldHost |
| `com.angellight.engine.input.MouseInput` | Position, press, button and wheel access | Per-step observation | SwingWorldHost → ClientLoop and UIRegistry |
| `com.angellight.engine.geometry.PositionView` | Read coordinate view | Read-only contract | Camera and SceneObject implement → Engine bounds adapter |
| `com.angellight.engine.render.transform.WorldScale` | Pixels per world unit | Scale value | Engine view and SpaceFlight camera → transform/zoom |
| `com.angellight.engine.Registry` | Identity membership and live iteration | Visual entries in SpaceFlight use | Engine generic class → RenderableRegistry |

## C. State ownership matrix

| State | Writer/authority | Readers | Lifetime and persistence |
| --- | --- | --- | --- |
| IDs, universe, clock | GameState, allocator, initialization/load and successful physics steps | Registry, exporter, codecs, simulation | World, durable |
| Frame graph and local bodies | Java hierarchy, gameplay edit, celestial solver and Jolt export | Transform/placement services, exporter, saves | World, durable |
| Geometry and mass properties | Presets/factories and authoritative body definitions | Physics, overlap, save, visual snapshots | Component, durable |
| Physics and collision enrollment | Universe and ConstructionRegistry | Java forces, native worlds, snapshots | World, durable where encoded |
| Connections | ConstructionRegistry via edits or restore | Native constraints, snapshots, save | Durable point records, reconstructed native constraint |
| Native contacts and integration state | Native worlds owned by JoltPhysicsSpace | Export and diagnostics | Solver/session resources, transient |
| Admission, edit generation, owner and sequence | ConnectionManager and ConstructionService | Server routing and owner metadata | Session and installed world, transient |
| Force model and binding | ForceComponent via Configure | Native load generation, UI/snapshot/save | Durable |
| Active throttle and warp request | Server dispatch and cleanup | Force generation and scheduler | Transient |
| Last applied publication | ClientLoop from server-generated text | Camera, presentation, inspection, workshop | Replica through newer publication or session stop, transient |
| Observed ID, marked endpoint and frame | EntityInspection and WorkshopControls | UI, renderer, request builder | Client session, transient |
| Preview geometry, pose and pending feedback | WorkshopControls and renderer's ghost copy | Local screen and final edit payload | Edit or session lifetime, transient |
| Camera pivot and scale | Camera with controllers and client/workshop focus policies | SceneRenderer and Engine 2D adapter | Local, transient |
| Device state and UI capture | SwingWorldHost/InputHandler and UIRegistry | Client controls and widgets | Window/gesture lifetime, transient |
| Mesh and image/depth/ID arrays | SceneObject and SceneRenderer | Painter and picker | Viewport/replica lifetime, transient |

## D. Threading matrix

See [full owner and scheduling tables](10-time.md#thread-ownership). A system's authority over state does not grant arbitrary cross-thread access to the live object.

| Boundary | Mechanism | Rate relationship |
| --- | --- | --- |
| AWT → ClientLoop | Same EDT, held states and copied pointer sample | Asynchronous events, target client update 240 Hz |
| Client UI → paint | Same EDT, retained state and coalesced repaint | Independent actual paint rate |
| Client ↔ ServerLoop | Serialized payloads via queues or TCP workers | Server intake 240 Hz nominal and publication 30 Hz nominal |
| EDT → local persistence | Monitor-protected command deque and future | Tick boundary, observed during UI prepare |
| Scheduler → native solver | Prepared bindings, synchronous wait for native jobs, export | Configured subdivisions, two native collision steps each |
| Server → shutdown | Flag/wake, loop close monitor, socket/outbox closure | Asynchronous request, monitor serializes update and close |

## E. Current controls

Sources [CameraControls](../../client/src/main/java/com/angellight/spacegame/client/camera/CameraControls.java), [ClientLoop](../../client/src/main/java/com/angellight/spacegame/client/ClientLoop.java), [WorkshopControls](../../client/src/main/java/com/angellight/spacegame/client/construction/WorkshopControls.java) and [ThrustControls](../../client/src/main/java/com/angellight/spacegame/client/input/ThrustControls.java). The thrust and preview pairs list positive first and negative second.

| Binding | Context | Result |
| --- | --- | --- |
| Left/Right, Down/Up | Camera | Negative/positive X and Y translation in camera axes |
| Page Down/Page Up | Camera | Negative/positive camera Z translation |
| Ctrl + primary drag | Pointer, if eligible above fallback | Rotate around pivot. Capture holds to release or input clear. |
| Wheel | Pointer | Widget scroll or adjust if accepted, else eye-to-focus distance |
| Space | Camera | Toggle follow, or choose first object if no remembered target |
| Tab / Backspace | Camera | Cycle next / previous retained visual and follow it |
| Primary click | Pointer | Widget action, capture with Ctrl, or fallback select frontmost rendered entity |
| Middle / secondary | Engine device states | No normal active gameplay gesture found in client |
| F3 / F4 | Client | Network HUD / debug scene toggle |
| [ / ] | Outside build | Raise / lower requested acceleration, floor zero |
| F2 | Ready workshop | Toggle construction. First orbit-site entry may focus and preview automatically. |
| Escape | Build | Cancel ghost, or exit build without ghost |
| 1 / 2 / 3 / 4 / 5 / 6 | Build | Beam / Plate / Block / Sphere / Thruster / Strut preview |
| N | Build | Fresh preview of current preset |
| F / G / 0 | Build | Observed object's frame / assigned orbit / universe frame |
| M | Build, owned part | Start relocation preview |
| D/A, W/S, E/Q | Build with ghost | Local X, Y and Z translation |
| I/K, J/L, U/O | Build with ghost | Rotation about editing-frame X, Y and Z |
| X | Build | Toggle stepped/smooth preview input |
| [ / ] | Build | Decrease/increase translation increment through 0.01, 0.1, 1, 10, 100, 1,000 m. Rotation increment stays 15°. |
| Enter | Build with ghost | Submit Place or Move |
| T | Build, no ghost | Mark first owned component and optional local picked surface |
| P / H / R | Build, no ghost | Point / hinge / rigid connection between mark and selection |
| Shift + P/H/R | Build, no ghost | Prefer marked picked surface when available |
| Y / Shift+Y | Build, no ghost | Remove links to marked part / remove greatest matching link ID |
| Delete | Build, no ghost | Remove selected owned component |
| C / V | Build, owned thruster, no ghost | Cycle throttle channel and unbound / reverse bound polarity |
| B | Build, owned thruster, no ghost | Cycle direction +X, +Y, +Z, -X, -Y, -Z |
| Minus / Equals | Build, owned thruster, no ghost | Lower/raise max thrust by 100 N, within cap |
| D/A, W/S, E/Q, I/K, J/L, U/O | Armed flight | Signed DA, WS, EQ, IK, JL, UO channels for owned bound thrusters. Training also maps to ordered assigned controls. |
| F6 / F7 | Armed flight | Positive / negative manual throttle on selected owned thruster |
| Shift or Ctrl | Flight | Suppress sandbox and training key throttle |
| Pointer save controls | Local desktop | Select, Save new, Load, Overwrite then Confirm, Refresh |
| Pointer inspection controls | Desktop | Observed entity/reference/velocity axes, show diagnostics, adjust rate and copy text |

Pending requests and Ctrl gate ordinary build editing. F2 remains polled on an eligible workshop step. Camera movement and follow keys remain sampled in build and while interacting with pointer widgets. F has a dormant fire helper uncalled by the live client. No global menu key, gamepad binding or user rebind file exists in this revision.

## F. Terminology glossary

| Term | Meaning here |
| --- | --- |
| Authority | System that can commit world state. The server owns policy and persisted Java state. |
| Replica / snapshot | Client's latest observed state, and the frozen publication from which it derives. |
| ID / generation / sequence | World object identity, world-install epoch for construction, and ordered peer request number. Endpoint peer IDs have a separate namespace. |
| Reference frame | An origin and axes with an optional parent. Kinematics relates motion through the link. |
| Center of mass / inertia | Effective center of mass and resistance to angular acceleration. Native pivots measured about the center differ from origin-relative anchors. |
| Constraint / collider | Solver relation between bodies, and a collision shape/participation role. |
| Tick / subdivision / warp | Scheduled update, smaller physics interval within it, and requested simulation-duration multiplier. |
| EDT / coalescing | AWT's event dispatch thread, and combining pending callbacks or paints. |
| Held / edge / axis | Down during a span, a transition into or out of it, and a continuously valued input dimension. |
| Binding / action / context | Device mapping, meaning, and the conditions for that interpretation. A throttle binding maps logical channel to force component. |
| Capture / focus | Pointer gesture ownership until release, and keyboard/controller navigation target. |
| Retained / immediate-mode UI | Widget instances kept across paints, and widgets described during each render/update pass. |
| Mesh / winding / material | Indexed surface geometry, ordered triangle vertices, and parameters for visual response. |
| View / projection / NDC | Camera-relative space, map into screen volume, and normalized coordinates after homogeneous division. |
| Reciprocal depth / framebuffer | 1/viewZ for comparisons, and the storage holding rendered samples. |
| Picking / ID buffer | Selection by ray or pixel, and per-pixel record of the winning entity. |
| Preview / prediction | Local proposal before editing, and estimating authoritative results ahead of observation. |
| Audio source / listener | Voice with scene position and observer's acoustic pose. |
| Mixer / stream | Combines voices into output and feeds samples incrementally from assets. |
| TCP framing / codec | Splits a byte stream into payloads, and serializes/deserializes typed records. |
| RTT / interpolation | Round-trip time, and presentation generated between known samples. |
| Atomic replacement | Publishing a completed file by one filesystem move for overwrite. Crash durability is a separate property. |

## G. Guided source reading

| Lesson | Open these sources in order | Question to answer afterward |
| --- | --- | --- |
| 1. Composition | [Main](../../src/main/java/com/angellight/spacegame/app/Main.java), Engine `Engine.java`, [ServerMain](../../server/src/main/java/com/angellight/spacegame/server/ServerMain.java), [ClientMain](../../client/src/main/java/com/angellight/spacegame/client/ClientMain.java) | Which service is alive before the first window, and who stops it? |
| 2. Authority | [ConstructionRequest](../../shared/src/main/java/com/angellight/spacegame/network/ConstructionRequest.java), [MessageHandler](../../server/src/main/java/com/angellight/spacegame/server/MessageHandler.java), [ConstructionService](../../server/src/main/java/com/angellight/spacegame/server/ConstructionService.java), [service tests](../../src/test/java/com/angellight/spacegame/server/ConstructionServiceTest.java) | Which part of placement is policy, and what creates the physical body? |
| 3. Frame and native boundary | [GameSimulation](../../shared/src/main/java/com/angellight/spacegame/GameSimulation.java), [JoltPhysicsSpace](../../shared/src/main/java/com/angellight/spacegame/physics/JoltPhysicsSpace.java), [JoltLocalSpace](../../shared/src/main/java/com/angellight/spacegame/physics/JoltLocalSpace.java), [SnapshotGenerator](../../shared/src/main/java/com/angellight/spacegame/snapshot/SnapshotGenerator.java) | What happens between applying an edit and publishing a pose? |
| 4. Devices to intent | Engine `InputHandler.java` and `SwingWorldHost.java`, [ClientLoop](../../client/src/main/java/com/angellight/spacegame/client/ClientLoop.java), [UIRegistry](../../client/src/main/java/com/angellight/spacegame/client/ui/UIRegistry.java), [WorkshopControls](../../client/src/main/java/com/angellight/spacegame/client/construction/WorkshopControls.java) | Is an action a level, edge, capture or authoritative request? |
| 5. View and picking | [Camera](../../client/src/main/java/com/angellight/spacegame/client/camera/Camera.java), [SceneFrames](../../client/src/main/java/com/angellight/spacegame/client/render/SceneFrames.java), [SceneRenderer](../../client/src/main/java/com/angellight/spacegame/client/render/SceneRenderer.java), [ScenePicker](../../client/src/main/java/com/angellight/spacegame/client/render/ScenePicker.java), [renderer tests](../../src/test/java/com/angellight/spacegame/client/render/SceneRendererTest.java) | Where does precision come from, and which pose does a pixel hit refer to? |
| 6. Network and timing | [TcpTransport](../../shared/src/main/java/com/angellight/spacegame/network/transport/TcpTransport.java), [TcpOutbox](../../shared/src/main/java/com/angellight/spacegame/network/transport/TcpOutbox.java), [ServerLoop](../../server/src/main/java/com/angellight/spacegame/server/ServerLoop.java), [ConstructionTcpTest](../../src/test/java/com/angellight/spacegame/network/ConstructionTcpTest.java) | Which messages may be superseded, and which threads encode and decode? |
| 7. Saves | [LocalSaves](../../src/main/java/com/angellight/spacegame/app/LocalSaves.java), [SaveStorage](../../shared/src/main/java/com/angellight/spacegame/serialization/SaveStorage.java), [ConstructionSave](../../shared/src/main/java/com/angellight/spacegame/construction/ConstructionSave.java), [LocalSavesTest](../../src/test/java/com/angellight/spacegame/network/LocalSavesTest.java) | What survives a load, and how does the client learn it is a new generation? |
| 8. Exercised workflows | [ConstructionDesktopTest](../../src/test/java/com/angellight/spacegame/app/ui/ConstructionDesktopTest.java), [Sprint orbital tests](../../src/test/java/com/angellight/spacegame/physics/SprintOrbitalConstructionTest.java), [benchmark report](../SPRINT_5_INTERACTIVE_CONSTRUCTION.md) | Which behaviors have regression coverage, and which require playtesting or profiling? |

## H. Open questions

**Owner preference**

- Is construction mainly a continuous flight activity, a separate editor phase, or both? Should it operate on the live rotating craft?
- Which axes and pivot should the camera favor during attachment, free travel and vehicle operation? When may an edit override the user's view?
- Should reconnections recover prior ownership, and how would characters or accounts relate to it?
- Which controller types and kinds of rebinding are first-class? What does a modal UI consume?
- Which sounds represent physics, cockpit and structure-borne cues, local UI feedback or nonphysical score?

**Technical investigation**

- Measure input-to-paint and authoritative request-to-result with realistic viewport sizes and craft complexity. Separate Swing, CPU raster, transport, physics and publication.
- Quantify failed selections from occlusion, image age, small markers and work-axis visibility. Determine whether intended interaction needs ray queries, ID/depth reads, or both.
- Measure live transport size and workload pressure before choosing compression, deltas or static definition replication. Include failure and response visibility.
- Evaluate sustained high-spin contact and warp only as needed for the chosen gameplay limits. Historical benchmarks establish a stress case. They do not establish a general motion envelope.
- Verify window, driver and platform lifecycles for a future GPU or controller backend once that scope is chosen, then evaluate whether multiple Engine consumers need it.
