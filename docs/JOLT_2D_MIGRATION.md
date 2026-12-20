# Experimental Jolt 2D migration

This report records the initial migration. The current local-world ownership,
frame synchronization, constraint lifecycle and updated measurements are in
[Jolt 2D refinement](C:\Users\antho\Desktop\devenv\Angellight\SpaceFlight\docs\JOLT_2D_REFINEMENT.md).
The fixed-origin and single-world descriptions below refer to the initial
implementation.

## Result and recommendation

This branch replaces SpaceFlight's custom construction-body connection and
collision solvers with Jolt JNI 8.0.0 in its Windows x64 `ReleaseDp` variant.
Every physical construction component remains a separate SpaceFlight component
and Jolt body. There is no spacecraft, assembly, rigid-assembly or component
aggregation type.

The benchmark shows a clear tradeoff. The custom implementation is cheaper for
sparse and independently-thrusting bodies. Jolt is slower in those fixtures with
one worker, with the largest observed slowdown about 3.94 times for 500 sparse
bodies. At 10 sparse bodies, Jolt adds about 0.143 ms per substep in this short
run. Constraint- and contact-heavy fixtures favor Jolt by about 1.97–1,239 times
in the measured overlap. The large ratios include very slow custom 100-body
constraint fixtures and should not be read as general throughput forecasts.
These results support Jolt for connected construction and contact mechanics,
while they do not establish a performance win for a small starter craft, final
server capacity, or other operating systems.

The code-count report below separates deleted mechanics from synchronization,
native integration and test work. Jolt reduces the bespoke solver implementation,
while the boundary code and dependency add new responsibilities. A net line
reduction is therefore not the only measure of complexity.

## Ownership and update path

SpaceFlight remains authoritative for component IDs, geometry, mass and inertia,
connections, collision registration, parent frames, celestial motion, snapshots
and save policy. Jolt owns construction-body integration, point/fixed constraint
solving and collision response. A `GameState` owns one `JoltPhysicsSpace`.

At each physics substep, `GameSimulation.advance(...)` updates celestial forces,
generates registered construction force components, applies gravity, advances the
existing parent-relative celestial integrator and then advances Jolt. This keeps
construction components out of the old `PhysicsSolver` motion loop.

The force handoff in `GameSimulation` is intentionally small:

```java
for (Component component : state.construction.getComponents()) {
    if (component instanceof ForceComponent force && state.physics.contains(force)) {
        force.generateForce();
    }
}
celestialMotion.integrateForces(dt);
celestialMotion.integrateMotion(dt);
physics.step(dt);
```

`GravitySolver` still prepares forces for the registered physical bodies. The
existing `PhysicsSolver` is retained for celestial bodies, not construction
motion. `ConstraintGeometry` remains for that parent-relative celestial path.

## Native body and shape mapping

Every registered `PhysicalBody` construction component gets one Jolt dynamic
body. Collision-only components and registered celestial bodies get kinematic
proxies. An unregistered construction component receives a no-collision object
layer. SpaceFlight's IDs map to transient Jolt body IDs for the lifetime of the
space.

All dynamic bodies use `EAllowedDofs.Plane2D`. Circles map to spheres, boxes and
convex polygons map to thin 3D convex hulls, and compound geometry maps to a
static compound of the supported children. Shapes are shifted by the SpaceFlight
center of mass. Domain mass and planar moment of inertia are supplied to Jolt
instead of relying on volume-derived values.

One `PointConnection` maps to a point constraint. Two records between the same
component pair, with distinct anchors at both endpoints, map to one fixed
constraint. Extra point records remain in the authoritative construction graph.
Connected components still collide when their collision registry entries say
they should. No constraint or contact is intentionally disabled to conceal
solver error.

## Reference-frame synchronization

Jolt receives Universe-aligned XY coordinates translated by a fixed origin chosen
when `JoltPhysicsSpace` is created. The first planet's center is preferred,
followed by another celestial center, then the root position of the first
registered construction component, and finally zero for an empty world. The
origin is currently fixed for the lifetime of that space.

Before stepping, SpaceFlight resolves each body's parent-relative center-of-mass
pose and inertial velocity through its current frame ancestry. It subtracts the
fixed simulation origin from position. Force and impulse vectors are rotated into
Universe axes. Jolt advances all dynamic bodies in the same inertial-axis world.
Dynamic component states are exported parent-first, converting world pose and
motion back into each body's immediate parent frame. The export includes the
moving parent's velocity, angular velocity and acceleration terms, so a body
keeps the native inertial result without an implicit acceleration correction.

