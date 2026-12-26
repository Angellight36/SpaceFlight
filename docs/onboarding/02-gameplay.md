# 2. The gameplay backend

[Book index](ARCHITECTURE_ONBOARDING.md) · [Previous: application](01-application.md) · [Next: world](03-world.md)

A player can enter an orbital sandbox, choose an editing frame, create and arrange individually simulated components, connect them, bind and operate thrusters, and request time acceleration. The integrated launcher additionally exposes local world saves. These verbs form a playable loop without a character or a preassigned vehicle. A beam orbiting a planet has physical state. Whether this peer may remove the beam, and how that request is validated, are gameplay policy.

## Where the rules live

The strongest gameplay boundary is [`ConstructionService.apply(long player, ConstructionRequest request)`](../../server/src/main/java/com/angellight/spacegame/server/ConstructionService.java#L93). It holds `Peer` records, ownership and world generation, validates edit payloads and mutates [`ConstructionRegistry`](../../shared/src/main/java/com/angellight/spacegame/construction/ConstructionRegistry.java). `ServerLoop` owns this service and orchestrates timers, connections, time acceleration, optional training assignments and local save commands. `MessageHandler` handles admission and packet dispatch. `WorkshopControls` owns the interaction workflow and builds requests using published state. Presets, attachment geometry, force production and serialization live in shared code.

That is a recognizable gameplay backend for construction, with a packet-shaped interface. It is package-private, does not schedule itself, and has no public in-process facade covering the whole game. `ConstructionRequest.Edit` gives a useful domain vocabulary, while the containing record carries generation and sequence and also implements the gameplay packet contract. Saving follows a separate future-returning local API. Changing the desktop input mechanism need not change what the server permits. A lower-level call directly to `ConstructionRegistry` can manufacture bodies for fixtures but bypasses ownership, placement policy and network ordering.

### What “player” means today

| Meaning | Actual owner and lifetime |
| --- | --- |
| Connected peer | A `long` allocated by transport. `ConnectionManager` tracks pending or admitted IDs. Protocol admission represents a compatible connected client. |
| Construction participant | `ConstructionService.Peer` stores the welcome session and most recent sequence. The server uses connection ID as its owner value in the component-to-owner map and in published construction metadata. |
| Starting location | Welcome has universe ID, generation, first eligible update, orbit frame and point. The first planet, if present, supplies an orbital site at 1.5 radii. Peers receive different azimuths using the golden angle. With no planet the site frame is absent and the point defaults to zero. |
| Controlled construction | The owned components and their persistent `ThrottleBinding` values control sandbox authority. The training factory separately creates a `ControlAssignment` and assigns an ordered list of thruster IDs. |
| Selection and view | `EntityInspection` owns observed entity/reference. Workshop holds selected editing frame, proposed pose, marked endpoint, pending result and ghost. Camera retains its own target and pivot. UI selection can change without a server message. |
| Persistent player identity | No account, saved controller membership, avatar or per-user preferences. Component and point IDs persist with the world. The first join after service install (initial start or load) receives the already existing components. |

Disconnect removes the peer record, zeros that owner's thrusters, clears optional training controls, time request and diagnostic state, and leaves components and their owner tags in the running world. A new connection has a new ID and site. It cannot claim the previous disconnected peer's components via the ordinary join path. Save/reload reconstructs ownership from the new set of sessions, assigning the world contents to the first peer that rejoins during installation. Those semantics make sense for one integrated player and require a product decision before introducing long-lived multiplayer ownership.

A future physical character could be a distinct entity with a persistent or session-scoped control association. Its body, body frame and view target would have different lifetimes. The existing peer record would still represent a connection. The choices of which entity the player may control, whether the character is necessary for construction, and what the camera observes are independent decisions.

## Operation catalog

**Access key.** “Packet” is device-independent over either transport after admission. “Local” is a Java operation against the in-process server. “Client” is a desktop interaction state which a headless peer can replace with its own choice. `ConstructionRequest` sequences must strictly increase within the active session and generation. The service records a new sequence before validating the edit, so retrying a validation failure uses a new number. Stale and invalid construction edits return `ConstructionResult(accepted=false, entity=-1, message)`. Accepted placement includes the new component ID. Other accepted edits use `-1`. Successful throttle edits omit the result packet in normal routing.

| Operation and inputs | Authority, validation, result | Access |
| --- | --- | --- |
| Join with compatible protocol response | `ConnectionManager.completeHandshake` checks the challenge and deadline. `ObserverHandler.authenticated` calls `ConstructionService.join`, sends site/session, and schedules a publication. Failed admission closes the peer. | Packet |
| Choose an editing frame | `WorkshopControls.chooseFrame` sets client frame, orbit flag, offset and camera. No server operation until an edit supplies a frame ID. `ConstructionService.frame` resolves the authoritative frame and restricts component frames to the owner. An inspected object being visible does not grant permission. | Client, validated by Packet edit |
| Choose a part | The six immutable `ComponentPreset` values supply shape and nominal mass. A preview changes only client state. The current packet chooses a preset and pose, with no arbitrary mesh submission. | Client or Place payload |
| Translate and rotate before creation | The proposal carries a finite local position and quaternion. In orbit mode the server adds the welcome offset and supplies orbital velocity. Orientation and position are committed together. | Client or Place payload |
| Create and place | `create` validates frame, optional orbit site, above-surface requirement and collision overlap. `JoltPlacement.requireClear` permits contact and rejects penetration above 2 mm. On success the preset instantiates it, allocates an ID, sets pose/velocity, enrolls physics and collision, and records ownership. A later snapshot exposes it. | Packet |
| Move or rotate an existing component | `relocate` requires ownership, no links and no child reference frames. It excludes the moving body from overlap checks, disallows using itself as frame, preserves inertial motion through reparenting and compensates moving the origin in a rotating frame. Rotation is part of the same pose edit. It updates the existing ID. | Packet |
| Remove a component | `remove` requires the component and all direct child components to be owned. Reparents children to the removed body's parent, removes attached links, physics, collision and identity registration, and the owner entry. No inventory refund or resource cost. | Packet |
| Point connection | `Attach(first,second,point,normal,POINT)` requires two distinct owned, physics-participating bodies. First body's local point must map to a compatible point on or near both shapes. Reject missing/zero normals, duplicate anchors and insufficient frame round-trip precision. Registers one durable point pair. | Packet |
| Hinge | Same validation with `HINGE`. A derived tangent contributes a second point within the shared patch. Jolt derives a hinge axis from the independent pair. | Packet |
| Rigid connection | `RIGID` contributes a third non-collinear point. A fixed native constraint can result. Linking does not merge bodies or set parentage. | Packet |
| Remove connections | `Detach(first,second,pointId)` requires ownership of both. `-1` removes all between them; an explicit point ID removes only that link. Reject if no match. A partial removal can change the rank of the native joint. | Packet |
| Configure thruster | `Configure(component,binding,direction,maximumForce)` requires an owned `ForceComponent`, finite nonzero local direction and maximum force in 0–10,000,000 N. Normalizes direction, updates cap, sets binding and zeros active throttle. The app point is part of the component definition and is not set by this request. | Packet |
| Assign a control | Same `Configure` packet supplies a nullable `ThrottleBinding(channel,polarity)`. It associates a thruster with a logical signed channel and persists in saves. Binding a keyboard key to a channel remains hardcoded client policy. | Packet |
| Apply or release thrust | `Throttle` accepts a finite scalar in [-1,1]. A null channel targets one owned thruster, otherwise the service updates matching owned thrusters with their polarity. Last accepted write wins. Zero releases. Training `ComponentControlPacket` instead requires a matching assignment permit and updates that specific force component. | Packet |
| Set time acceleration | An admitted peer sends `TimeAccelerationPacket`; packet and server validate nonnegative, finite and representable duration. The minimum active request is effective. Zero pauses advancement while intake and publication continue. | Packet |
| Save, overwrite, or load | `ServerLoop.requestLocalSave/Load` validates the local transport, queues work, and completes a future. `SaveStorage` validates filename, format and payload. Successful load replaces the simulation and resets construction sessions. Offline `HeadlessMain` can also load and save. | Local, offline CLI |
| Disconnect | Close endpoint or receive termination, then `ServerLoop.forgetConnection` and `ConstructionService.disconnect` drop peer control and zero throttle. Physical construction stays in the world. | Transport |

The authoritative position is the resolved frame pose at the processing tick. A rendered ghost or successful enqueue has no physical effect. There is no build-resource economy, persistent territory policy, undo log, public remote save request, or live repositioning of an attached part in the regular backend. Packet classes for fire, respawn and older assignment affordances are evidence of protocol or historical scaffolding. The production dispatcher of this revision does not activate fire or respawn, and `ClientLoop` does not invoke `WeaponControls`. [Request records](../../shared/src/main/java/com/angellight/spacegame/network/ConstructionRequest.java), [dispatcher](../../server/src/main/java/com/angellight/spacegame/server/MessageHandler.java), [placements](../../shared/src/main/java/com/angellight/spacegame/physics/JoltPlacement.java).

### Example: creation across the policy boundary

```java
JoltPlacement.requireClear(state, parent, position, rotation, request.preset().geometry(), null);
PhysicalComponent body = request.preset().create(state.construction, parent.getID());
body.setPosition(position);
body.setOrientation(rotation);
```

The order matters. Preview does not allocate an authoritative ID. The instantaneous overlap test runs against registered colliders at the server's current pose. Only afterward is the component installed. Subsequent physics and collision registration are separate operations. The wire response tells the client which ID to look for and the full publication supplies what it will draw. In a rotating frame the same local proposal describes the same relative contact region while its absolute position changes. [Native lifecycle](03-world.md#the-native-lifecycle) · [Walkthrough D](12-walkthroughs.md#d-creating-a-component).

## Device independence and headless access

An automated peer can connect, read welcome/snapshots, select IDs and use exact relative coordinates, send edit and control packets, observe results and close. Server-side physical and permission checks are the same regardless of whether a mouse produced the coordinates. An in-process integration fixture can also invoke server save operations, or a package-level test can call the service directly. [Construction service tests](../../src/test/java/com/angellight/spacegame/server/ConstructionServiceTest.java), [transport integration tests](14-reference.md#g-guided-source-reading).

A headless TCP client has no equivalent of the desktop pixel picker, preview gizmo, file controls or camera, and those local affordances are unnecessary for constructing specified geometry. The built-in offline runner provides stepping and file I/O but no interactive command REPL. Thus the meaningful authoritative construction and flight operations are usable without devices, but an end-to-end headless user application would need a client adapter and a decision about which authority can save. The useful future split is between a peer's game intent and its device mapping. A second physics API would bypass the very rules a headless player needs to exercise.
