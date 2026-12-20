# Jolt contact and connection model

Jolt is the authoritative construction-body contact and connection solver in this
experimental branch. SpaceFlight retains component identity, physical properties,
collision registration and `PointConnection` records. `JoltPhysicsSpace` maps
registered components into one native planar world and copies resolved state back
to their existing parent frames.

## Contacts

Collision registration controls whether a dynamic component uses Jolt's dynamic
collision layer or a no-collision layer. Registered celestial bodies are
kinematic collision proxies. A registered collidable remains eligible for contact
with another component even when the two components are connected. No
connected-body collision suppression is applied.

Circle geometry maps to a sphere constrained to the XY plane. Boxes and convex
polygons map to thin 3D convex hulls, and compound geometry maps to a static
compound of supported child shapes. SpaceFlight supplies mass and planar moment
of inertia. Jolt resolves overlap, contact velocity and restitution as part of
its normal update. The current branch does not expose persistent contact forces
or detailed contact events to damage and presentation systems.

## Connections

Each `PointConnection` is grouped by its pair of endpoint component IDs. A group
with one point maps to one Jolt point constraint, which fixes the anchor positions
and allows relative rotation. If two records have distinct planar anchors on
both endpoints, the pair maps to one Jolt fixed constraint. Additional records in
the same pair remain authoritative in the construction registry, while the native
constraint uses a distinct pair of anchors to represent the rigid planar result.
Removing or changing the connection set rebuilds the native constraint set.

The native mapping does not aggregate components into a rigid assembly. Every
construction component remains a separate body and keeps its SpaceFlight ID.
Elasticity, strength-limited failure and structural damage are outside this
experimental migration.

## Tests and limits

`JoltPhysicsSpaceTest` covers shape conversion, planar movement, force and
off-center torque, single-point and two-point constraints, connected topologies,
connection removal, contact restitution, collision registration and reference
frame synchronization. `StageFourPhysicsTest` retains starter construction,
orbital, propulsion and contact regressions. Passing tests verify the tested
fixtures and do not establish long-duration gameplay stability.

The measured connection error for the 500-component connected-thrust fixture was
9.58e-6 m after its 30 measured steps. The Jolt contact listener reported zero
penetration for that fixture. These are run-specific results, not a universal
constraint tolerance. The benchmark details and timings are in
[PHYSICS_PERFORMANCE.md](C:\Users\antho\Desktop\devenv\Angellight\SpaceFlight\docs\PHYSICS_PERFORMANCE.md).
