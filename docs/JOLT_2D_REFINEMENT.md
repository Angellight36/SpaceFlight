# Jolt 2D integration refinement

## Result

The simulation remains planar. SpaceFlight owns physical IDs, component state,
connections, geometry and celestial motion. Jolt owns transient bodies, shapes
and constraints in local worlds. No spacecraft aggregate or engine-neutral
physics interface was introduced.

The immediate baseline is `a575384`. The earlier custom-solver comparison
remains in [the migration report](C:\Users\antho\Desktop\devenv\Angellight\SpaceFlight\docs\JOLT_2D_MIGRATION.md).
The refinement removes repeated whole-world synchronization and reduces
steady-state Java allocation substantially. Timing improvements depend on the
workload. Touching and some large constrained fixtures can be slower, partly
because the native update now uses two collision steps for contact stability.

## Ownership and coordinates

[JoltPhysicsSpace](C:\Users\antho\Desktop\devenv\Angellight\SpaceFlight\shared\src\main\java\com\angellight\spacegame\physics\JoltPhysicsSpace.java)
selects local worlds. [JoltLocalSpace](C:\Users\antho\Desktop\devenv\Angellight\SpaceFlight\shared\src\main\java\com\angellight\spacegame\physics\JoltLocalSpace.java)
owns each world's native objects and persistent bindings. A shared job system
and temporary allocator outlive the local worlds. Empty worlds are closed.
Native resources are released in constraint, body, shape, world and filter
order. A failed preparation or native update stops further stepping.

Connected components form one group even when their immediate parents differ.
The nearest celestial ancestor, nonphysical component frame, or universe
anchors a world. Its origin starts at a group member and translates relative
to that anchor. Axes remain aligned with the root axes. Relative transformations
use the existing nearest-common-ancestor machinery to avoid subtracting large
universe positions. The initial drift follows the reference body's velocity.
The anchor's translation and acceleration are accounted for when converting
motion. Rotation of the anchor is handled in the coordinate conversions.

Celestial forces are integrated before local preparation and celestial poses
advance before the native update. Preparation removes the already integrated
angular velocity increment when resolving the start pose. Translating-frame
acceleration is split around the native position integration. Export converts
the native body origin and center-of-mass velocity back to the immediate parent
in parent-first order. These are finite-step approximations using the existing
celestial integration schedule.

## Space selection and transfer

Nearby groups share a world. The manager measures bounds using geometry,
relative motion, acceleration, accumulated force and impulse. It checks spaces
for possible interaction before stepping, including motion between anchors,
and merges them when their expanded
bounds approach. Celestial collision proxies are included when their bounds can
reach a space. Topology and hierarchy changes trigger reconsideration.
Independent groups are periodically eligible for separation. A world may also
be replaced when its reference member travels far from its origin.

Transfers retain authoritative IDs and state. Native bodies are recreated in
the destination with geometry, mass, pose and velocity resolved in its frame.
Pending loads remain on the SpaceFlight bodies until the step completes.
Constraints are rebuilt for transferred endpoints. Unchanged bindings stay
alive. A single point maps to a point constraint and two distinct points to a
fixed constraint. Additional redundant points do not recreate the native joint.

The broad interaction policy uses conservative per-step bounds and a 2 km
joining margin. It is not continuous collision detection. Long connected groups
cannot be split and may exceed useful local precision. Many isolated worlds
also incur pairwise selection checks and native-world overhead. Capacity
limits are per world and configurable with `spaceflight.jolt.maxBodies`,
`spaceflight.jolt.maxPairs` and `spaceflight.jolt.maxContacts`, or the explicit
constructor. Native update error flags are reported and stepping fails closed.
Sleeping is disabled for dynamic components to preserve externally driven motion.

## Center of mass

Jolt distinguishes shape origin from center of mass. The shape factory builds
geometry in body-local coordinates and uses `OffsetCenterOfMassShapeSettings`
to move the native center to the authoritative SpaceFlight center. It supplies
the authoritative mass and planar inertia. Constraint pivots are expressed
relative to each body's center of mass. Export restores the body origin and
its velocity from the center-of-mass motion. Asymmetric shape bounds, impulses,
rotation and differently offset connected bodies are covered by regressions.
The JNI position API uses double coordinates in the selected native variant.
Velocities, shape dimensions and solver calculations still have float limits.

