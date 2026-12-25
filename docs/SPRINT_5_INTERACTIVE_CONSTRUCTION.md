# Sprint 5 — Interactive construction

## Revisions

| Item | Revision |
| --- | --- |
| Starting 3D migration | `63ecf747fb587f324052aea8a7a76d59413c898d` |
| Foundation corrections | `78893d2` |
| First playable checkpoint | `ad6082f` |
| Final implementation and verification | `028f12ee525e79ad712ccc7da1b606486b55d82a` |

The report and measurement records are committed after the last code checkpoint on `experiment/construction3d`. Use `git rev-parse experiment/construction3d` for the published branch tip. Both earlier experiment branches retain their existing history.

## Gameplay

The normal desktop and TCP launchers start the player without a construction. The server offers a planet-relative orbit site when the world has a planet and the universe frame otherwise. Players place beams, plates, blocks, spheres, thrusters and struts, choose a local frame, preview translation and rotation along three axes, and optionally use position and rotation increments. The workspace can be edited while it is moving. A part must be disconnected and have no child frames before explicit relocation. Removing a part removes its incident connections and rehomes editable child frames while preserving their motion.

The desktop workflow was exercised from an empty orbit site through a rigid assembly, two configured thrusters, propulsion, disconnection and removal, saving, reloading and resumed flight. The full keyboard map and first-craft walkthrough are in the [construction controls](C:\Users\antho\.codex\worktrees\construction3d\SpaceFlight\docs\FLIGHT_CONTROLS.md).

## Architecture

- **Catalog and instances.** `ComponentPreset` supplies immutable geometry and mass defaults. The registry allocates a unique identity and owns enrollment. Serialization retains the actual geometry and physical state, allowing domain components from other definition sources.
- **Reference frames and placement.** Commands carry an explicit frame, local position and unit orientation. New parts have zero local motion in a selected component or celestial frame, which supplies the appropriate carrier velocity and angular motion. The orbit-site convenience adds a circular tangential velocity relative to the planet's moving surface. Reparenting uses shared-ancestor transforms. Relocation compensates for repositioning the origin within a rotating frame so the origin retains its inertial velocity and acceleration.
- **Contacts.** Placement queries Jolt shapes in a candidate-relative coordinate system after a radius filter. The authority permits surface contact and rejects penetration deeper than 2 mm. Generated celestial bodies participate as collision proxies. Preview meshes exist only in the client and their wireframes leave the pick and depth buffers intact.
- **Connections.** The player chooses both endpoints. One point maps to a point constraint, two distinct points map to a hinge, and three noncollinear points map to a fixed constraint. A shared-face operation generates two or three explicit points at once. The server validates both endpoints, ownership, proximity to the shapes, local coincidence, and duplicate anchors before registration. A point can be removed individually or together with its pair. Unaffected native joints and redundant-point additions preserve existing bindings.
- **Propulsion.** Each thruster acts through its configured local force direction and application point. Six signed inputs can each operate multiple independently configured thrusters, with per-thruster polarity. A selected thruster also has individual signed input. Angular response comes from applied force and the physical connections. The server evaluates permission independently of connectivity.
- **Presentation.** Snapshot frame links provide small local poses to retained client frames. The rasterizer and surface picking resolve through shared ancestors and use the rendered camera-space depth. Existing CPU rendering and the pinned Angellight Engine remain in use. The sprint adds no external dependency.

## Server authority and persistence

Protocol 6 adds a construction session, typed edit requests and edit results. Each request includes a world generation and monotonically increasing sequence. The server handles it on the authoritative update thread. The normal publication cadence replicates edits, local poses, link identities, thruster settings and session ownership to all peers. Construction commands use the same path over TCP and in-process transport.

Each live session can edit and control the physical components it creates. Component-relative placement, links and edits that affect another component require access to that component. A disconnected session's throttle is cleared and its construction remains in the world. The first authenticated session after a load adopts the restored parts in the current temporary ownership model. Identity, frame parenting and physical connectivity remain independent of those permissions.

The local host's Save games panel uses the existing authoritative operation queue and atomic file replacement. The construction section has a format version and stores actual geometry, inertia, centers of mass, pose and motion derivatives, enrollment, point links and thruster configuration alongside the shared identity watermark. Loaded objects are added in parent order and point links resolve once their endpoints exist. Duplicate identifiers, missing parents, cycles, inconsistent anchors and invalid enrollment fail the load. The first physics step recreates native bindings. Native solver caches, pending input and session ownership are transient. Small first-step differences are expected after a cold solver start. Celestial-only 3D saves remain readable.

## Foundation review and test coverage

The 2D reference at `2ad4017` had 213 tests. The initial 3D checkpoint had 145. Comparing the source suites showed several different changes.

