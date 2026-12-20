# Physical hierarchy with Jolt

## State ownership

SpaceFlight continues to own component identities, parent links, geometry, mass properties, connections, celestial state and snapshots. Jolt owns the construction-body rigid step, contact response and constraint solve. Every registered physical construction component has its own Jolt body. The connection graph does not create an aggregate body, and it does not alter the reference-frame tree.

`GameSimulation` prepares universe and component forces, runs the existing celestial integrator over `state.universe.bodies`, then advances construction bodies in the shared Jolt world. Construction-body motion is not integrated a second time by `PhysicsSolver`. Force components generate force once per substep before the Jolt step.

The synchronization boundary is implemented in [GameSimulation.java](C:\Users\antho\Desktop\devenv\Angellight\SpaceFlight\shared\src\main\java\com\angellight\spacegame\GameSimulation.java) and [JoltPhysicsSpace.java](C:\Users\antho\Desktop\devenv\Angellight\SpaceFlight\shared\src\main\java\com\angellight\spacegame\physics\JoltPhysicsSpace.java).

## Shared world and coordinate conversion

Each `GameState` has one `JoltPhysicsSpace`. Components that are connected or can collide therefore share a solver even when their parent frames differ. Celestial bodies registered for collision enter this same system as kinematic proxies. A component missing from the existing collision registry uses a no-collision object layer. Connected components remain eligible for contact response.

Jolt coordinates use Universe-aligned axes plus a fixed translation. Initialization chooses the first planet's center when one exists, otherwise another celestial center, otherwise the root position of the first registered construction body. The origin is not rebased during simulation. A one-time local translation reduces the coordinate magnitude while preserving the inertial axes.

Before stepping, each component's center-of-mass position, orientation and inertial velocity are resolved through its reference-frame ancestors and translated into Jolt coordinates. Forces, impulses and torque are rotated into the same axes. After stepping, the result is converted back to the component's immediate parent frame. Dynamic components are exported parent-first, so a physical child is made relative to its parent's newly synchronized state. A component under a moving parent therefore retains the Jolt-computed inertial motion without implicit acceleration or angular compensation.

External edits to a physical body's pose, motion or mass properties increment its state revision. Reparenting also marks the state changed. The next synchronization resets that native body from SpaceFlight state while preserving the existing parent-relative semantics. Reparenting tests check world pose and motion before and after the hierarchy change.

## Planar shapes, mass and constraints

Each native body uses `EAllowedDofs.Plane2D`, allowing translation in X/Y and rotation about Z. Circles map to spheres viewed in that plane. Boxes and convex polygons map to thin convex hulls. `CompoundGeometry` maps to a static compound of supported child shapes. Shape geometry is shifted by the SpaceFlight center of mass, and the SpaceFlight mass and planar moment of inertia override Jolt's calculated values. No three-dimensional gameplay or rendering state is introduced.

One `PointConnection` maps to a Jolt point constraint and permits relative rotation. Two or more connections with distinct planar anchors on both endpoints map to one Jolt fixed constraint. This keeps the externally visible effect of the starter's two-point attachment without retaining a custom constraint matrix or adding duplicate native joints. The authoritative `PointConnection` objects remain in the construction registry. Chains, branches, loops, connection removal and contacts between connected bodies are covered by Jolt-facing tests.

The mapping is implemented in [JoltShapeFactory.java](C:\Users\antho\Desktop\devenv\Angellight\SpaceFlight\shared\src\main\java\com\angellight\spacegame\physics\JoltShapeFactory.java). The existing [ConstraintGeometry.java](C:\Users\antho\Desktop\devenv\Angellight\SpaceFlight\shared\src\main\java\com\angellight\spacegame\physics\ConstraintGeometry.java) remains because the celestial parent-relative integrator uses its relative acceleration and difference calculations.

## Precision and limits

The runtime selects Jolt JNI 8.0.0's Windows x64 `ReleaseDp` native variant. The double-precision `RVec3` boundary carries world positions and constraint pivots. Shape vertices, mass and inertia overrides, forces, impulses, velocities, angular values and the timestep use Jolt's float-based Java APIs. SpaceFlight stores its own parent-relative state in doubles. A regression with a `10^12` m parent translation confirms that local body motion and connection geometry survive synchronization.

The Jolt origin remains fixed after creation. The current implementation has no automatic physics-space partition, dynamic origin rebase, or body/island transfer between spaces. Components remain in the same world as they travel, including when their nearest celestial body changes. Extremely large coordinate ranges or very long-distance travel can eventually hit Jolt's supported bounds or expose precision limits in SpaceFlight's double-based root transforms. Those limits have not been measured beyond the large-parent regression.

Construction serialization is still rejected by the existing serializer because component and connection persistence is undefined. Celestial-only save/load remains independent of Jolt native IDs and world state.

## Native ownership and platform scope

`JoltPhysicsRuntime` loads and initializes the native factory once per process. The extracted DLL directory is process-specific so an isolated headless JVM or another application process does not try to overwrite a library already loaded by a different process. Each `JoltPhysicsSpace` owns its native world, worker pool, temporary allocator, body handles, shapes and constraints. `GameSimulation.close()` releases the world; the server and headless loops close simulations on shutdown and when replacing state.

The current dependency and loader target Windows x64 only. Linux, macOS and ARM native artifacts are not configured on this branch. A process restart releases the native library mapping. The per-process extracted DLL files remain in the build-native directory until the build directory is cleaned.

For the migration architecture, measurements and remaining limitations, see [JOLT_2D_MIGRATION.md](C:\Users\antho\Desktop\devenv\Angellight\SpaceFlight\docs\JOLT_2D_MIGRATION.md).
