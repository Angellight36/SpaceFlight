# Physical hierarchy with Jolt

SpaceFlight owns the reference-frame tree, rigid component definitions, body state, connections and simulation clock. The connection graph supplies constraints and influences native world membership. A point link leaves both parent IDs intact. Each enrolled component has its own native body.

## Simulation boundary

`GameSimulation` prepares propulsion and gravity, integrates celestial motion, and advances construction through `JoltPhysicsSpace`. The physics space groups nearby or connected bodies and chooses a celestial or universe anchor for each local world. Local axes are inertial. The origin can translate and worlds can merge, split or rebase. Registered celestial bodies near a construction are kinematic proxies.

Preparation resolves each body's origin, orientation and center-of-mass motion in the native world. Force and angular loads are expressed in those axes. After Jolt advances contacts and constraints, results are exported in reference-frame depth order. Export reads a newly updated parent's motion for its physical children. External changes to pose or motion mark the binding for resynchronization. Changes to membership or point constraints retain unaffected native objects where possible.

## Construction and reparenting

A newly placed component starts with its requested origin and orientation in a chosen frame. With zero relative velocity and angular velocity it inherits the local motion of that frame, including tangential velocity at its placement point. The orbit site is a convenience for setting a circular tangential velocity above a planet. A deliberate relocation applies a new local pose and preserves inertial motion at the origin. A pure reparent operation preserves pose and motion and changes the local coordinates used to describe that state.

Client publications carry frame links and local poses. The renderer and picker use relative poses through the shared ancestor, retaining precision between nearby parts at astronomical distances. These client frames are presentation copies.

## Save and lifecycle

Saving retains authoritative components, parent IDs, point connections and motion. Loading reconstructs identities and hierarchy before endpoints are resolved. Native bodies and constraints are reconstructed as the restored world begins stepping.

`JoltPhysicsRuntime` initializes the Windows x64 ReleaseDp variant once per process. Each `JoltPhysicsSpace` owns its shared job system and allocator. Its local worlds own their bindings, shapes, constraints and collision callbacks. Closing or replacing the simulation releases those resources. Jolt positions and pivots use its double-position API. Velocities, shapes and timesteps remain native float values.

For authority, measurements and review decisions, see the [Sprint 5 report](C:\Users\antho\.codex\worktrees\construction3d\SpaceFlight\docs\SPRINT_5_INTERACTIVE_CONSTRUCTION.md).
