# 3. World state and physics integration

[Book index](ARCHITECTURE_ONBOARDING.md) · [Previous: gameplay](02-gameplay.md) · [Next: input](04-input.md)

The server owns a Java world, and Jolt integrates local sets of bodies for a substep. A component is still the same game object if its Jolt body is rebuilt in another native world. The client receives values derived from the Java world at a publication boundary. It never acquires the ability to mutate that world by holding a snapshot.

```mermaid
flowchart LR
    S[ServerLoop] --> GS[GameSimulation]
    S --> CS[ConstructionService permissions]
    GS --> G[GameState]
    CS --> G
    G --> I[ID generator and identity resolver]
    G --> U[Universe and celestial membership]
    G --> C[Construction registry and point pairs]
    G --> P[Physics and collision membership]
    GS --> JP[JoltPhysicsSpace]
    JP --> LS[Local worlds, body bindings and constraints]
    P -->|membership, loads and pose revisions| JP
    LS -->|substep result, parent relative| P
    G --> SN[SnapshotGenerator]
    SN --> ED[Client snapshot and retained scene]
    G --> SV[Save codecs]
```

## Identity, membership and frames

[`GameState`](../../shared/src/main/java/com/angellight/spacegame/GameState.java) creates its own [`IDGenerator`](../../shared/src/main/java/com/angellight/spacegame/IDGenerator.java) and [`IdentityRegistry`](../../shared/src/main/java/com/angellight/spacegame/IdentityRegistry.java). Allocation and lookup are different duties. The allocator issues numeric IDs and restores the issuance position on load. The resolver maps IDs to objects and supplies typed frame lookup. The universe is a root reference frame. [`UniverseGenerator`](../../shared/src/main/java/com/angellight/spacegame/world/UniverseGenerator.java) populates the selected celestial environment. `Universe` owns celestial registration, sharing the state's physical and collision registries. Membership in `ConstructionRegistry`, physics, collision, and identity are separate roles. Physics can integrate a body with no collision registration. Publication enumerates physics membership. Construction edits use the construction registry to coordinate these roles.

A **frame** is an origin with axes. Each parent link stores a local transform, with physical frames also exposing relative motion. If `p_parent = t + R * p_child`, composition through parents is ordinary rigid spatial algebra. [`FrameHierarchy`](../../shared/src/main/java/com/angellight/spacegame/physics/FrameHierarchy.java) and [`ReferenceFrameTransform`](../../shared/src/main/java/com/angellight/spacegame/physics/ReferenceFrameTransform.java) resolve between frames through their common ancestry. `SpatialTransform` acts on positions, directions and orientations. `KinematicTransform` also carries velocity and acceleration terms. For a rotating parent, an offset `r` contributes `ω × r` to inertial velocity even when relative velocity is zero. Acceleration includes Euler `α × r`, centripetal `ω × (ω × r)` and Coriolis `2ω × v_rel`. Reparenting and moving an origin therefore require more than copying its local coordinates.

The body has geometry plus inertial properties. Geometry describes the shape in the component origin frame. Mass, center and inertia describe how loads translate and rotate it. Presets use shape mass properties, while instance fields carry the actual definition. Jolt internally shifts to the center of mass, so a local attachment measured from the component origin must be offset by its center before native constraint creation. Parent-child placement and connection membership are independent. Two siblings can be fixed together and a child can orbit its moving parent without a weld. [`PhysicalComponent`](../../shared/src/main/java/com/angellight/spacegame/construction/PhysicalComponent.java), [`GeometryMassProperties`](../../shared/src/main/java/com/angellight/spacegame/geometry/GeometryMassProperties.java).

## One authoritative update

