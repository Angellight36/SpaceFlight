# Milestone 10.7–10.9: frames, planetary surfaces and verification

## Hierarchical reference frames

`PhysicalBody` stores local position, velocity, acceleration, orientation and
angular rates relative to its assigned parent. `ReferenceFrame` is a coordinate
system only; parent assignment does not attach the body physically or create a
separate physics environment. The universe is the stationary root.

Conversions are exposed for positions, directions, velocities, accelerations,
orientations, angular velocity and angular acceleration. Direct frame-to-frame
operations compose through the nearest common ancestor, retaining precision for
small local differences at large universe coordinates. Ancestor paths are
cached; changing a body's parent advances a shared topology revision. Pose
transforms remain live and are not cached across simulation changes.

Velocity and acceleration conversion include translating and rotating-frame
terms, including Coriolis, centrifugal and Euler acceleration. Reparenting
preserves the body's current inertial position, velocity, acceleration and
orientation. Cycles, cross-GameState parent links and self-subtrees are rejected.
Serialized parent IDs resolve after all bodies are reconstructed, so registry
ordering does not define the hierarchy. Physics solvers continue using common
inertial coordinates.

Orbital predictions use the inertial velocity difference expressed in the
reference body's current axes. Inspection separately uses rotating-frame
velocity, which correctly reports zero ground-relative speed for a ship at rest
on a rotating surface. This distinction avoids subtracting planetary spin from
the ship's predicted orbit.

The orbit overlay restores those captured axes before drawing: each sampled
point uses `R(referenceHeading) * relativePoint + referencePosition - cameraPosition`,
then receives the same camera rotation and pixel scale as the ship and planet.
Clipping and adaptive sampling operate in the captured reference axes, using
the inverse-transformed viewport. Apsis markers share that transform; label
glyphs cancel the combined reference/camera rotation to remain upright. The
reference pose comes from the orbit's own immutable publication, never a live
body or a separately refreshed diagnostic cache.

The alignment regression suite renders actual frames to Java2D images and
checks the path at the displayed ship, its inertial relative-velocity tangent,
reference centers, apsis markers and upright labels. It covers free and
planet-locked camera orientation, ship following, automatic nearest-reference
changes, refreshed publications, retrograde and escaping trajectories, packet
round trips and coordinates near 10¹² m. The previous overlay omitted the
reference-heading rotation, which displaced eccentric paths even though the
common camera transform and snapshot publication were already consistent.

Automatic reference-frame selection remains a near-term follow-up. Generation
currently assigns the starter planet to its star, moons to their planet, and
other bodies to the universe explicitly.

## Camera and planetary presentation

Camera position and orientation targets are independent client-side choices.
The view can follow a ship while inheriting a planet's axes, or follow a body
without inheriting its rotation. Mouse-to-world vectors and oriented thrust use
the camera's current rotation. Foreground world geometry now shares the same
camera transform as background geometry.

Starter planets and moons have disk inertia and simulated one-day rotation.
Forces and surface contact torques use the ordinary rotational integrator; no
code holds their angular velocity constant. Spawn placement uses current planet
position, outward orientation, planet translation and tangential surface
velocity, with existing occupied-position checks.

Celestial surface marks are deterministic from the body's persistent appearance
seed and remain in local coordinates as the body rotates. Detail levels are
selected from screen size, with more marks retained near the visible limb. The
renderer visits only procedural cells intersecting the visible viewport and
caps each draw at 128 candidate cells. Instead of relying on Java2D's ellipse
clip (which showed edge leakage at extreme zoom), each mark is checked against
the true disk with a screen-pixel safety margin before drawing. The renderer
does not transmit texture bytes, build a full-resolution image, or change
collider geometry. Features are coarse marks rather than terrain or landforms.
Java2D still performs drawing and rasterization.

## Performance measurements

The subsequent [milestone 10.9 performance investigation](PHYSICS_PERFORMANCE.md)
supersedes the resting-contact/configuration findings below. It corrects the
dedicated launcher's separate 1,000-step constant, hierarchical writeback,
conservative rotating sweeps and inconsistent friction error estimates. The
historical tables below remain as the initial measurements, not current costs.

Measurements below were collected on the development Windows machine with
GraalVM/JDK 21.0.10 on 2026-12-05. The simulation benchmarks bypass Engine
scheduling, rendering, sockets and UI. They are directional microbenchmarks,
not claims of production server TPS. `benchmarkSimulationScale` warms two
updates and averages eight updates at 240 simulated updates/s. `benchmarkOrbitalTimesteps`
compares the Solar System for one simulated second and compares one server
interval at 1x, 100x and 1,000x acceleration against 1,000-substep results.