The Jolt origin is a coordinate translation, not a moving frame. No inertial
force or artificial rotation is introduced when converting coordinates. A
`10^12` m parent-translation regression preserves local motion through the Dp
position path. The code still uses float-based Jolt Java APIs for shape vertices,
mass, forces, impulses, linear/angular velocity and timestep. `RVec3` carries
world positions and constraint pivots as doubles. Large local values or fast
velocities can therefore lose precision or exceed the float API range even with
the Dp native build.

There is no automatic origin rebase, region partition or cross-space transfer.
Craft traveling far from the initial origin remain in the same Jolt world and
retain their current celestial parent frame. A later parent change is synchronized
by transforming through the new hierarchy. Practical precision limits for long
distance travel, and transition behavior when parent-relative values become very
large, remain future measurements.

## Native lifetime and platform scope

`JoltPhysicsRuntime` loads the native library once per process, starts the native
cleaner and registers Jolt's factory/types. The process-specific extraction path
avoids concurrent extraction collisions between JVMs. The load is currently
restricted to Windows x64 and the `ReleaseDp` classifier.

Each `JoltPhysicsSpace` owns its physics system, worker pool, temporary allocator,
contact listener, body handles, shape references and native constraints. Closing
the space removes and closes constraints and bodies before closing the world and
supporting objects. `GameSimulation` is `AutoCloseable`. Server replacement,
headless shutdown and desktop shutdown close the old simulation. Native library
mapping itself is released at process exit.

Construction persistence remains rejected by the serializer because current
component and connection persistence is undefined. Celestial-only saves do not
include native IDs and remain supported. Jolt body state is derived runtime state,
not canonical save or network data.

## API examples from the implementation

The game-facing ownership is ordinary Java:

```java
try (GameSimulation simulation = new GameSimulation(state)) {
    simulation.advance(seconds, physicsSteps);
}
```

The native boundary creates a planar body with SpaceFlight's shape and mass
properties:

```java
settings.setAllowedDofs(EAllowedDofs.Plane2D);
settings.setLinearVelocity(vector(root.centerVelocity()));
settings.setMassPropertiesOverride(properties);
settings.setOverrideMassProperties(EOverrideMassProperties.MassAndInertiaProvided);
bodyId = bodyInterface.createAndAddBody(settings, EActivation.Activate);
```

The production mapping calls the Jolt Java API directly. There is no second
physics abstraction or engine-neutral body model.

## Code reduction and complexity report

### Counting method

Counts compare baseline `8e4aa84` with the migration source in this checkout.
Production includes Java files under `src/main/java` and `client`, `server` and
`shared` main source roots. Tests and benchmarks are reported separately from
production. Documentation, generated output and external dependency sources are
excluded. A physical line is each source line, including blank and comment-only
lines. An effective code line is nonblank and contains a token after Java line
and block comments are removed. String and character literals are retained as
one token, so code lines containing them still count. Gross additions and
deletions use a per-file line-sequence comparison. Moving a line between files
counts as a deletion and an addition. The same scanner and source roots are used
for both revisions. Named types count `class`, `interface`, `enum` and `record`
declarations, including nested types.

| Category | Files before → after | Physical lines before → after | Effective code lines before → after | Gross physical + / − | Gross effective + / − | Net physical reduction | Net effective reduction |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| Production Java | 176 → 173 | 19,547 → 18,409 | 14,284 → 13,271 | 1,009 / 2,147 | 910 / 1,923 | 1,138 (5.82%) | 1,013 (7.09%) |
| Test Java | 66 → 64 | 8,223 → 7,129 | 7,244 → 6,308 | 424 / 1,518 | 392 / 1,328 | 1,094 (13.30%) | 936 (12.92%) |
| Benchmark Java | 8 → 9 | 1,133 → 1,352 | 1,028 → 1,224 | 219 / 0 | 196 / 0 | −219 (19.33% increase) | −196 (19.07% increase) |
| Tests and benchmarks combined | 74 → 73 | 9,356 → 8,481 | 8,272 → 7,532 | 643 / 1,518 | 588 / 1,328 | 875 (9.35%) | 740 (8.94%) |
| All eligible Java sources | 250 → 246 | 28,903 → 26,890 | 22,556 → 20,803 | 1,652 / 3,665 | 1,498 / 3,251 | 2,013 (6.97%) | 1,753 (7.77%) |

### Gradle module breakdown

The root project owns the test and benchmark source sets. Client and server do
not declare separate test or benchmark source roots in this checkout.