[`ServerLoop.update`](../../server/src/main/java/com/angellight/spacegame/server/ServerLoop.java#L137) drains transport events, executes local commands, dispatches gameplay messages, expires handshakes and computes effective warp. A successful load cuts that tick short after installing the replacement and invoking publication. Otherwise `GameSimulation.advance` repeats the following once per subdivision if time is advancing.

1. Prepare universe forces and ask physics-enrolled `ForceComponent` objects to generate their current loads. `ForceComponent.generateForce` scales its local unit direction by signed throttle and maximum force. `applyForce` accounts for moment arm about center of mass. Gravity adds pairwise effects using registered bodies and frame transforms. [`GravitySolver`](../../shared/src/main/java/com/angellight/spacegame/physics/GravitySolver.java).
2. Capture celestial acceleration for the post-update correction. On the final subdivision, the server's observer copies prepared force and torque diagnostics before the accumulators are consumed. This sample and the final pose can have different simulation times.
3. Integrate celestial forces with `PhysicsSolver.integrateForces`, prepare native local worlds in the old frame arrangement, advance celestial positions, run the Jolt worlds, and correct celestial velocity using the refreshed gravity. Advance the Java simulation clock once the substep finishes.
4. Outside the physics loop, the server may export and serialize a full publication. At zero warp, the clock and native steps stand still while edits, connection state and publication continue. [`GameSimulation.advance`](../../shared/src/main/java/com/angellight/spacegame/GameSimulation.java#L41), [timing](10-time.md).

### The native lifecycle

[`JoltPhysicsRuntime.initialize`](../../shared/src/main/java/com/angellight/spacegame/physics/JoltPhysicsRuntime.java#L20) loads Windows x64 Dp JNI once per JVM on first use and sets up Jolt's factory, registered types and cleaner. The default extracted DLL path is under `build/native-libraries/jolt-dp/<pid>`. `JoltPhysicsSpace` lazily owns the native job pool and temporary allocator. Dp applies to native positions. The code still converts orientations, linear and angular velocities, forces and time to single-precision values on native calls. The nearby coordinate origin is important even with a double position type.

[`JoltPhysicsSpace.prepareStep`](../../shared/src/main/java/com/angellight/spacegame/physics/JoltPhysicsSpace.java#L82) watches registry/link revisions, hierarchy changes and spatial limits. It groups registered components by link connectivity, then considers nearby interacting groups, relative travel and anchors. It can reuse local worlds, rebase or reassign members, and add nearby celestial proxies. The joining and rebasing heuristics use 2,000 m and 5,000 m respectively. Membership/coordinate partitioning and collision detection are separate responsibilities. The partition heuristics are no proof against tunneling. The solver uses two internal collision steps per Java physics subdivision. World capacity and native errors are surfaced, and a failed space is treated as failed rather than routinely retried.

[`JoltLocalSpace`](../../shared/src/main/java/com/angellight/spacegame/physics/JoltLocalSpace.java) holds the native physics system, filters, listener, bindings and pair constraints. `prepare` refreshes definitions, creates missing bodies, resets native poses when authoritative edits changed the revision, stages loads, and synchronizes joints. The world gravity is zero because SpaceFlight submits the relevant forces and frame terms. `advance` moves kinematic proxies, runs native jobs, then exports integrated dynamic bodies in hierarchy depth order through updated reference transforms. It clears Java loads and impulses after use. Pose, velocity and acceleration are available on Java objects again at the outer boundary, enabling snapshots, storage and transfers. The local simulation's coordinate origin and native body handles are transient.

**Connections.** `syncJoints` groups `PointConnection` records by unordered body pair. `constraintBasis` picks one, two distinct, or three non-collinear point pairs. `createJoint` maps that rank to point, hinge or fixed settings with local center-of-mass endpoints. One point fixes coincident position and leaves body rotation free. Two distinct points preserve an axis and permit rotation about it. Three non-collinear points constrain relative orientation as well. An attachment cluster is still several Java records and one native constraint for the pair. A topology change replaces the affected constraint when its selected basis changes. Removal retires constraints before their bodies. Close disposes all local systems and then the shared job resources. The global Jolt runtime is initialized for the process lifetime.

## Five representations of a part

| Representation | Typical contents | Authority and consumer |
| --- | --- | --- |
| Preset or component definition | Geometry, mass, inertia, center, optional thruster settings | Preset is a factory choice. The instance is authoritative after construction. |
| Physical component and point records | Persistent game ID, parent, local motion, enrollment flags and links | Java game state between steps. Used by policy, physics synchronization and storage. |
| Native body and constraint | Shape, solver-space coordinates, collision class, velocities, contact and constraint internals | Jolt owns numerical integration during a native step. Handles stay inside the local world. |
| Snapshot and scene object | Published ID, inertial observations, parent-relative pose, geometry and colors, force/connection/propulsion observations; mesh and last raster pose in client | Snapshot is immutable-by-contract observation. Client state derives view geometry and selection from it. Local preview has its own editable pose. |
| Save representation | Versioned text records of the authoritative definition, state, identities and registration | Reconstructs Java world and native state on future stepping. Solver warm state, client and session objects have no save representation. |

[`SnapshotGenerator.publish`](../../shared/src/main/java/com/angellight/spacegame/snapshot/SnapshotGenerator.java#L74) constructs `PhysicsSnapshot` in universe axes for diagnostics and `FrameSnapshot` for parent-relative rendering. If an immediate parent is not published, the exporter collapses to an available physical ancestor or universe. The same entity carries visual geometry, orbit/inspection data, optional construction and force samples. Motion and render geometry travel separately even when in the same packet. [Chapter 9](09-networking.md) follows the values from publication to client. [Chapter 11](11-persistence.md) follows the alternative path into a file.