| Local workload | 10 subdivisions | 1,000 subdivisions | Notes |
| --- | ---: | ---: | --- |
| Sparse, 1 ship, elapsed/update | 0.127 ms | 1.640 ms | About 13× less work at 10 |
| Sparse, 8 ships, elapsed/update | 0.245 ms | 6.976 ms | 28× lower elapsed time at 10 |
| Sparse, 32 ships, elapsed/update | 0.586 ms | 23.614 ms | About 40× lower elapsed time at 10 |
| One resting ship on starter planet, elapsed/update | 5.980 ms | 21.574 ms | Contact solving dominates both settings |
| Eight resting ships on starter planet, elapsed/update | 36.977 ms | Not run | About 27 updates/s; high-contact work needs further tuning |

With eight ships resting on the planet, the last update performed about 90,000
trajectory checks at both 1 and 10 subdivisions. Four resting ships took about
17.6–18.8 ms per update at 1–10 subdivisions. These short runs show that lowering
global subdivisions helps sparse pair screening, but does not cure expensive
ongoing contact groups. The 4.5 TPS remote server observation supplied for this
milestone has not been reproduced on the remote host, so its full cause remains
unconfirmed.

A fresh controlled one-ship surface-contact run took about 1,177 ms of CPU per
simulated second at an effective 7.5 ms interval, with 193,233 trajectory
checks and 373 contact events over the 0.06-second trial. At 1 ms intervals it
took about 3,106 ms per simulated second and 733,900 checks. Extremely fine
intervals increased work sharply. These readings are collision-work microbenchmarks
and should not be compared directly to the sparse-world update timings above.

The compliant-box impact benchmark also shows contact-energy sensitivity to
the selected interval. For the same test impact, measured energy residual grew
from 2.44 × 10⁻¹⁰ J at 0.2 ms to 6.51 × 10⁻⁸ J at 1 ms, 1.66 × 10⁻⁵ J at 8 ms,
and 4.44 × 10⁻² J at 60 ms. Momentum error stayed near floating-point precision
(about 10⁻¹⁵ in this run). Coarser intervals completed faster per simulated
second but lost impact-energy accuracy and changed peak contact speed. This is
a measured limit of the current continuous contact approximation; it does not
justify silently imposing an acceleration cap or claiming timestep-independent
contact results.

For the generated Solar System over one simulated second, 10 subdivisions took
60.1 ms versus 1,334.5 ms at 1,000. Maximum position difference from the
1,000-step result was 1.86 × 10⁻⁵ m; maximum velocity difference was 1.11 ×
10⁻⁹ m/s. Relative energy drift was −4.66 × 10⁻¹³ and normalized momentum
error was 9.79 × 10⁻¹⁰. At 1,000x acceleration, one 4.167-second server
interval with 10 subdivisions differed from its 1,000-subdivision reference by
up to 6.11 mm and 3.10 × 10⁻⁷ m/s; relative energy drift was −8.34 × 10⁻¹².
This test covers sparse orbital motion, not a long high-warp surface-contact run.

`benchmarkReferenceFrames` measured the median cost of getting position,
velocity and acceleration through a cached hierarchy path. A depth-zero frame
set took about 377 ns and depth eight about 1.28 µs on this workstation. The
measured cost grew with hierarchy depth; frame traversal is visible but small
relative to the contact-heavy updates above.

An eight-second production-path probe compared the same four-entity Solar
System locally through in-process and loopback TCP transports. Both reached
about 240 server updates/s and 30 snapshots/s after warmup. In-process median
application RTT was 1.18 ms, median input-to-authoritative-snapshot was
21.46 ms, and median input-to-paint was 41.18 ms. Loopback TCP measured 6.52,
22.41 and 41.43 ms respectively. At steady state, the server reported roughly
0.24–0.27 ms physics, 0.14–0.18 ms snapshot generation and 1.03–1.13 ms text
serialization per update. TCP writer queue and flush delays remained below
about 0.3 ms in the sampled windows. These are local single-client results;
they do not explain the supplied remote-host measurements. The probe's drag is
now aligned with the observed ship heading, so randomized spawn orientation
does not silently produce a zero-thrust sample.

