# 11. Persistence and lifecycle

[Book index](ARCHITECTURE_ONBOARDING.md) · [Previous: time](10-time.md) · [Next: walkthroughs](12-walkthroughs.md)

A save preserves the Java world at a simulation boundary. A protocol snapshot is a client observation and includes view and diagnostic data. Replay would require a history of input or state transitions. None of these formats are interchangeable.

## The saved state

[`SaveStorage`](../../shared/src/main/java/com/angellight/spacegame/serialization/SaveStorage.java) stores named UTF-8 text files. `SerializationBuffer` emits structured values. `SerializationParser` parses the text, `DataNode` exposes typed data, and `GameSerialization.createRegistry` registers explicit codecs. `DeserializationContext` provides the allocator, identity registry and restored definitions needed for object references. `GameState.Codec` persists its ID, allocator, universe, environment, clock and construction block. `Universe.Codec` and `CelestialBody.Codec` restore the celestial definitions and motion with parent relations. [`GameState`](../../shared/src/main/java/com/angellight/spacegame/GameState.java), [`Universe`](../../shared/src/main/java/com/angellight/spacegame/world/Universe.java), [codec registry setup](../../shared/src/main/java/com/angellight/spacegame/GameSerialization.java).

[`ConstructionSave`](../../shared/src/main/java/com/angellight/spacegame/construction/ConstructionSave.java) writes a **construction block version 1**. The overall state is a named `GameState` record. Version 1 is distinct from protocol 6. The codec can handle a missing Construction field by leaving it empty, but there is no general old-version migration promised. Components store identity, parent, kind, geometry, mass, center, inertia, pose, relative linear/angular velocity and acceleration, registry participation, friction/restitution and optional mass geometry. Thrusters store local application point, direction, maximum force and channel/polarity when bound. Links store their own identity, endpoint IDs, local attachment points and maximum force. Native body handles, constraint caches and integrator work arrays are absent.

The format preserves persistent gameplay configuration such as binding a named channel. Active throttle is transient, initially zero on reconstructed thrusters. Ownership, handshake data, camera, selected targets and work frames, preview, keyboard/controller bindings, UI settings, graphics and audio preferences are not represented. The camera and HUD can use defaults from the new environment and reselect a published component. A future local preference file could own user display/input/audio choices independent of the saved world. A durable player assignment would need an explicit gameplay and ownership lifecycle decision.

## Save request and file replacement

1. `SaveLoadPanel` creates a timestamped unique name for Save new, or asks for a second activation on the selected file before Overwrite. It calls `LocalSaves.save`. App default is `user.home/SpaceFlight/saves`, with `spaceflight.saveDirectory` for the integrated launcher.
2. `ServerLoop.requestLocalSave` queues a command and returns a future. The normal TCP server rejects this in-process API. At the next update boundary `runLocalCommand` builds the authoritative state text under the update monitor. Disk I/O therefore delays that update. Directory listing initiated by the panel has a separate client-side path and does not read mutable world state.
3. `SaveStorage` validates a single filename, including reserved device names and trailing dots/spaces. It requires an appropriate directory and regular file without following the checked file entry. It writes a sibling temporary file. Overwrite requests `ATOMIC_MOVE` with replacement and reports failure when the filesystem cannot meet the move. Save new does a plain move with no replace option. Both clean up their temp file after handled errors. This is completed-file replacement behavior, with no explicit fsync guarantee stated by the implementation.
4. The server resolves the future. `SaveLoadPanel.prepareFrame` checks completion and updates the status and list. An exception from serialization, storage or the stopped server yields feedback rather than updating the save selection as if successful.

## Load and reconstruct

1. `LocalSaves.load` queues a file and tells `ClientLoop` to hold outgoing gameplay while the future is pending. Camera and input routing still run. The server's local command executes before dispatching its collected messages.
2. `SaveStorage.load` reads and parses the text and uses explicit codecs and typed value conversion. A fresh resolver and allocator are built. The construction loader checks version, issued IDs, topology and available parents, restores component hierarchy and registries first, and then validates and restores attachment definitions. Invalid input during this phase fails the future before installing the new world.
3. `ServerLoop.installLocalState` creates a new `GameSimulation`, assigns it and closes the old native space. It clears training assignments, resets the construction service to the new generation, rejoins the admitted connections, and creates a new snapshot generator. The replacement tick does not advance the new simulation before its first publication. Saved time and current session warp policy have separate lifetimes. The first advancing steps recreate necessary native bodies, shapes and constraints from authoritative Java registrations.
4. `ClientLoop` receives the new session, clears the old replica, assigns the update floor and publishes the newest eligible world into its view. Workshop can reselect and follow a restored owned component once it appears, and thrust re-arms after sampling neutral controls. A future completing means the server installed the Java world. Client presentation follows at its own step. With malformed-file failures the existing world remains installed. This is not an all-encompassing transaction around all possible failures after replacement or native stepping.

```mermaid
flowchart LR
    U[Save panel] --> Q[Server local command queue]
    Q --> C[Exclusive tick boundary]
    C --> W[Encode Java world and move temp into place]
    C --> R[Decode and validate independent Java world]
    R --> I[Install, close old native state, renew sessions]
    I --> P[Publish new replica]
    I --> N[Rebuild native bindings on advancing steps]
    W --> F[Complete future for panel]
    I --> F
```

Offline `HeadlessMain` uses the same `SaveStorage` before creating its simulation and can save at the end of the scoped run. It does not run a construction session or client replacement. Dedicated TCP launch generates a world at startup, and the client launcher has no remote save/load controls. [Save/load integration](../../src/test/java/com/angellight/spacegame/network/LocalSavesTest.java), [construction save contracts](../../src/test/java/com/angellight/spacegame/construction/ConstructionSaveTest.java), [walkthrough H](12-walkthroughs.md#h-saving-and-loading).