| Prior behavior | Sprint 5 disposition |
| --- | --- |
| Planar grid, orbit-overlay alignment, textured circles and scalar angle behavior | Superseded by perspective meshes, quaternion pose, and 3D camera controls. Those planar interactions do not apply to the current view. |
| Camera pan, follow, wheel and pointer routing | Kept camera and desktop coverage. Corrected lost follow targets and preserved a focus in the surviving parent when a selected part is deleted. |
| Spatial precision, angular motion, reparenting and load accumulation | Retained 3D equivalents. Added nested placement and surface picks at `1e18` m, inherited tangential velocity and center-of-mass native binding coverage. Fixed the nearest-body lookup's missing Z coordinate. |
| Connection degree of freedom, contact and world transfer | Retained native point, hinge, fixed, contact and merge/separate coverage. Restored actual native contact-capacity failure coverage and added redundant-point identity preservation. |
| Independent control, snapshots and save/load | Extended to construction protocol, two TCP peers, stale or conflicting edits, malformed packets, shutdown during active construction, versioned saves and continued simulation after native reconstruction. |

The significant migration defects corrected were camera state loss on detach or target removal, X/Y-only nearest-body selection, unnecessary joint reconstruction for redundant points, a missing rotating-parent velocity term for offset centers of mass, and missing celestial collision enrollment on save/load. The desktop assembly trial exposed an offset face-selection error. The connection suggestion now chooses the contact plane using both geometries and projects the second part's center onto the first face.

**Final verification.** `gradlew.bat clean test benchmarkClasses -Pheadless=false --console=plain` completed with **157 tests, 156 passed, no failures, one skipped**. Windows did not grant symbolic-link creation for the skipped storage test. The desktop construction test opened an actual Engine window and exercised the client, input listeners, Jolt server and Save games panel using synthetic AWT events. Physical keyboard and mouse usability was not verified. The complete benchmark source set compiled in the same run. The headless suite passed with four documented skips, and the two-second solar-system headless launch reached its requested duration.

## Measurements

The comparison used the same fixture driver on both 3D commits, one Jolt worker, Java 21.0.10 and a Windows x64 Intel i7-11370H. Each entry is a median of three trials after at least 12 warmup steps, with 24 measured steps per trial. Physics ran at 240 Hz. Timings are local measurements with profiling enabled. Thread allocation excludes native and background-worker allocation. Short warmups leave some JVM compilation variance at small counts.

### Full simulation time per step

Milliseconds, starting 3D / Sprint 5. These fixtures have no celestial bodies. The full path still runs pairwise gravity between construction bodies.

| Components | Sparse | Hinged chain | Touching | Independent rigid craft under thrust |
| ---: | ---: | ---: | ---: | ---: |
| 10 | 0.063 / 0.067 | 0.055 / 0.057 | 0.169 / 0.165 | 0.232 / 0.293 |
| 100 | 1.903 / 1.016 | 1.080 / 0.835 | 1.456 / 1.337 | 2.784 / 2.764 |
| 500 | 16.546 / 16.414 | 17.815 / 16.773 | 18.089 / 17.613 | 36.751 / 41.662 |
| 1000 | 67.110 / 63.806 | 66.973 / 65.280 | 66.952 / 64.121 | 146.947 / 147.657 |
| 2000 | 258.217 / 249.460 | — | — | — |

### Native construction path at 100 bodies

Synchronization, native execution, export and reference-frame times are microseconds. Frame time is included in synchronization and export. Each cell compares starting 3D / Sprint 5.

| Workload | Total ms | Sync µs | Native µs | Export µs | Frames µs | Java B/step |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| Sparse | 0.357 / 0.242 | 126.033 / 82.342 | 85.296 / 52.992 | 139.438 / 88.129 | 36.258 / 21.871 | 673.0 / 673.0 |
| Hinged chain | 0.249 / 0.182 | 34.396 / 22.504 | 151.233 / 114.771 | 57.404 / 39.879 | 6.667 / 4.629 | 481.0 / 481.0 |
| Touching | 0.348 / 0.405 | 92.292 / 100.021 | 218.038 / 262.138 | 36.642 / 40.879 | 14.279 / 15.583 | 13046.3 / 13041.0 |
| Rigid thrust | 0.960 / 0.894 | 174.517 / 143.950 | 631.779 / 621.738 | 144.721 / 123.975 | 126.304 / 101.046 | 673.0 / 673.0 |

The native and full results show no consistent across-the-board slowdown. The compound cost becomes important at scale. A 1,000-body thrust workload took about 148 ms per full step and 2,000 sparse bodies took about 249 ms. The 240 Hz budget is about 4.17 ms per step. Pairwise gravity and snapshot cost dominate large workloads. The provisional physics schedule remains 240 Hz.