| Module and source set | Files before → after | Physical lines before → after | Effective code lines before → after | Gross physical + / − | Gross effective + / − |
| --- | ---: | ---: | ---: | ---: | ---: |
| Root application production | 3 → 3 | 408 → 409 | 310 → 311 | 1 / 0 | 1 / 0 |
| Client production | 43 → 43 | 5,572 → 5,572 | 4,034 → 4,034 | 0 / 0 | 0 / 0 |
| Server production | 11 → 11 | 1,334 → 1,349 | 1,098 → 1,110 | 20 / 5 | 17 / 5 |
| Shared production | 119 → 116 | 12,233 → 11,079 | 8,842 → 7,816 | 988 / 2,142 | 892 / 1,918 |
| Root tests | 66 → 64 | 8,223 → 7,129 | 7,244 → 6,308 | 424 / 1,518 | 392 / 1,328 |
| Root benchmarks | 8 → 9 | 1,133 → 1,352 | 1,028 → 1,224 | 219 / 0 | 196 / 0 |

### Production subsystem breakdown

| Subsystem | Files before → after | Physical lines before → after | Effective code lines before → after | Net physical change | Net effective change |
| --- | ---: | ---: | ---: | ---: | ---: |
| Root application | 3 → 3 | 408 → 409 | 310 → 311 | +1 | +1 |
| Client presentation | 43 → 43 | 5,572 → 5,572 | 4,034 → 4,034 | 0 | 0 |
| Server authority | 11 → 11 | 1,334 → 1,349 | 1,098 → 1,110 | +15 | +12 |
| Shared construction components | 7 → 7 | 688 → 688 | 555 → 555 | 0 | 0 |
| Shared collision package | 5 → 2 | 691 → 18 | 614 → 10 | −673 | −604 |
| Shared physics and frame synchronization | 19 → 19 | 3,580 → 3,093 | 2,961 → 2,538 | −487 | −423 |
| Shared celestial world | 5 → 5 | 765 → 765 | 528 → 528 | 0 | 0 |
| Shared navigation | 5 → 5 | 313 → 313 | 193 → 193 | 0 | 0 |
| Shared networking | 24 → 24 | 1,655 → 1,655 | 1,139 → 1,139 | 0 | 0 |
| Shared snapshots | 16 → 16 | 1,255 → 1,255 | 811 → 811 | 0 | 0 |
| Shared serialization | 9 → 9 | 1,084 → 1,084 | 607 → 607 | 0 | 0 |
| Shared other, including `GameSimulation` | 29 → 29 | 2,202 → 2,208 | 1,434 → 1,435 | +6 | +1 |

### Custom subsystem deletion and replacement

| Removed production source | Physical lines | Effective code lines | Replacement boundary |
| --- | ---: | ---: | --- |
| `CollisionDetector.java` | 606 | 555 | Jolt broad phase and contact generation |
| `CollisionPair.java` | 20 | 16 | Native contact manifold and body IDs |
| `Contact.java` | 47 | 33 | Native contact manifold and solver response |
| `ConnectionSolver.java` | 527 | 462 | Jolt point and fixed constraints |
| `RigidBodyResponseSolver.java` | 779 | 699 | Jolt constraint and contact solver |
| `BodyChanges.java` | 143 | 134 | Native body synchronization and force transfer |
| **Total removed production solver files** | **2,122** | **1,899** | **Deleted Java implementation** |

The new Jolt-specific production source is 937 physical lines and 851 effective
code lines across `JoltPhysicsRuntime.java`, `JoltPhysicsSpace.java` and
`JoltShapeFactory.java`. The connection and contact algorithms are no longer
implemented by SpaceFlight Java classes. Their behavior is provided by the
external Jolt JNI dependency and configured through the local mapping code.

The directly identified frame synchronization and coordinate conversion methods
`synchronizeBodies`, `moveKinematic`, `resetDynamicBody`, `submitAccumulatedLoads`,
`readNativeState`, `exportState`, `rootState`, `toSimulationPosition`,
`inversePosition` and `initialOrigin` account for 151 physical and 151 effective
lines. They cover parent-frame resolution, force and impulse rotation, root-pose
translation, parent-first state export and fixed-origin handling. This method
subset overlaps the Jolt-specific source total above and must not be added to it.
`AbstractPhysicalBody` and `FrameHierarchy` add 26 physical and 22 effective
lines for native-state revision tracking and reparent invalidation.

`JoltPhysicsRuntime.java` contributes 64 physical and 56 effective lines for
one-time native loading and process-level Jolt initialization. The `JoltPhysicsSpace`
constructors and `close()` add 55 physical and 53 effective lines for world setup
and ordered native teardown. Together that explicitly delimited lifecycle subset
is 119 physical and 109 effective lines, overlapping the adapter total. The
`GameSimulation`, `ServerLoop`, `HeadlessLoop`, `HeadlessMain` and desktop `Main`
changes add 44 physical and 35 effective lines at lifecycle and update call sites,
with some of `GameSimulation`'s changes belonging to update ordering. Native
lifecycle is explicit through `AutoCloseable` game and server loops.

