# Rigid contact model

`RigidCollisionAdvancer` is the sole authoritative collision implementation used
by `GameSimulation`. A collider owns its convex geometry proxy, static and kinetic
friction coefficients, and restitution. Geometry is fixed during simulation;
mass and structural strength are owned by their respective physics components.

## Impact and sustained contact

`RigidCollisionDetector` performs read-only current-state and swept trajectory
queries. `RigidCollisionAdvancer` splits a prepared interval at the earliest
closing impact, resolves simultaneous impact constraints, and continues through
the remaining interval. Restitution applies only to newly closing impacts.
Impact friction uses the combined collider coefficients and contact-point angular
velocity.

Pairs that remain touching use unilateral normal support and Coulomb friction.
Static friction keeps a contact from slipping when its required tangential force
fits the static limit. Kinetic friction opposes sliding and transitions back to
static support at predicted zero-slip times. Contact response uses each body's
translational and rotational effective mass in universe axes and preserves
prepared external forces across event segments.

Initial overlaps receive rigid pose and velocity correction. The solver does not
store compression, deform collider geometry, generate spring or dashpot forces,
or disable a collider after failure. If a candidate cannot be resolved within
the solver's numerical limits, it throws `CollisionResolutionException` instead
of advancing beyond the unresolved contact. `ServerLoop` catches that failure,
pauses authoritative simulation time, and publishes the pause state.

## Structural damage and wrecks

Structural properties are separate from collider response. `StructuralMaterial`
and `StructuralIntegrity` provide strength, fatigue, and progressive weakening.
The rigid solver reports resolved impact impulses and sustained contact loads to
`MechanicalDamageSystem`, which estimates impact stress and applies continuous
loads at solver-safe event boundaries. Structural failure can destroy projectiles
or turn a spacecraft into a collidable wreck. Wreck conversion keeps the rigid
collider active; authoritative respawning replaces the controllable spacecraft
without removing the wreck from the world.

## Observations and work counters

`CollisionSnapshot` contains the collider's bounding radius, kinetic energy,
current contact point offsets, normals, and solved support forces. It does not
represent one-shot impact impulses as forces. The contact overlay and inspection
readout use these immutable observations. `RigidCollisionAdvancer.Work` reports
trajectory checks, sweep iterations, impacts, constraint and friction iterations,
overlap corrections, convergence failures, search-limit hits, and integrated
segments for the latest simulation update.

## Regression coverage

Rigid response and detection coverage lives in `RigidCollisionDetectorTest`,
`RigidCollisionResponseTest`, `RigidCollisionAdvancerTest`,
`RigidPersistentContactTest`, and `RestingSurfaceTest`. Structural damage,
projectiles, persistence, respawning, networking, and rendering are exercised by
their existing integration tests. The R8 migration note records removed legacy
fixtures and the current known regression results. Rotating-surface face/vertex
drift remains a separately documented deferred investigation in `TODO.md`.