The isolated diagnostics benchmark measured force-breakdown reconstruction at
about 33.7 µs for 256 bodies. Formatting the full text for that sample took
about 2.5 ms per 10 Hz refresh, or about 0.10 ms amortized per 240 Hz outer
update. Whole-pipeline diagnostics comparisons varied by several percent in
short paired runs, so the isolated timing is the more useful estimate.

`benchmarkPlanetTexture` renders the visible limb into a headless Java2D image
after warmup. With the 128-cell cap, median texture-draw time was 1.499 ms at
the desktop's 0.025 world scale (12,500 px screen radius), 0.025 ms at scale 1,
and 0.005–0.024 ms at the larger tested screen radii. These are local
microbenchmark timings and are sensitive to Java2D/JIT state. The cap bounds
worst-case mark work, but very large nearby bodies consequently show sparse
surface detail rather than a continuously dense texture.

### Snapshot payload audit

The repaired `auditSnapshotPayload` benchmark now completes the application
handshake before sending test inputs. At the existing snapshot format and
30 Hz publication rate, the Solar System averaged 47,399 bytes/frame with one
player and 64,465 bytes/frame with two. A single-planet world averaged 13,865
bytes/frame; empty space averaged 4,624 bytes/frame.

For one Solar System player, copied orbit predictions and celestial references
accounted for 65.8% of serialized bytes, and force/contact diagnostics accounted
for 17.5%. Static or on-change fields were 2.9%; ordinary dynamic state was
3.7%. Independent GZIP level 1 frames averaged 7,131 bytes (15.0% of input),
with 0.238 ms median compression and 0.099 ms median decompression. Level 6
averaged 5,150 bytes (10.9%), with 0.524 ms median compression and 0.076 ms
median decompression. Compression is not enabled in the protocol. These figures
favor first reducing repeated orbit/reference and diagnostic payloads, then
re-measuring; a wire-format redesign is deferred.

The input audit finished the handshake before counting intent packets. It
observed 240 packets / 23,041 payload bytes for 240 changing drag samples, no
packets for 240 repeated stationary samples, and one 95-byte release packet.
This confirms unchanged intents are suppressed and release remains explicit.
The interactive probe now uses the same 10-subdivision desktop default as the
server; historical latency rows in `NETWORK_LATENCY.md` still describe the
older 1,000-subdivision configuration.

### Subdivision choice

The local desktop authoritative server now defaults to 10 physics subdivisions
per 240 Hz update, exposed as `ServerLoop.DEFAULT_PHYSICS_SUBSTEPS` and
overridable through the constructor. The headless runner retains its separate
100-subdivision default and accepts `--substeps`. The 10-step choice is based on
the sparse-orbit error and local cost measurements above; it does not impose a
time-acceleration limit. Dense contacts and substantially higher acceleration
remain workload-sensitive.

## Verification and remaining limitations

The latest full desktop-enabled Gradle run completed 328 tests (one platform-dependent
symbolic-link test was skipped); `assemble` and `benchmarkClasses` also
succeeded.

Automated coverage includes nested and sibling transforms, all rotating-frame
acceleration terms, reparenting and cache invalidation, save/load parent-link
restoration, snapshot inspection versus inertial orbital prediction, camera
target independence, camera-rotated foreground geometry, deterministic texture
at large coordinates, and existing rotational contact, thruster, wreck,
respawn, multiplayer-handshake, snapshot and save/load tests.

Local in-process and TCP integration tests are automated in the test suite.
No remote two-client gameplay session or extended GUI landing/takeoff session
was performed during this verification. Milestone 10 remains open until the
remote workload and longer high-acceleration contact behavior are checked.

## Navigation and initial combat pass

The subsequent navigation/usability pass adds snapshot-only velocity axes,
approach and braking estimates, interception/rendezvous mathematics, camera
rotation offsets, Ctrl-drag camera control and a server-authoritative physical
starter projectile. The optional `combat-test` environment provides nearby
stationary spacecraft targets. Protocol version 3 is required on both endpoints.
The 64-projectile cap was selected after a local no-render benchmark measured
about 0.785 ms/update at 64 rounds and 3.054 ms/update at 128 stress bodies
(240 outer updates/s, 10 physics subdivisions). The production Moon impact
benchmark completed across its sampled intervals without the prior refinement
exception; material-failure cases took 2.77–4.59 ms per collision interval in
the short local runs. See [navigation, flight usability and combat](NAVIGATION_AND_COMBAT.md)
for equations, assumptions and complete measurements. Automated work for this
pass is complete, but manual remote multiplayer/gameplay verification remains
open, as does milestone 10.9.