The production Jolt adapter therefore adds 851 effective lines while the custom
connection, collision and response files delete 1,899. Other retained production
files have 59 effective lines added and 24 removed, a net addition of 35. The
application-wide change is therefore `851 - 1,899 + 35 = -1,013` effective
production lines. This is genuine removal of bespoke Java solver code plus
delegation of solver behavior to a native library. It is not a one-for-one
relocation. The 851 added adapter lines are mostly engine binding, shape
conversion, lifecycle and reference-frame synchronization. `PhysicsSolver`
remains for celestial motion, and `ConstraintGeometry` remains for its
parent-relative integration calculations.

### Files, types and test changes

| Source category | Files removed | Files added | Files retained by path | Named types removed | Named types added | Named types retained |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| Production | 6 | 3 | 170 | 32 | 10 | 266 |
| Tests | 3 | 1 | 63 | 4 | 1 | 109 |
| Benchmarks | 0 | 1 | 8 | 0 | 4 | 18 |
| Total | 9 | 5 | 241 | 36 | 15 | 393 |

Class declarations alone were 155 → 152 in production, 93 → 90 in tests and
11 → 12 in benchmarks. Across all source sets, 13 class declarations were
removed, 8 were added and 246 remained at the same source path. The named-type
counts above additionally include interfaces, enums and records.

The removed custom-solver tests account for 1,213 physical and 1,037 effective
lines. They asserted implementation-specific behavior for algorithms that no
longer exist. `JoltPhysicsSpaceTest` adds 240 physical and 213 effective lines
checking behavior at the native integration boundary. The existing
`StageFourPhysicsTest`, component-control authorization tests, and two-client
TCP tests remain. Test-line reductions include retiring old implementation tests
and updates to existing fixtures; they are not counted as production simplification.
The benchmark addition is 219 physical and 196 effective lines. External Jolt and
Snaploader dependency source and binaries are excluded from every source total.
## Verification

The clean verification command compiled all main, test and benchmark sources and
ran the retained suite:

```powershell
.\gradlew.bat clean test benchmarkClasses --no-daemon --max-workers=2 -Pheadless=true --console=plain
```

Result was 203 tests, zero failures, zero errors and three skipped cases. The
skips were two desktop-window tests under the headless test setting and a
symbolic-link test unavailable in this Windows environment. Jolt tests cover
shape conversion, plane restrictions, mass and inertia, force and off-center
torque, connection constraints and topologies, contacts and restitution,
collision registration, component snapshots, orbital motion, reference-frame
conversion, reparenting and save rejection. `ComponentControlIntegrationTest`
covers authorization and disconnect behavior. `TcpComponentControlTest` runs two
TCP clients with separate keyboard states and confirms that they control distinct
constructions.

The integrated desktop process started, logged a successful handshake and ran
the server configuration with ten physics subdivisions. Visual and keyboard
inspection was blocked because the Windows capture API returned the already
foreground League of Legends window when asked for the SpaceFlight window. No
input was sent to that unrelated window. Therefore a visible desktop spawn and
in-window W/A/D response remain unverified in this pass. The automated client
presentation and two-client TCP checks passed, but do not replace that GUI check.

## References

- [GameSimulation.java](C:\Users\antho\Desktop\devenv\Angellight\SpaceFlight\shared\src\main\java\com\angellight\spacegame\GameSimulation.java)
- [JoltPhysicsSpace.java](C:\Users\antho\Desktop\devenv\Angellight\SpaceFlight\shared\src\main\java\com\angellight\spacegame\physics\JoltPhysicsSpace.java)
- [JoltShapeFactory.java](C:\Users\antho\Desktop\devenv\Angellight\SpaceFlight\shared\src\main\java\com\angellight\spacegame\physics\JoltShapeFactory.java)
- [JoltPhysicsRuntime.java](C:\Users\antho\Desktop\devenv\Angellight\SpaceFlight\shared\src\main\java\com\angellight\spacegame\physics\JoltPhysicsRuntime.java)
- [PHYSICAL_HIERARCHY.md](C:\Users\antho\Desktop\devenv\Angellight\SpaceFlight\docs\PHYSICAL_HIERARCHY.md)
- [PHYSICS_PERFORMANCE.md](C:\Users\antho\Desktop\devenv\Angellight\SpaceFlight\docs\PHYSICS_PERFORMANCE.md)