The native shape semantics are documented in
[Jolt's offset center-of-mass shape source](https://jrouwe.github.io/JoltPhysicsDocs/5.7.0/_offset_center_of_mass_shape_8h_source.html).
The installed JNI version is 8.0.0 and the tests verify its behavior directly.

## Measurement method

The same fixtures run without rendering or celestial gravity at 240 Hz.
Measurements used Windows x64, GraalVM 21.0.10 and an Intel i7-11370H
with four cores and eight logical processors.
The baseline is the initial Jolt migration, with one collision step. The
`baseline2` control changes only that setting to two. The refined implementation
uses two. Each matrix entry is the median of three runs, with 60 warm-up and
120 measured substeps, one worker, and a 512 MiB Java heap. Each run creates
a fresh fixture and world. Fixtures cap chain at 1,000, branch and touching
at 500, and connected thrust at 500. Sparse and independent thrust reach 5,000.
The initial custom-solver results remain historical in the performance report.

Thread allocation counters measure the calling Java thread only. They exclude
native allocations and Jolt worker allocations. The reported MB/s uses decimal
megabytes and elapsed time. GC counts and milliseconds are summed across the
three runs. Phase instrumentation is opt-in and changes timings. Synchronization
includes selection, body and constraint preparation and load submission.
Native time surrounds `PhysicsSystem.update`. Export includes native reads,
coordinate conversion and authoritative writes. Frame time is a subset of
synchronization and export and must not be added again.

JFR samples include fixture creation, class loading and recording overhead.
They identify hotspots and do not replace phase timings. Windows process
private bytes provide a rough native-plus-JVM memory delta after fixture
creation. They include JVM commitment and allocator behavior and cannot
isolate Jolt native memory. Jolt allocations are not fully tracked by JVM
native-memory tracking. The private-byte delta after close can remain high
because allocators retain pages.

Compact measurements and reproduction scripts are in
[the dated investigation](C:\Users\antho\Desktop\devenv\Angellight\SpaceFlight\investigations\jolt-refinement-2026-12-20).
The scripts generate isolated baseline trees under `build/investigations`.
Do not run Gradle clean while keeping temporary recordings there.

## Benchmark matrix

| Workload | Bodies | Baseline ms | Baseline 2-step ms | Refined ms | Baseline B/body | Refined B/body |
| --- | --- | --- | --- | --- | --- | --- |
| sparse | 10 | 0.255 | 0.232 | 0.071 | 2428.8 | 32.6 |
| sparse | 100 | 0.587 | 0.635 | 0.262 | 2103.0 | 3.2 |
| sparse | 500 | 1.363 | 1.760 | 0.781 | 1352.0 | 0.5 |
| sparse | 1000 | 1.944 | 1.863 | 1.127 | 1360.5 | 0.1 |
| sparse | 5000 | 7.383 | 8.499 | 7.843 | 1359.8 | 5.9 |
| chain | 10 | 0.067 | 0.093 | 0.054 | 1559.2 | 12.9 |
| chain | 100 | 0.236 | 0.336 | 0.193 | 1665.0 | 1.3 |
| chain | 500 | 1.417 | 2.046 | 1.864 | 1683.5 | 0.3 |
| chain | 1000 | 2.638 | 4.091 | 5.680 | 1672.9 | 0.1 |
| branch | 10 | 0.070 | 0.079 | 0.052 | 1497.6 | 12.9 |
| branch | 100 | 0.192 | 0.236 | 0.149 | 1579.9 | 1.3 |
| branch | 500 | 1.323 | 2.329 | 1.893 | 1626.2 | 0.1 |
| touching | 10 | 0.148 | 0.220 | 0.285 | 1476.9 | 111.6 |
| touching | 100 | 0.402 | 0.577 | 0.377 | 1407.0 | 98.4 |
| touching | 500 | 1.855 | 2.175 | 1.698 | 1465.2 | 0.2 |
| sustained_thrust | 10 | 0.105 | 0.100 | 0.058 | 2112.8 | 28.8 |
| sustained_thrust | 100 | 0.339 | 0.336 | 0.212 | 1752.9 | 2.9 |
| sustained_thrust | 500 | 1.181 | 1.231 | 0.785 | 1663.9 | 0.4 |
| sustained_thrust | 1000 | 1.759 | 2.299 | 1.179 | 1672.5 | 0.0 |
| sustained_thrust | 5000 | 9.038 | 10.483 | 7.244 | 1359.8 | 5.6 |
| connected_thrust_touching | 10 | 0.179 | 0.251 | 0.377 | 1924.8 | 28.8 |
| connected_thrust_touching | 100 | 0.592 | 0.729 | 0.900 | 1925.4 | 2.9 |
| connected_thrust_touching | 500 | 2.180 | 3.131 | 2.886 | 2293.8 | 4.2 |

The table reports milliseconds per substep and Java bytes per component per
substep. The retained matrix files also include bytes per step, allocation rate,
GC activity, simulated-second cost, connection error and contact counts.
These are local measurements and do not predict server capacity.
The 1,000-body chain reduced Java allocation from about 1,673 B/body to
0.1 B/body, while step time increased from 2.64 ms to 5.68 ms. The
two-step baseline took 4.09 ms. The native solver dominates that fixture.

## Phase timing

| Workload | Bodies | Baseline sync / native / export / frame ms | Refined sync / native / export / frame ms |
| --- | --- | --- | --- |
| sparse | 100 | 0.131 / 0.086 / 0.124 / 0.007 | 0.060 / 0.072 / 0.086 / 0.010 |
| sparse | 5000 | 3.243 / 1.035 / 3.703 / 0.384 | 2.120 / 1.872 / 1.989 / 0.458 |
| chain | 100 | 0.110 / 0.093 / 0.068 / 0.008 | 0.038 / 0.109 / 0.037 / 0.010 |
| branch | 100 | 0.061 / 0.086 / 0.064 / 0.008 | 0.016 / 0.102 / 0.033 / 0.005 |
| touching | 100 | 0.108 / 0.252 / 0.077 / 0.008 | 0.047 / 0.319 / 0.034 / 0.007 |
| sustained_thrust | 100 | 0.088 / 0.078 / 0.069 / 0.007 | 0.084 / 0.095 / 0.072 / 0.010 |
| sustained_thrust | 5000 | 5.150 / 2.094 / 5.180 / 0.375 | 2.368 / 2.849 / 2.392 / 0.349 |
| connected_thrust_touching | 100 | 0.184 / 0.328 / 0.108 / 0.016 | 0.076 / 0.429 / 0.062 / 0.031 |

## Frequency and stability

| Workload | Hz | Baseline ms/s | Refined ms/s | Refined max gap m | Refined max penetration m |
| --- | --- | --- | --- | --- | --- |
| sparse | 120 | 81.3 | 32.3 | — | — |
| sparse | 240 | 86.7 | 42.2 | — | — |
| sparse | 600 | 210.1 | 82.0 | — | — |
| sparse | 2400 | 520.5 | 312.4 | — | — |
| chain | 120 | 49.5 | 21.1 | — | — |
| chain | 240 | 76.2 | 45.3 | — | — |
| chain | 600 | 174.5 | 114.9 | — | — |
| chain | 2400 | 706.0 | 340.3 | — | — |
| branch | 120 | 25.1 | 18.0 | — | — |
| branch | 240 | 45.1 | 33.7 | — | — |
| branch | 600 | 128.3 | 98.4 | — | — |
| branch | 2400 | 409.6 | 354.8 | — | — |
| touching | 120 | 45.4 | 55.0 | — | — |
| touching | 240 | 131.8 | 88.6 | — | — |
| touching | 600 | 322.5 | 208.5 | — | — |
| touching | 2400 | 729.0 | 802.2 | — | — |
| sustained_thrust | 120 | 44.8 | 28.4 | — | — |
| sustained_thrust | 240 | 58.0 | 42.7 | — | — |
| sustained_thrust | 600 | 138.2 | 103.1 | — | — |
| sustained_thrust | 2400 | 443.9 | 392.8 | — | — |
| connected_thrust_touching | 120 | 88.1 | 129.3 | 7.54e-05 | 5.64e-05 |
| connected_thrust_touching | 240 | 166.4 | 217.1 | 1.87e-05 | 1.33e-05 |
| connected_thrust_touching | 600 | 431.1 | 497.7 | 3.67e-06 | 4.01e-06 |
| connected_thrust_touching | 2400 | 1847.5 | 1497.3 | 3.76e-07 | 3.69e-07 |

The frequency experiment uses 100 components, three repeats and half a simulated
second per measured run. The connected fixture applies asymmetric thrust.
Connection error and penetration are sampled during a separate run every
50 ms and at the end. The table reports the refined connected fixture.
Higher rates improve the measured constraint error while increasing total cost
per simulated second. Results are not a universal stability bound.

## Allocation and native memory

The matched JFR runs use the original benchmark at three repeats, 10 warm-up and 30 measured steps, with one and four workers. Baseline recording duration was 14 s with 4,020 allocation samples and 32 collections. The refined recording was 11 s with 1,344 samples and 24 collections. Sampling and setup affect these figures, so they are not normalized allocation rates. Baseline allocation sites included HashMap.putVal (15.74%), exportState (10.77%) and KinematicTransform construction (9.41%). The refined recording was led by body construction (15.39%) and native body creation (4.40%). Native samples in PhysicsSystem.update were 45.61% and 61.98% respectively. Java samples in registry scans were prominent in the baseline; identity-map lookups and local advance were prominent after refinement. The separate sustained-thrust recording captures JNI force submission and pose reads. Sampled percentages are directional.

| Workload | Bodies | Baseline Δ MiB | Refined Δ MiB |
| --- | --- | --- | --- |
| sparse | 100 | 11.50 | 1.57 |
| sparse | 1000 | 12.81 | 3.55 |
| sparse | 5000 | 15.80 | 17.07 |
| chain | 100 | 14.54 | 3.02 |
| touching | 100 | 12.93 | 1.76 |
| sustained_thrust | 100 | 12.54 | 0.86 |
| sustained_thrust | 1000 | 12.73 | 7.64 |
| sustained_thrust | 5000 | 16.13 | 18.60 |
| connected_thrust_touching | 100 | 12.97 | 4.56 |

The memory table is the process-private-byte increase after fixture creation and ten steps. It includes native allocations and changes in JVM commitment. Each entry comes from a fresh JVM and has no confidence interval.



## Source counts

Counts compare Java source files in the working tree with `a575384`.
Physical lines include blanks and comments. Nonblank noncomment lines are
counted after removing Java comments. Declared types include nested classes,
interfaces, enums and records. Retention uses the file path and type name.
Line additions and deletions use per-file sequence matching, with whitespace
trimmed for the noncomment count. The reproducible counter is in the dated
investigation. Documentation, dependencies and generated files are excluded.
Module rows and subsystem rows are separate breakdowns of production.

| Group | Physical lines | Nonblank noncomment | Files | Declared types |
| --- | --- | --- | --- | --- |
| production/total | 18409 → 19075 | 13271 → 13870 | 173 → 174 | 277 → 280 |
| production/shared | 11079 → 11745 | 7816 → 8415 | 116 → 117 | 196 → 199 |
| production/client | 5572 → 5572 | 4034 → 4034 | 43 → 43 | 59 → 59 |
| production/server | 1349 → 1349 | 1110 → 1110 | 11 → 11 | 17 → 17 |
| production/root | 409 → 409 | 311 → 311 | 3 → 3 | 5 → 5 |
| production/Jolt integration | 937 → 1533 | 851 → 1395 | 3 → 4 | 10 → 13 |
| production/Reference frames | 880 → 880 | 694 → 694 | 7 → 7 | 9 → 9 |
| production/Other physics | 1276 → 1326 | 993 → 1034 | 9 → 9 | 16 → 16 |
| production/Construction | 688 → 696 | 555 → 561 | 7 → 7 | 7 → 7 |
| production/Simulation and state | 174 → 186 | 129 → 137 | 3 → 3 | 3 → 3 |
| production/Other | 14454 → 14454 | 10049 → 10049 | 144 → 144 | 232 → 232 |
| test/total | 7129 → 7433 | 6308 → 6594 | 64 → 65 | 112 → 113 |
| benchmark/total | 1352 → 1520 | 1224 → 1380 | 9 → 10 | 22 → 23 |

| Selected Jolt methods | Physical lines | Nonblank noncomment |
| --- | --- | --- |
| jolt methods/frame and transfer | 61 → 443 | 61 → 439 |
| jolt methods/native lifecycle and constraints | 147 → 287 | 147 → 287 |

Production changes by line matching are 1397 added and 731 deleted physical lines, or 1269 added and 670 deleted nonblank noncomment lines. The net increase is 666 physical lines (3.62%) and 599 nonblank noncomment lines (4.51%). 270 production types are retained, 10 added and 7 removed. 173 files are retained, 1 added and 0 removed.

Test changes are 304 added and 0 deleted physical lines, or 286 added and 0 deleted nonblank noncomment lines. 64 files and 112 declared types are retained.

Benchmark changes are 174 added and 6 deleted physical lines, or 162 added and 6 deleted nonblank noncomment lines. 9 files and 22 declared types are retained.

The selected method counts attribute frame selection and transfer to the first
group and native lifecycle and constraint synchronization to the second.
These groups include mixed-purpose methods and exclude fields and helper types.
They are part of the Jolt integration total, so their changes must not be added
to the production total. The local-world implementation replaces much of the
old single-world code and adds space management. This pass increases production
source size. The improvement is reduced repeated work and explicit ownership.
No custom solver subsystem was removed in this pass.

## Verification

The full retained suite and benchmark source compilation passed on Windows
with JDK 21. Of 213 tests, 210 passed and three were skipped. Two require
the desktop environment and one requires symbolic-link support.
The suite includes starter flight, touching collisions, multiplayer
control, snapshots, celestial motion and save tests. The refinement tests cover
moving anchors, world merging and transfer, rotating offset centers, incremental
constraints, native contact capacity failure and accelerating parents.

## Remaining limitations

The simulation still uses a planar restriction on a 3D native engine.
The world selection policy is heuristic and does not provide CCD. Very long
connected structures, high velocities and extreme coordinate magnitudes can
exceed useful float precision. Native capacity exhaustion is fatal to the
current physics owner. No recovery from a partially advanced world is attempted.
Sleeping, structural failure and elastic connections remain deferred.

For a future 3D experiment, preserve SpaceFlight ownership and relative frame
transforms, then revisit axis rotation, angular momentum, shape dimensions and
native constraint mapping. The 2D measurements do not establish 3D performance.
