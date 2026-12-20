# SpaceFlight 3D migration

## Decision and scope

This experimental branch starts at `2ad4017` on `experiment/jolt2d`. The 2D branch remains unchanged. The migration replaces the planar implementation with a single 3D implementation. Old experimental saves and packets are intentionally unsupported.

SpaceFlight owns identities, component definitions, mass properties, connections, reference frames and celestial integration. Jolt owns local rigid-body motion, contacts and constraints. Every component has its own simulated body. A construction has no mandatory aggregate, and its connections do not determine its reference-frame parent.

The client uses a small Java CPU rasterizer. Three orthographic views would simplify navigation, but perspective and a movable camera make depth, rotation and component overlap directly visible. No rendering library or GPU backend was added. The existing Angellight scheduler, input, window and screen UI infrastructure remain in use. The pinned engine already exposes the screen overlay hook, so no engine source changes were needed.

## Mathematics and frames

Double-precision vectors, normalized quaternions and symmetric inertia tensors represent 3D state. Forces, impulses, torque and angular velocity use three axes. Body origins and centers of mass remain distinct. Off-center loads contribute the corresponding torque or angular impulse.

Spatial transforms compose along the reference hierarchy. Kinematic transforms include translational acceleration, angular acceleration, centrifugal and Coriolis terms. Reparenting preserves motion using the shared ancestor and local transforms, avoiding unnecessary subtraction of astronomical universe coordinates.

Celestial gravity is calculated pairwise in local frames. Celestial motion now applies a centered gravity velocity correction after positions advance. Parent gravity is subtracted in the parent frame at each endpoint. The correction preserves the existing force and Jolt paths. The inclined binary test covers energy and angular momentum over two revolutions.

## Jolt integration

Local worlds use unrestricted rigid-body degrees of freedom and inertial axes around a translating celestial-relative origin. Nearby groups can join, separate and transfer between worlds. Membership and constraint changes are synchronized incrementally. Native resources are closed with their owners, including failed shape creation.

Spheres, boxes, convex hulls and compound shapes map to Jolt shapes with center-of-mass correction. One attachment point creates a point constraint, two distinct points create a hinge, and three noncollinear points create a fixed constraint. Additional points do not add redundant constraints.

Jolt's double-position API is used for world positions and pivots. Shape dimensions, velocities, forces and time steps cross float APIs. Local worlds reduce coordinate loss, but the float limits still apply.

## Presentation and controls

The retained rasterizer transforms camera-relative geometry, clips triangles at the near plane, projects them in perspective and uses a depth and entity-ID buffer. It provides flat lighting, picking, selected axes and force, connection and axis visualization. Pixel, depth and ID buffers are reused until the viewport changes. Celestial spheres use a basic tessellated mesh and distant small objects use markers.

Each player receives a beam and nine independently simulated thrusters. Three attachment points fix each thruster to the beam. The server validates assigned component IDs and signed throttle. Disconnecting disables that player's thrusters. Snapshots and wire messages include 3D state and the current protocol is version 5.

- **D/A**, **W/S**, **E/Q** request translation along local X, Y and Z.
- **I/K**, **J/L**, **U/O** request rotation about local X, Y and Z.
- **Arrow keys** and **Page Up/Page Down** move the free camera.
- **Control + left drag** rotates the camera. The wheel changes distance.
- **Space** toggles following. **Tab/Backspace** cycle targets.
- **Left click** selects a visible component. **F4** toggles scene diagnostics and **F3** toggles network diagnostics.
- **Shift** or **Control** suppresses flight input during camera interaction.

## Verification

The complete Gradle test suite and benchmark compilation passed with desktop graphics enabled. The final full run contained 145 tests, zero failures and one skipped symbolic-link test due to Windows permissions. The headless run also passed, skipping the two desktop tests.

Desktop tests opened the actual application view with a separately scheduled authoritative server. Synthetic AWT events exercised camera movement and rotation, component picking, and translation and rotation commands. Published ship velocity and angular velocity were checked. This verifies the application input and rendering path through a real window. Physical keyboard and mouse interaction was not independently verified in the automated Windows session.

Tests cover 3D math, inertia, off-center loads, rotating frames, reparenting, native constraints and contacts, local-world transfer, multiplayer ownership, snapshots, saves and failure handling. The TCP test identifies ships by assigned identity because connection arrival order can vary. A shutdown race found during desktop testing was fixed by serializing server update and close.

## Performance

Measurements were taken on Windows x64 with Oracle GraalVM Java 21.0.10 and an Intel Core i7-11370H, four cores and eight logical processors. Results are local observations. They include profiling overhead and should be repeated on the target machine.

The shared harness was compiled against each checkout. It uses one Jolt worker, three repeats, 0.25 seconds of warmup and 0.5 seconds of measurement per frequency. The median is reported independently for each metric. Thread allocation covers the calling Java thread, excluding native memory and worker allocations. The native mode steps construction physics and generates thrust. Full mode also runs the normal gravity and simulation path. The fixture contains analogous 2D and 3D shapes and uses two planar attachment points versus three 3D points for fixed connections.

Synchronization and export are measured inside Jolt. Frame transformation time is a subset of those phases and must not be added again. Wall time includes harness work and force generation. Connection error is the maximum endpoint error across repeats. Penetration is the maximum observed during the measured interval. A zero in the touching fixture does not establish collision accuracy for arbitrary impacts.

### 100 bodies at 240 Hz

| Workload | Native ms/step 2D / 3D | Full ms/step 2D / 3D | Full bytes/step 2D / 3D |
| --- | ---: | ---: | ---: |
| Sparse | 0.147 / 0.131 | 0.350 / 0.784 | 887.1 / 471.1 |
| Connected chain | 0.156 / 0.160 | 0.352 / 0.903 | 55.1 / 55.1 |
| Touching boxes | 0.277 / 0.376 | 0.667 / 1.427 | 55.1 / 55.1 |
| Connected thrust | 0.585 / 0.799 | 1.777 / 2.376 | 111.1 / 55.1 |

