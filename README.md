# SpaceFlight

SpaceFlight is an experimental 2D orbital construction game. This branch uses
Jolt JNI 8.0.0 for construction-body motion, connections and collision response.
SpaceFlight continues to own celestial integration, component identity,
parent-relative state, networking, snapshots and save policy. The configured Jolt
native library currently targets Windows x64.

Read the [Jolt migration and code-size report](C:\Users\antho\Desktop\devenv\Angellight\SpaceFlight\docs\JOLT_2D_MIGRATION.md),
[physical hierarchy guide](C:\Users\antho\Desktop\devenv\Angellight\SpaceFlight\docs\PHYSICAL_HIERARCHY.md),
[contact and connection model](C:\Users\antho\Desktop\devenv\Angellight\SpaceFlight\docs\CONTACT_MODEL.md),
and [measured physics comparison](C:\Users\antho\Desktop\devenv\Angellight\SpaceFlight\docs\PHYSICS_PERFORMANCE.md).

## Project modules

| Gradle module | Responsibility |
| --- | --- |
| Root application | Desktop composition, in-process server and local save UI |
| `client` | Client loop, camera, component rendering, inspection and UI |
| `server` | Authoritative simulation, connections and headless runner |
| `shared` | World state, geometry, physics, snapshots, serialization and networking |

The dependency direction is root application to client, server and shared. Client
and server both depend on shared. Angellight Engine remains a separate project
artifact.

## Desktop controls

Start the integrated desktop client and authoritative in-process server with:

```powershell
.\gradlew.bat run
```

The default world is the solar system. Pass `--environment=empty-space` for an
empty environment. After the client handshake, the server creates an independent
starter construction for that connection in orbit around the existing planet.
Each construction contains one structural beam and two force components attached
at two points each. The client renders the components independently and follows
the beam using the existing camera presentation.

- **W** activates both thrusters.
- **A** activates the right thruster.
- **D** activates the left thruster.
- Combined keys activate the union of their thrusters. With no thrust key held,
  both thrusters deactivate.

Thruster force acts at the component's configured local point. Rotation follows
from off-center thrust and the fixed connections. There is no direct torque
control or automatic stabilization.

## Multiplayer and persistence

The server keeps the simulation and control authoritative. A connection receives
only its own component IDs and may request operating values for those components.
Invalid, negative starter throttle and unauthorized component requests are
ignored. A disconnect sets that connection's thrusters to zero and leaves the
construction in the world. Separate TCP clients are covered by the
`TcpComponentControlTest` integration test.

Saving a world containing construction components is rejected while construction
and connection persistence are undefined. Celestial-only save and load remains
supported.

## Headless simulation

```powershell
.\gradlew.bat runHeadless --args="--environment=empty-space --duration=2"
.\gradlew.bat runHeadless --args="--unrestricted --duration=10 --diagnostics-per-second=0.5"
```

The headless runner defaults to 240 updates per simulated second and 100 physics
substeps per update. Use `--substeps=N` to change the subdivision. Its full options
are available with `--help`.

## Verification

Run the retained tests and compile benchmark sources with:

```powershell
.\gradlew.bat test benchmarkClasses --no-daemon --max-workers=2 -Pheadless=true --console=plain
```

The benchmark compares baseline commit `8e4aa84` with the Jolt path using identical
sparse, constrained, touching-contact and thrust workloads. The migration report
separates source-line counts from runtime dependencies and documentation.

## Deferred limits

Construction persistence, non-Windows native artifacts, automatic physics-region
transfers, structural damage from Jolt contact events, and long-distance travel
between celestial scales are not implemented. Jolt world positions and connection
pivots use its double-precision Dp API. Shape dimensions, forces, impulses,
velocities and timestep cross float-based Java APIs. See the migration report for
the detailed boundary and measured limitations.
