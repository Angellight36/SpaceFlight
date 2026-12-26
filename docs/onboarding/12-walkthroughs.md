# 12. Nine end-to-end walkthroughs

[Book index](ARCHITECTURE_ONBOARDING.md) · [Previous: persistence](11-persistence.md) · [Next: architectural boundaries](13-boundaries.md)

Each diagram groups value creation and routine getters into the named call that owns the transition. Read arrows as causal relations. Two participants in the same EDT column still share one Java thread.

## A. Opening the game

```mermaid
sequenceDiagram
    participant M as Main launcher
    participant S as Engine-Loop server
    participant Q as In-process endpoints
    participant D as Swing EDT client
    M->>Q: listen and connect
    M->>S: Adopt GameInitializer world, start Engine
    M->>D: Queue Engine.openDesktop
    D->>D: WorldView and SwingWorldHost open and register inputs
    S->>Q: Connected event leads to challenge
    D->>Q: ClientLoop answers challenge
    S->>Q: Join and send ConstructionSession
    S->>S: GameSimulation.advance
    S->>Q: Publish first complete snapshot
    D->>D: Apply snapshot and paint scene and UI
```

Open [`Main.main`](../../src/main/java/com/angellight/spacegame/app/Main.java#L30) and follow creation of the render registry, session transport, world, camera, `ClientLoop`, local saves, panels and `Frame`. The world factory populates celestial bodies before the constructor hands the world to the server. In Engine `src/main/java/com/angellight/engine/Engine.java`, compare `start` and `openDesktop`. `SwingWorldHost.open` creates the frame on the EDT, attaches listeners to the view, sets it visible and starts playback. At any first paint the world can still be empty. `ClientStatus` reports the handshake/publication wait.

Read [`ServerLoop.update`](../../server/src/main/java/com/angellight/spacegame/server/ServerLoop.java#L137) next. Challenge and response cross the two endpoint queues. `ObserverHandler.authenticated` sends `ConstructionSession` and makes a snapshot due. On receipt, [`ClientLoop.receivePublications`](../../client/src/main/java/com/angellight/spacegame/client/ClientLoop.java#L144) installs the frame root, applies published reference frames and visuals, and marks status ready. [`Frame.drawOverlay`](../../client/src/main/java/com/angellight/spacegame/client/render/Frame.java#L28) draws the first visible world. The first workshop input can be accepted after both session and world exist. Dedicated login uses sockets and the same admission path, with `ServerMain` running authority on caller and `ClientMain` owning the separate window. [Chapter 1](01-application.md#launch-modes).

## B. Moving the camera

```mermaid
sequenceDiagram
    participant A as AWT listener on EDT
    participant H as SwingWorldHost
    participant L as ClientLoop and UIRegistry
    participant C as CameraControls and Camera
    participant R as SceneRenderer in paint
    A->>H: Set key levels or point and press
    H->>L: Sample keyboard and MouseInput
    alt Arrow or Page Up or Page Down
        L->>C: update with fixed dt
        C->>C: Camera.move in camera axes and release follow
    else Control and captured primary drag
        L->>C: mousePressed then mouseDragged
        C->>C: Compose start orientation with drag rotation
    end
    H->>R: Request repaint
    R->>C: Read anchor, local focus, orientation and distance
    R->>R: Resolve replica frame and produce screen pixels
```

The Engine's `InputHandler` writes held state on AWT delivery. `ClientLoop.step` prepares pointer hit eligibility using current Control, routes it, then applies movement and zoom. [`CameraControls.update`](../../client/src/main/java/com/angellight/spacegame/client/camera/CameraControls.java#L36) maps opposing keys to signed unit axes and scales by current distance and fixed dt. [`Camera.move`](../../client/src/main/java/com/angellight/spacegame/client/camera/Camera.java#L121) rotates that vector into the anchor's axes and updates the pivot. Control + primary press uses a screen hit below higher-priority eligible widgets. Capture persists to the release and `mouseDragged` computes the quaternion from the press anchor and start orientation. Releasing Control after capture does not itself end the mouse gesture. The next paint [projects](06-rendering.md#from-a-local-vertex-to-a-pixel) the same replica from the new view, even while the server is paused. [Camera axis test](../../src/test/java/com/angellight/spacegame/client/camera/CameraTest.java).

## C. Selecting a component

```mermaid
sequenceDiagram
    participant H as Swing host
    participant U as UIRegistry
    participant P as ScenePicker
    participant R as Last raster buffers
    participant E as EntityInspection
    H->>U: Primary held with press origin
    U->>U: Check screen then world then fallback
    U->>P: mousePressed if eligible fallback
    P->>R: Lookup ID at press pixel
    P->>P: Require current retained SceneObject
    P->>E: observe ID
    P->>R: Reconstruct local surface from reciprocal depth
    E->>E: Next UI preparation reads observation
```

[`UIRegistry.routeMouse`](../../client/src/main/java/com/angellight/spacegame/client/ui/UIRegistry.java#L135) chooses the target using the press location. [`ScenePicker.mousePressed`](../../client/src/main/java/com/angellight/spacegame/client/render/ScenePicker.java#L28) tests the buffer pixel and consults the current presentation map. [`SceneRenderer.pickSurface`](../../client/src/main/java/com/angellight/spacegame/client/render/SceneRenderer.java#L185) reconstructs the old surface in local coordinates. This is cached independently of [`EntityInspection.observe`](../../client/src/main/java/com/angellight/spacegame/client/inspection/EntityInspection.java#L194), which exposes selected data to the HUD and inspection panel. Debug/selection axes read the inspection ID from the client step. Dropdown observation can select an ID without creating a fresh surface sample. A background press preserves the previous observation. Offscreen or fully occluded entities are still available via the inspection dropdown. A widget hit can consume the same press without querying the raster. [Scene rendering tests](../../src/test/java/com/angellight/spacegame/client/render/SceneRendererTest.java).

## D. Creating a component

```mermaid
sequenceDiagram
    participant W as Workshop on EDT
    participant R as SceneRenderer
    participant T as Transport
    participant S as Server thread
    participant P as Client presentation
    W->>R: Set wireframe preview in selected local frame
    W->>W: Translate or rotate pose, then Enter
    W->>T: Send Place with generation and sequence
    T->>S: Decode and dispatch admitted message
    S->>S: Validate frame, orbit, orientation and overlap
    S->>S: Allocate, set local pose, enroll, record owner
    S->>T: Send accepted result and ID
    S->>S: Prepare native binding on advancing step
    S->>T: Next due complete world
    T->>P: Apply publication and resolve selection
    P->>R: Paint new SceneObject
```

In [`WorkshopControls`](../../client/src/main/java/com/angellight/spacegame/client/construction/WorkshopControls.java), read `beginGhost`, `adjustPose`, `updatePreview`, `confirm`, and `request`. For example choose preset 1 in the assigned orbit frame, use D to nudge X and I to add a rotation vector about frame X. No device state crosses the transport. [`ConstructionService.create`](../../server/src/main/java/com/angellight/spacegame/server/ConstructionService.java#L125) resolves the frame, checks the orbit request and asks Jolt for instantaneous clearance before [`ComponentPreset.create`](../../shared/src/main/java/com/angellight/spacegame/construction/ComponentPreset.java#L32) allocates the body. `ConstructionRegistry.registerForPhysics/registerForCollision` set its participation. Native binding follows only on physics advancement. Rejection retains the proposal and can mark it red. Acceptance identifies the new object; `WorkshopControls.published` selects/follows it after it is available. There is no local speculative solid object. [Placement tests](../../src/test/java/com/angellight/spacegame/server/ConstructionServiceTest.java).

## E. Connecting components

```mermaid
sequenceDiagram
    participant W as Workshop on EDT
    participant S as ConstructionService on server
    participant C as ConstructionRegistry
    participant J as JoltLocalSpace
    participant R as Client replica
    W->>W: T marks first ID and optional surface
    W->>W: Select second, choose P or H or R
    W->>S: Attach with first local point, normal and joint through transport
    S->>S: Resolve both, check ownership and validate generated points
    S->>C: Register point pairs as a group
    C->>J: Changed revision on next advancing physics step
    J->>J: Select independent basis and create native joint
    S-->>R: Result, then link and marker data in snapshot
```

[`WorkshopControls.attach`](../../client/src/main/java/com/angellight/spacegame/client/construction/WorkshopControls.java#L317) chooses a surface query or an automatic anchor and sends the point, normal, pair and joint kind. [`ConstructionService.attach`](../../server/src/main/java/com/angellight/spacegame/server/ConstructionService.java#L206) creates an orthogonal tangent basis, offsets the additional anchors, resolves them into second local space and checks both shapes. It rejects duplicates and insufficient round-trip precision. Only after validation is each point pair recorded. `JoltPhysicsSpace.prepareStep` notices the change. [`JoltLocalSpace.syncJoints`](../../shared/src/main/java/com/angellight/spacegame/physics/JoltLocalSpace.java#L523) selects the rank and installs the supported native constraint. The visible link count and marks come from published Java connection records. A paused world can display accepted connection metadata before native creation. [TCP permissions and visibility test](../../src/test/java/com/angellight/spacegame/network/ConstructionTcpTest.java).

## F. Applying thrust

```mermaid
sequenceDiagram
    participant I as Engine input and Workshop
    participant T as Transport
    participant S as ServerLoop and ConstructionService
    participant J as GameSimulation and Jolt
    participant R as Replica and scene
    I->>T: Changed channel value with current generation
    T->>S: Deliver admitted Throttle edit
    S->>S: Set owned signed throttle with binding polarity
    S->>J: Advance and generate physical loads
    J->>J: Transform loads, solve and export local motion
    J-->>S: Java world ready for publication
    S->>R: Publish motion and thruster observations
    R->>R: Apply and paint latest world
    I->>T: Key release or disabled context sends zero
    T->>S: Clear input on matching thrusters
```

[`WorkshopControls.flight`](../../client/src/main/java/com/angellight/spacegame/client/construction/WorkshopControls.java#L439) reads key levels, with prior neutral arming and build/modifier gating. A thruster bound to channel DA with polarity -1 receives -1 for D alone. If the force cap is 1,000 N and local direction +Y, [`ForceComponent.generateForce`](../../shared/src/main/java/com/angellight/spacegame/construction/ForceComponent.java#L70) submits -1,000 N along local Y. If applied 0.2 m from center along +X, that force produces -200 N·m about local Z. A default preset's application point is at its center, so its torque on the craft arises through its mounting and joint forces. [`GameSimulation.advance`](../../shared/src/main/java/com/angellight/spacegame/GameSimulation.java#L41) collects load before Jolt preparation, steps and exports. There is no client-side thrust prediction. Diagnostic and emitter metadata come from snapshots. Cutting thrust stops future force production; existing motion continues. Training uses a separate assignment packet and control handler. [Thrust/disconnect tests](../../src/test/java/com/angellight/spacegame/server/ConstructionServiceTest.java).

## G. Editing a rotating spacecraft

```mermaid
sequenceDiagram
    participant P as SnapshotPresentation on EDT
    participant W as Camera and Workshop
    participant S as ConstructionService
    participant J as GameSimulation and Jolt
    P->>W: Replicate rotating parent and local poses
    W->>W: Use selected parent, keep root-oriented view
    W->>W: Adjust proposed pose in parent axes
    W->>S: Confirm local proposal in chosen frame
    S->>S: Evaluate latest frame, clearance and motion semantics
    S->>J: Register new or revise existing body
    J->>J: Transform initial state and advance
    J-->>P: Next publication carries new parent-relative pose
```

Suppose the chosen parent rotates at 0.5 rad/s about +Z, with a placement offset (2,0,0) m in its local axes. For a new part with zero relative translation rate, the carrier contributes (0,1,0) m/s in those instantaneous axes. Ordinary Place assigns local pose and allows that inherited motion via the existing hierarchy. Orbit Place is distinct and supplies an explicit orbital velocity in the planet frame. Move starts from an owned unconnected leaf, preserves inertial derivatives through reparenting, and subtracts the carrier's change in velocity for the new offset. Moving 2 m farther along +X in the example requires a -1 m/s local-Y correction to cancel the extra carrier term. Orientation is intentionally part of the requested edit. [`relocate`](../../server/src/main/java/com/angellight/spacegame/server/ConstructionService.java#L165), [kinematic transforms](../../shared/src/main/java/com/angellight/spacegame/physics/KinematicTransform.java).

On the desktop, camera focus can remain parent-relative, with root-oriented camera axes. The part and its preview rotate together relative to the root; arrow movement remains camera-oriented. If the player chose a point on a moving part, its cached local pick can follow that part through motion, whereas the counterpart's latest pose may no longer agree. Native synchronization must transform poses, velocities and offsets consistently. [Rotating parent and accelerated thrust tests](../../src/test/java/com/angellight/spacegame/physics/SprintOrbitalConstructionTest.java) cover selected cases. The [sustained-spin measurement](../SPRINT_5_INTERACTIVE_CONSTRUCTION.md#sustained-flight-and-warp) documents a stress limit.

## H. Saving and loading

```mermaid
sequenceDiagram
    participant P as SaveLoadPanel on EDT
    participant Q as LocalSaves and command queue
    participant S as ServerLoop
    participant F as SaveStorage
    participant C as ClientLoop
    P->>Q: Click Save new, Confirm overwrite, or Load
    Q->>S: Queue local operation and return future
    alt Save
        S->>F: Serialize Java world and move file
    else Load
        Q->>C: Suspend outgoing gameplay while future pending
        S->>F: Parse and validate independent GameState
        S->>S: Install replacement, close old native space and renew peers
        S->>C: Send new session and first eligible publication
        C->>C: Clear old replica, apply world, repaint
    end
    S-->>P: Complete future observed on a later paint
```

Read [`SaveLoadPanel`](../../src/main/java/com/angellight/spacegame/app/ui/SaveLoadPanel.java) through `loadSelected` or `saveNew`, then [`LocalSaves`](../../src/main/java/com/angellight/spacegame/app/LocalSaves.java) through `ServerLoop.runLocalCommand`. [`SaveStorage.load`](../../shared/src/main/java/com/angellight/spacegame/serialization/SaveStorage.java#L142) presents an independent state only after parsing/validation. Read `installLocalState` for the world replacement, generation bump and snapshot reset. It sends the new session before completing the future, and the loop calls publication after local command completion. The asynchronous ClientLoop can therefore observe completion and publication in different steps. Native registration resumes on later advancing steps. [Desktop workflow test](../../src/test/java/com/angellight/spacegame/app/ui/ConstructionDesktopTest.java).

## I. Disconnecting

```mermaid
sequenceDiagram
    participant C as Client or socket worker
    participant T as Transport
    participant S as ServerLoop
    participant W as ConstructionService and Java world
    participant O as Remaining observers
    C->>T: Close socket or in-process endpoint
    T->>S: Disconnected event next intake
    S->>W: Drop peer and zero owned thruster throttle
    S->>S: Drop assignment, time, probe and admission state
    S->>W: Continue physics with retained components and links
    S->>O: Later publish remaining world
    T-->>C: ClientLoop clears replica if window still running
```

Explicit close, EOF or I/O failure uses [`QueuedTransport.disconnect`](../../shared/src/main/java/com/angellight/spacegame/network/transport/QueuedTransport.java#L156) to remove the link and queue an event. [`ServerLoop.forgetConnection`](../../server/src/main/java/com/angellight/spacegame/server/ServerLoop.java#L383) calls [`ConstructionService.disconnect`](../../server/src/main/java/com/angellight/spacegame/server/ConstructionService.java#L85), deactivates assigned components, removes session state and logs the reason. It retains construction geometry, links, inertia and motion, so an existing craft drifts after thrust stops. If the endpoint is the local app closing, launcher callbacks close both loops and release native resources instead of continuing a live world. A TCP client window can keep running with a disconnect notice. No automatically resumable account is consulted on restart. [Transport lifecycle tests](../../src/test/java/com/angellight/spacegame/network/transport/TransportTest.java).