### Native construction phases at 240 Hz

Times are microseconds per step. Frame time is included in synchronization and export.

| Workload | Sync 2D / 3D | Native 2D / 3D | Export 2D / 3D | Frame 2D / 3D |
| --- | ---: | ---: | ---: | ---: |
| Sparse | 26.609 / 22.727 | 68.609 / 55.658 | 48.078 / 50.839 | 5.084 / 4.953 |
| Connected chain | 15.983 / 22.628 | 102.248 / 91.235 | 36.506 / 46.778 | 4.274 / 4.847 |
| Touching boxes | 14.971 / 30.590 | 230.543 / 291.920 | 30.336 / 52.303 | 4.243 / 5.529 |
| Connected thrust | 49.930 / 74.253 | 468.540 / 627.868 | 63.883 / 93.175 | 32.722 / 59.039 |

### Frequency and provisional default

The 100-body connected thrust workload gives the following full-simulation results.

| Hz | 2D ms/step | 3D ms/step | 3D CPU seconds per simulated second | 3D endpoint error, m |
| ---: | ---: | ---: | ---: | ---: |
| 120 | 1.733 | 2.705 | 0.325 | 1.26e-07 |
| 240 | 1.777 | 2.376 | 0.570 | 1.29e-07 |
| 600 | 1.358 | 3.064 | 1.838 | 2.58e-10 |
| 2400 | 1.370 | 2.380 | 5.711 | 2.07e-11 |

The provisional default is 240 Hz, one physics subdivision per 240 Hz server update. At 100 connected bodies the measured full-simulation cost is about 0.57 seconds per simulated second. The 600 and 2,400 Hz runs reduce the endpoint error further at substantially greater total cost. The 120 Hz run costs less but would require changing the scheduler rate. Headless defaults to the same subdivision count and remains configurable.

These short runs do not establish stability for every construction, impact or time warp. The 3D full-path error includes gravity and construction motion and differs from the isolated native result. At larger counts, sustained workloads may exceed real time.

### Celestial integration and frame transforms

The solar-system benchmark contains three celestial bodies and runs the full simulation without a player construction.

| Hz | 2D ms/step | 3D ms/step | 2D / 3D bytes per step |
| ---: | ---: | ---: | ---: |
| 120 | 0.0710 | 0.0563 | 22234.3 / 16905.9 |
| 240 | 0.0470 | 0.0264 | 22223.1 / 16895.1 |
| 600 | 0.0394 | 0.0213 | 20585.7 / 16891.2 |
| 2400 | 0.0230 | 0.0157 | 20417.2 / 16889.2 |

Cross-hierarchy kinematic transforms, 200,000 queries per trial:

| Mode | 2D ns/query | 3D ns/query | 2D / 3D bytes per query |
| --- | ---: | ---: | ---: |
| direct | 826.01 | 3222.01 | 1672.01 / 4176.01 |
| reused | 285.96 | 1257.48 | 0.01 / 0.01 |

The reusable-output path is allocation-free within the resolution of the thread measurement. The direct path allocates a transform and its workspace.

### CPU rendering

The retained scene benchmark measures rasterization and buffer clearing with debug drawing enabled. It excludes Swing presentation and network publication.

| Objects | Resolution | Median ms/frame | Bytes/frame |
| ---: | --- | ---: | ---: |
| 10 | 800 × 450 | 0.379 | 926.4 |
| 10 | 1280 × 720 | 1.858 | 925.2 |
| 100 | 800 × 450 | 0.418 | 125.2 |
| 100 | 1280 × 720 | 1.655 | 125.2 |

Use the comparison script with a separate checkout at the baseline commit. It builds both source sets and compiles the same harness against the baseline without changing its source or branch.

```powershell
.\scripts\compare-jolt-migration.ps1 -Baseline C:\path\to\SpaceFlight-2d
.\gradlew.bat benchmarkSceneRendering benchmarkReferenceFrames benchmarkCelestialSimulation
.\gradlew.bat test benchmarkClasses -Pheadless=false --console=plain
```

The recorded matrices and frame and rendering results are retained under `docs/benchmarks`. The comparison script writes new results under the ignored build directory. The source-count method counts Java files and physical lines under each module's main, test and benchmark source sets, including comments and blank lines.

## Source counts

| Source set | 2D files / lines | 3D files / lines |
| --- | ---: | ---: |
| Production | 174 / 19,075 | 166 / 15,843 |
| Tests | 65 / 7,433 | 62 / 4,966 |
| Benchmarks | 10 / 1,520 | 12 / 1,690 |

## Limitations and remaining work

- The rasterizer prioritizes correctness and simplicity. Large scenes, high resolutions, planet tessellation and debug drawing need more profiling. There are no textures, shadows or GPU acceleration.
- Native Jolt artifacts currently target Windows x64. Java and native float precision boundaries still need testing at extreme velocities and large shapes.
- Construction persistence is explicitly rejected. Celestial-only save and load remain supported.
- Long-duration, high-warp construction travel and dense multi-client scenes need further measurement. The benchmark does not include network serialization, snapshot publication or UI presentation.
- Control inputs use fixed starter thruster pairs. There is no automatic stabilization or general thrust allocation.
- Gravity remains pairwise. Large celestial populations will require a separate performance decision.

## Decisions for review

- Decide whether the 3D controls and perspective view are suitable for the permanent game.
- Review the provisional 240 Hz default with representative player constructions and high time acceleration.
- Decide when to expand platform support, persistence and rendering fidelity. Those changes remain outside this migration.