Cross-hierarchy reusable kinematic queries measured 1047.90 / 1051.61 ns each with effectively zero Java allocation in both runs. The direct allocating version measured 2723.46 / 2790.14 ns and approximately 4.2 KB per query. The native matrices include all sizes and phase allocations.

### Authoritative edits, publication and disk saves

Medians of nine trials after four warmups. Topology timing includes an attach-triggered native step. Publication includes encoding a complete world packet before transport compression. File measurements use the existing atomic storage path and the local drive.

| Bodies | Place + remove µs | Attach + detach µs | Topology step ms | Publish + encode ms | Snapshot bytes | Save ms | Load ms | File bytes |
| ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| 12 | 189.700 | 60.700 | 0.666 | 1.897 | 41399 | 3.359 | 10.019 | 20025 |
| 102 | 223.600 | 57.400 | 1.057 | 8.153 | 337503 | 7.792 | 15.937 | 158183 |
| 502 | 376.900 | 48.100 | 2.798 | 35.682 | 1655303 | 17.976 | 18.375 | 773283 |
| 1002 | 614.900 | 62.400 | 3.437 | 75.390 | 3302827 | 48.067 | 32.134 | 1542301 |

The immediate edit operations allocated roughly 9 KB per combined pass. They use ordinary authoritative snapshots for later replication. The 1,002-body snapshot encoded in about 75 ms in this run. This exceeds the default 30 Hz publication interval by itself. Scaling multiplayer will require work on publication cost and payload size.

### CPU rasterizer and preview

The retained mesh fixture includes scene debug drawing. These measurements omit Swing blit and transport. Preview mode draws one local wireframe box.

| Retained objects | Resolution | Starting 3D ms | Sprint 5 ms | Sprint 5 with preview ms |
| ---: | --- | ---: | ---: | ---: |
| 10 | 800 × 450 | 0.345 | 0.350 | 0.442 |
| 10 | 1280 × 720 | 2.885 | 2.004 | 2.131 |
| 100 | 800 × 450 | 0.399 | 0.595 | 0.631 |
| 100 | 1280 × 720 | 2.090 | 2.551 | 2.218 |

The 1,000-object preview fixture at 1280 × 720 took about 3.52 ms per frame and reported about 58 KB per frame on the Java thread. Visible geometry, screen coverage and JVM warmup determine these costs.

### Sustained flight and warp

The long trial used a touching beam and one off-center thruster at 4% signed input, with 30 simulated seconds at normal speed and five more at 10× time acceleration. It sampled endpoints every 30 ticks.

| Thrust schedule | Normal peak error | 10× peak error |
| --- | ---: | ---: |
| Reverse each simulated second | 0.37 µm | 7.42 µm |
| Sustained in one direction | 45.5 mm | 6.72 mm |

The largest sustained error occurred at tick 3150, before time acceleration. Jolt measured 43.9 mm between native pivots and 12.6 mm of penetration at that sample. Four native collision steps and a lower penetration slop were tested separately. Neither resolved the sustained-spin error, so the original solver settings were retained. The reversing-thrust regression asserts a 5 mm bound at both time rates. The sustained stress result is an open contact-stability limit for extended high-spin maneuvers.

Raw records are under `docs/benchmarks/sprint5`. Run comparisons with a separate checkout of the exact starting 3D revision.

```powershell
.\scripts\compare-sprint5.ps1 -Baseline C:\path\to\SpaceFlight-3d -Maximum 2000 -Samples 24
.\gradlew.bat benchmarkConstructionLifecycle benchmarkConstructionStability
.\gradlew.bat benchmarkSceneRendering --args="60 preview 1000"
```

## Source counts

Counts include tracked Java files and physical lines, including comments and blank lines. Gross additions and removals come from the Git comparison with the starting 3D commit.

| Source set | Files before / after | Lines before / after | Added | Removed | Net |
| --- | ---: | ---: | ---: | ---: | ---: |
| Production | 166 / 178 | 15,843 / 17,854 | 2,092 | 81 | +2,011 |
| Tests | 62 / 67 | 4,966 / 5,810 | 865 | 21 | +844 |
| Benchmarks | 12 / 15 | 1,690 / 1,978 | 291 | 3 | +288 |
| **Total** | **240 / 260** | **22,499 / 25,642** | **3,248** | **105** | **+3,143** |

## Review and next stages

- Review the keyboard editing flow and the shared-face attachment convenience with physical input. An occluded surface may require rotating the camera or using the default shared-face suggestion.
- Decide how dedicated-server saves should be exposed and how persistent players should reclaim saved parts. Construction commands work through TCP. The save/load controls currently belong to the local host.
- Profile dense worlds before increasing player or body counts. Start with pairwise gravity and complete snapshot serialization and use the attached benchmarks to verify changes.
- Characterize highly rotating and long-distance constructions across celestial scales. The short-window high-spin drift and native float limits should inform collision tolerances and gameplay scale.
