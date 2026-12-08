# SpaceFlight

**Rigid physics branch:** authoritative simulation resolves swept impacts with
one-shot rigid Coulomb impulses and persistent normal support with static and
kinetic friction. The older compliant `CollisionSolver` remains in the source tree
for reference and its compliant advancement path is not invoked.

## Experimental rigid contact policy

Each active collider pair is queried with the existing swept detector. Contacts whose
impact times differ by at most `max(1e-12 * interval, 16 ulps)` are solved as one
restitution/friction batch. The impulses use both bodies' translational mass and
rotational inertia. Restitution is the geometric mean of the two collider values and
is applied only to a newly closing impact. Impact friction first attempts a static
no-slip impulse and falls back to a kinetic impulse bounded by the normal impact.

The contact solver keeps touching pairs active across interval segments. It solves a
unilateral normal-acceleration constraint and a tangential Coulomb row at each contact
point. Relative point velocity includes both bodies' spin and moving reference frames.
At speeds below `0.05 m/s`, the row attempts static support up to the geometric-mean
static coefficient times normal load. If the demand exceeds that limit, or the contact
is already sliding, kinetic support uses the geometric-mean kinetic coefficient and
opposes the current slip direction. The advancer splits at predicted kinetic zero-slip
times and re-evaluates static capture there, avoiding a friction impulse that reverses
slip. Contact forces and impulses are equal and opposite and include torque about each
center of mass. Temporary forces are restored after each trajectory segment, so
prepared external forces and torques remain present exactly once across interruptions.
Contact matrices use rotational effective mass and universe-space poses and velocities;
state commits remain parent-first.

Initial overlaps use a temporary conservative policy: translate bodies along the
reported contact normal in inverse-mass proportions, then remove inward normal speed
with a zero-restitution constraint. This translation adds no kinetic energy. It does
not rotate bodies during positional correction. Once an overlap is corrected, the
pair enters persistent normal and Coulomb support.

The solver uses a `1e-9 m/s` normal-speed tolerance, `1e-10 m/s^2` support residual,
128 overlap-correction iterations at 0.4 relaxation, and up to 1024 force-constraint
iterations. Friction rows use 0.8 relaxation; normal-only rows use 1.9. Position
correction leaves a 0.1-tolerance slop and fails if penetration remains deeper than
eight spatial tolerances. Impact batches use up to 128 iterations with a `1e-10 m/s`
residual target. Detector searches retain a 200000-iteration budget. If a constraint,
detector query, or 4096 impact/friction-event interval limit cannot be resolved,
advancement throws before advancing unchecked through the known candidate; it never
silently discards the remaining time. The remaining duration is included in
event-limit errors.

This temporary path has one representative contact sample per collider pair and no
persistent warm-start or full manifold solver. A single sample can permit slow rolling
or rocking where a real shape would have several simultaneous supports. Static support
does not model deformation, and kinetic friction applies only at contacts with positive
normal support. Very dense or poorly conditioned contact sets may exceed the fixed
iteration budget and fail explicitly. Pair search remains quadratic in registered
colliders; spatial partitioning is deferred.

Open this directory in VS Code. Install the recommended Java and Gradle extensions,
then wait for Java project import to finish. Gradle declares the source layout and
attaches the selected engine's sources and Javadocs from `lib/repository`.

Classes are grouped under `com.angellight.spacegame` by responsibility:

| Package | Contents |
| --- | --- |
| Root | `GameState`, `GameSimulation`, `GameInitializer`, and `Main`: authoritative ownership, physics, and startup |
| `network` | Client and server loops, packets, TCP and in-process transport, and local save requests |
| `math` | `Angle2D`, `Vec2`, and `VectorMath` |
| `physics` | Physical state, integration, collision/gravity solvers, mass contracts, orbital aggregates, and hierarchical translating/rotating reference frames |
| `world` | Universe hierarchy, celestial bodies, body factories, and world initialization |
| `ship` | Spacecraft state, player controls, and ship intent |
| `camera` | Camera state and camera controls |
| `inspection` | Custom inspection panel, observed/reference selection, and force diagnostics |
| `navigation` | Snapshot-only navigation measurements and interception estimates |
| `combat` | Server-authoritative starter projectile requests and physical projectile entities |
| `snapshot` | Immutable component observations, update stamps, frozen celestial references, and snapshot generation |
| `orbit` | Pure instantaneous two-body orbital calculations and trajectory classification |
| `render` | Frame supply, visual components, HUD, grid, adaptive orbit overlay, input handlers, and the renderable registry |

Tests mirror these packages. The entry point remains
`com.angellight.spacegame.Main`, so existing launch scripts keep the same target.
Related world and factory classes stay together to preserve package-private
lifecycle boundaries.

`Main` starts an authoritative `ServerLoop` and a desktop `ClientLoop`
connected in process. The server scheduler runs at 240 updates per second with
10 physics substeps per update by default. It owns the universe, physics registry,
players and clock. The client uses the same packets, snapshot presentation,
camera and controls as a TCP client.

Desktop and dedicated servers now share that subdivision default. Set
`-Dspaceflight.physicsSubsteps=N` for Java launches, or `-PhysicsSubsteps N` in
the remote launcher, to override it explicitly. The startup log and F3 diagnostics
show steps per tick. See the [milestone 10.9 performance investigation](docs/PHYSICS_PERFORMANCE.md)
for corrected rotating contacts, measurements and remaining timestep limits.

After the local client completes its handshake, the server creates its starter
player. On a planet, the ship starts at a randomly selected unoccupied surface position,
faces outward, and inherits the planet's translation and tangential surface velocity. The client follows the assigned spacecraft's visual after receiving
its first snapshot. See [transport and single-player](docs/TRANSPORT.md) and
[state and simulation ownership](docs/STATE_AND_SIMULATION.md).

Connections must answer the server's random challenge with protocol version 3
before a player or spacecraft is created. The default deadline is 10 seconds;
change it for desktop and dedicated servers with
`-Dspaceflight.handshakeTimeoutMillis=15000`. This is protocol verification,
not user authentication. See the transport guide for packet details.

When the assigned ship fails, its physical wreck remains in the world and a
**Respawn** button appears. The server validates the request, retains the same
player, and assigns a new spacecraft. The client and server must both include
this version's respawn and ship-targeted input packets.

For the Windows TCP server, use `deploy-server.ps1` to update `friend-server`
and `connect.ps1` to join through `angellight.ddns.net:25565`. See
[multiplayer deployment and PSMUX commands](docs/MULTIPLAYER_DEPLOYMENT.md).
To make a client ZIP that can be extracted and launched without the source
repository or Gradle, run `package-client.ps1`. Client runtime and connection
instructions are included in the archive; see [the client distribution guide](docs/CLIENT-README.md).
Press **F3** for the multiplayer network HUD. See
[latency measurements and echo tests](docs/NETWORK_LATENCY.md).

## Headless runner

```powershell
.\gradlew.bat runHeadless --args="--environment=empty-space --duration=2"
.\gradlew.bat runHeadless --args="--unrestricted --duration=10 --diagnostics-per-second=0.5"
.\gradlew.bat runHeadless --args="--load=flight.save --duration=10 --save=continued.save --diagnostics-file=build/flight.txt"
```

| Option | Default and behavior |
| --- | --- |
| `--updates-per-second=N` | 240 fixed updates per simulated second. Scheduled mode paces those updates against the wall clock. |
| `--substeps=N` | 100 physics substeps per Engine update |
| `--diagnostics-per-second=N` | Defaults to 1. Scheduled mode requires a positive integer rate per wall-clock second. Unrestricted mode accepts any finite, nonnegative rate per simulated second. Use 0 there to keep only the final report. |
| `--unrestricted` | Run without wall-clock pacing. Reports are emitted after completed updates, at most once per update. |
| `--duration=SECONDS` | Run indefinitely when omitted. A duration measures additional simulated time, including when resuming a save. Use zero to report or save the starting state. |
| `--environment=NAME` | `solar-system`. Also supports `single-planet`, `empty-space` and `combat-test`. Omit when using `--load`. |
| `--save-directory=PATH` | `~/SpaceFlight/saves` |
| `--load=FILENAME` | Start from a named save in the save directory instead of generating a world. |
| `--save=FILENAME` | Write a new save in that directory after the scheduler returns. |
| `--diagnostics-file=PATH` | Also write diagnostics to a new UTF-8 file. Terminal output remains enabled. |
| `--help` | Show the option summary. |

Quote paths with spaces inside the Gradle argument string. Output files must
have unused names. Diagnostic reports contain simulation time, update count,
environment, and registered body count. A final report is emitted if the
periodic output did not already capture the final state.

Scheduled runs use the independent Engine scheduler at the configured wall-clock
rate. Both modes advance without player input and shorten the final update when needed to
reach the requested simulated time. Interrupting the process externally, such as
with Ctrl+C during an indefinite run, does not guarantee a final save.

## Persistent object IDs

Persistent state/world containers, entities, physical bodies, the shared physics
registry and logical players implement `Identification`. Their final `getID()`
values are assigned once by that `GameState`'s `identification` allocator,
independently of registry membership and existing player control keys or
inspection labels. Each state has its own sequence, so different states may have
the same numeric IDs. `state.identification.getCurrentCount()` exposes the
allocation diagnostic; ordinary updates do not increase it unless new persistent
objects are constructed.
See [ID scope, exclusions and verification](docs/PERSISTENT_IDENTIFICATION.md).
The [serialization and deserialization guide](docs/SERIALIZATION.md) describes
the explicit codec registry, reconstructed references and current format limits.

## Startup environment

Select the environment at launch; no initialization code needs editing. Solar
System remains the default, including its existing masses, positions, orbital
initialization, surface spawn and initial zoom.

| Argument | Contents | Initial view scale |
| --- | --- | --- |
| `--environment=solar-system` | Existing star, planet and moon | 4e-6 px/m |
| `--environment=single-planet` | One 1e21 kg, 500000 m radius planet at rest at the origin; ship on its surface | 64 px/m |
| `--environment=empty-space` | Only the ship, at the origin with zero linear and angular velocity | 64 px/m |
| `--environment=combat-test` | Three stationary spacecraft targets with a randomized player spawn nearby | 32 px/m |

```powershell
.\run.ps1
.\run.ps1 -GameArguments '--environment=single-planet'
.\run.ps1 -GameArguments '--environment=empty-space'
.\run.ps1 -GameArguments '--environment=combat-test'
# Or: .\gradlew.bat run --args="--environment=empty-space"
```

`SimulationEnvironment` contains the startup selection and initial viewing scale.
`GameInitializer` creates startup state in every mode. `ServerLoop` adopts
that world and spawns players as connections arrive.
`UniverseGenerator` reuses the same starter planet preset.
Single Planet applies no immobilization: the planet integrates forces and
responds to contact normally. Empty Space has no star systems or celestial
registrations. All modes keep the same gravity solver, contact solver, physics
substeps, camera, controls and renderer.

The world hierarchy is `Universe` -> `StarSystem` -> `CelestialBody`. Each
universe owns its `starSystems` registry, and each system exposes live, read-only
iteration through `bodies`.
All celestial objects use the same concrete `CelestialBody` class. `StarSystem`
receives the shared physics and renderable registries when constructed. Its
`spawn` method adds a body to the system, registers its physical component, and
registers its currently owned visuals. It records the body's owning system;
`body.getStarSystem()` is null before spawning and returns that system afterward.
Spawning into another system throws before any registration changes. Transfers
and removal are deferred; use `spawn` rather than directly editing membership.
Each `CelestialBody` and `SpaceShip` owns its own concrete `PhysicalBody`; the
hierarchy containers delegate force preparation.

`PhysicalBody` stores the shared translational state as doubles and can own an
optional `CircleCollider` component:

| Property | Internal unit |
| --- | --- |
| Inertial mass (`getMass()`) | kilograms (`kg`) |
| Position | meters (`m`) |
| Velocity | meters per second (`m/s`) |
| Acceleration | meters per second squared (`m/s^2`) |
| Accumulated force | newtons (`N`) |

All physical quantities use SI internally. Rendered radius remains geometry on
`CelestialBody`; the collision proxy's radius lives on `CircleCollider`.
Classification, materials, construction, and fuel systems belong
to the owning entities. They can calculate mass and call
`physicalBody.setMass(...)` or `adjustMass(...)`; the physical component stores
the authoritative current mass, read through `body.physicalBody.getMass()`.

`OrbitalBody.getGravitationalMass()` is a separate getter whose default returns
`getMass()`. PhysicalBody is extensible so implementations can override that
getter and determine gravitational mass independently. There is no required
calculation, multiplier, or gravitational-mass setter. Gravitational mass may be
positive, zero, or negative, and must remain finite. Inertial mass remains positive
and finite; integration divides forces by `getMass()`.

`GravitySolver` calculates each pair's gravitational force across the existing
`PhysicsRegistry`, using only the two `getGravitationalMass()` values and adding
equal and opposite forces. Ships, celestial bodies, and other registered physical
bodies use the same path, including bodies owned by different star systems.
Each unordered pair is processed once per substep. An interaction is skipped if
either mass is zero or the positions coincide; other prepared forces remain untouched.
The integrator and gravity code consume the getters without knowing how the
values are determined. A custom component can be supplied through
`new CelestialBody(kind, physicalBody, radius)`; that entity takes ownership of
the component, which must not be shared between entities.

`PhysicsRegistry.update` captures the prepared world-space force and torque for each
body, then advances position, velocity, orientation and angular velocity assuming those
loads are constant for the interval. `MotionTrajectory.capture(body).at(seconds)`
samples the same equations without modifying the body or consuming its forces. Capture
a new trajectory after changing a body's motion or prepared loads. A prediction is in
inertial universe coordinates and does not predict changing gravity, thrust direction,
or collisions. Bodies in nested reference frames are committed parent before child.

`RigidCollisionDetector` offers swept queries using prepared trajectories and undeformed
collider geometry. It reports the earliest pair, time, A-to-B normal, world contact point,
and whether the contact overlaps, approaches, touches, or separates. The active impact query
selects closing contacts so an existing separating contact cannot hide a later pair. Queries
use the collider's existing convex proxy, a conservative point-speed bound for translation and
rotation, and a spatial tolerance for near-grazing contact. The tolerance is the larger of
`1e-9` times the combined bounding radii (with a 1 m floor) and eight coordinate ULPs. Near
misses within that distance can be reported as contacts; searches that cannot converge within
200,000 iterations throw instead of silently reporting no contact.

`RigidCollisionAdvancer` is the authoritative event loop. It captures trajectories from the
prepared force and torque, advances the whole registry to the earliest impact, resolves it, then
captures new trajectories for the remaining interval. It keeps external loads prepared across
all segments and clears them once after the interval. Every segment commits captured inertial
state parent frame first. Multiple impacts at one or nearly the same time are processed in
registry order. Relative normal speeds under `1e-9 m/s` are treated as non-closing. The event
loop allows 4096 impacts and 128 consecutive near-zero-time events. If a budget or detector
search limit is reached, the remaining duration still advances under prepared loads without
more collision queries, and `AdvanceResult.uncheckedCollisionSeconds()` reports that duration.

`RigidCollisionResponse` calculates the normal relative velocity at the shared contact point,
including angular motion, then applies equal and opposite impulses. Its effective inverse mass
includes each body's inverse mass and the squared contact-arm cross normal divided by moment of
inertia. Restitution combines as the geometric mean of the two collider values. Separating and
non-closing contacts receive no impulse, and the response leaves force accumulators and collider
geometry unchanged.

Initial overlaps deeper than the detector's spatial tolerance are ignored while the pair remains
overlapped. Touching contacts receive an impulse only while closing. This keeps an overlap from
repeatedly producing zero-time events; it also means an initially overlapping pair can remain
interpenetrating until motion separates it. The active path has no persistent resting support, so
sustained contact under gravity can sink or separate between impacts.

The active advancer checks attached colliders across the shared physical registry,
independently of entity types or star-system ownership. Bare `PhysicalBody` instances have no
collider and do not collide until one is attached. Celestial bodies receive a circle matching
their geometric radius unless their supplied
physical component already has a collider. The prototype ship uses a 1 m by
0.6 m oriented box. Its local hull geometry determines center of mass and inertia.

Collision configuration remains independent of mass and rendering:

```java
physicalBody.setCollider(new CircleCollider(2.5, 0.8, 0.5));
physicalBody.getCollider().setRadius(3);
physicalBody.getCollider().setFriction(0.7, 0.4);
physicalBody.setCollider(null); // Disable contact response while retaining gravity and integration.
```

Radii must be positive and finite. The dimensionless friction coefficients must
be finite with `0 <= kinetic <= static`; values greater than one are allowed.
Defaults are 0.6 static and 0.4 kinetic. These values remain part of collider
configuration, but the active normal-only response does not apply friction.

### Legacy compliant contact model (inactive)

The following compliant implementation is preserved as a reference and does not participate
in authoritative advancement. Its descriptions of deformation, material failure, friction,
and sustained support are not behavior of the active rigid-impact path.

The legacy model uses a continuous hybrid method. Swept checks find where circles
enter the compliant region or reach a hard deformation limit. Compliant
materials share directional compression by stiffness and apply restoring
and friction forces over the contact interval. At hard limits, the solver
uses momentum-conserving impulses or sustained support. Starter materials are
defined in `StarterMaterials`; celestial surfaces are unbreakable, stars are
rigid, and spacecraft are breakable. Their values are experimental and can be
adjusted independently of physics code.

The legacy solver advances movement through contact events. Its historical landing
behavior is retained here only as documentation; it is not available through the current
simulation. Thrust strength still uses screen displacement and is independent of zoom.

See the [contact model status and legacy reference](docs/CONTACT_MODEL.md) for
historical material configuration, diagnostics, measurements and sweep limitations.

`Vec2` is a mutable object with public double fields `x` and `y`. Arithmetic lives
in `VectorMath`; `add` and `scale` return new vectors and leave their inputs unchanged:

```java
Vec2 pos = new Vec2(0, 0);
Vec2 velocity = new Vec2(3, 4);
double dt = 2;
pos = VectorMath.add(pos, VectorMath.scale(velocity, dt));
```

`sum(Vec2...)` combines any number of vectors; an empty sum returns a new zero
vector. `subtract`, `dot`, `length`, `distance`, and `normalize` provide the other
basic operations. Normalizing a zero vector returns zero. Vector results are new
objects, so these operations do not change the supplied vectors.

Standard physical-body vector getters return independent mutable copies. State changes go
through `setPosition`, `setVelocity`, and `setAcceleration`, which accept either
two doubles or a `Vec2` and copy its components. The factory's position and velocity
methods also accept copied `Vec2` inputs. Each property and factory starts with
its own vector; there is no shared mutable zero constant.

`addForce` accumulates forces for the tick and `clearForces` explicitly resets
them. Neither operation integrates motion. `getPositionView()` supplies a live,
read-only double-precision position to the renderer; simulation snapshots retain
the same precision. To apply a computed vector to physical state, pass it to
the corresponding setter. Editing a returned snapshot alone does not change the body.
The explicitly named `get...Ref()` accessors expose live mutable vectors for the
integrator. Setters can replace these vectors, so references must not be cached
across state replacement.

`BodyFactory` supplies star, planet, asteroid, and moon presets. Select a preset,
override properties as needed, then build the body:

```java
IDGenerator identification = state.identification;
CelestialBody star = BodyFactory.star(identification).build();
CelestialBody heavierStar = BodyFactory.star(identification).adjustMass(50).radius(12).build();
CelestialBody planet = BodyFactory.planet(identification).mass(20).build();
CelestialBody movingPlanet = BodyFactory.planet(identification).position(1000, 2000).velocity(0, 5).build();
```

`mass` replaces the configured value; `adjustMass` adds a signed amount. Each
preset call creates a fresh factory, and each `build` creates a new body that
retains its own kind and radius, plus an independent physical component holding
mass, position, and velocity. Position and velocity default to zero. Later factory
edits do not change earlier bodies. Builds require finite, positive mass and radius and do not register or
attach bodies to a system.

For construction tied to a system, select the same presets through a bound factory:

```java
StarSystem starSystem = new StarSystem(state.identification, state.physics, renderables);
var bodies = BodyFactory.forSystem(state.identification, starSystem);
bodies.star().spawn();
CelestialBody planet = bodies.planet().mass(20).position(1000, 2000).velocity(0, 5).spawn();
bodies.moon().spawn();
```

`SystemBodyFactory` delegates to the existing presets and returns the same
`BodyFactory` builder, so defaults and construction have one implementation.
`build()` always creates an unregistered body, even on a bound builder. `spawn()`
creates a new body and registers it through the selected system; calling it on
an unbound builder throws an error. Reusing a builder creates independent bodies.

Every celestial body owns a primary `BodyRenderable`, also present in its
`renderables` collection. It draws as a circle centered on the physical position,
with diameter twice the body's radius in meters. Stars are yellow, planets blue,
asteroids gray, and moons light gray. `body.renderable.setColor(...)` changes its
color. Each visual observes the live position view, so setting the physical
position moves it without rebuilding the visual.

`Frame` registers `BodyRenderer` with the engine's existing `RenderDispatch`.
Spawning registers the body's owned visuals automatically. A standalone `build()`
creates and owns its visual but leaves it unregistered; `starSystem.spawn(body)`
registers it later. Spawning the same body again into its owning system is safe
and also registers any additional visuals attached since its previous spawn.

Defaults are editable placeholders in SI units:

| Preset | Mass (kg) | Radius (m) |
| --- | --- | --- |
| `star()` | 1000 | 10 |
| `planet()` | 10 | 1 |
| `asteroid()` | 0.01 | 0.05 |
| `moon()` | 1 | 0.25 |

These presets choose configuration, not different physics implementations.
The moon preset does not yet establish an orbital parent or implement an orbit.

`PhysicalBody` implements `OrbitalBody` directly. Orbital initialization reads
mass, position and velocity from this component and updates its velocity through
the same interface. Position and velocity use independent `Vec2` snapshots in SI
units. CelestialBody owns classification, geometry and its physical component;
callers pass `body.physicalBody` to orbital APIs.

`OrbitalSystem` groups existing orbital bodies, including other OrbitalSystems.
It calculates total inertial mass, inertial center of mass, and inertial-mass-weighted velocity from live
members. Setting its velocity applies the difference from its current barycentric
velocity to every member recursively, preserving relative velocities and internal
orbital motion. Membership is fixed; empty groups and repeated bodies through
overlapping branches are rejected. These groups are initialization views, separate
from the simulation's `StarSystem` ownership containers. They create no physical
bodies, renderables, registrations, or additional gravitational forces.
Their gravitational mass is the signed sum of member gravitational masses,
including nested systems; it is not used as a barycentric weight.

`UniverseGenerator.initOrbit(OrbitalBody parent, OrbitalBody child)` sets the
child's counterclockwise circular velocity relative to the parent, using their
centers of mass and combined mass. The parent's velocity is unchanged. Initialize
inner pairs before placing their collective barycenter into an outer orbit:

```java
UniverseGenerator.initOrbit(planet.physicalBody, moon.physicalBody);
OrbitalSystem planetMoonSystem = new OrbitalSystem(planet.physicalBody, moon.physicalBody);
UniverseGenerator.initOrbit(star.physicalBody, planetMoonSystem);
OrbitalSystem stellarSystem = new OrbitalSystem(star.physicalBody, planetMoonSystem);
stellarSystem.setVelocity(new Vec2(0, 0));
```

The final operation subtracts overall barycentric drift from every member while
retaining internal motion. A stellarSystem can itself be the child of a further
outer orbit; apply the final drift correction to the outermost complete group.
Coincident barycenters are rejected before initialization changes any velocities.
The existing circular-speed formula assumes equal inertial and gravitational
masses. The initializer explicitly requires each supplied body or aggregate to
report equal positive finite masses; zero, negative, or unequal reported
gravitational masses are rejected before velocities change. It treats an
aggregate as a point at its inertial barycenter using the aggregate's reported
masses. Exotic orbital initialization is not implemented.

The three-body starter generator uses this hierarchy with its existing masses,
radii, and positions. At runtime, `GravitySolver` calculates pairwise gravity
between all registered physical bodies. Orbital aggregates are not registered and
add no extra gravitational interactions. Procedural generation remains deferred.

Map terminology is reserved for future navigation displays, such as minimaps
and star system maps.

`ClientLoop` implements the public `SimulationLoop` interface. Each
step invokes `OrbitControls`, `GridControls`, and `CameraControls`
before sending player input to the server. Camera movement uses
the engine's original duration, independently of the physics substeps and selected
simulation-time multiplier. `Frame`
implements `RenderFrameSupplier` and `RenderFrame`, receives the renderable
registry and Camera, and draws through the engine's `RenderDispatch`. Physics and
rendering membership remain independent.

`RenderableRegistry.getFollowTarget` caches the first marked visual in registration
order. Adding/removing visuals or changing a flag invalidates the cache. Register
with `add(renderable, true)` to mark a new target, or call
`setFollowTarget(renderable, true/false)` for an existing member. The ship marks
its visual when spawning. Duplicate registration preserves the existing flag.
These flags seed the Camera's initial selection; Camera owns subsequent tracking
and target selection. With no marked target it starts on the first registered
visual; an empty registry starts in free mode.

`Camera` owns a presentation position, its selected visual, and a replaceable
immutable `WorldScale`. `Frame` obtains both scale and stable, live follow bounds
from Camera. In free mode those bounds follow the camera's own position; in
tracking mode they observe the selected visual's center. A removed target leaves
the camera free at its last observed location. Camera operations never change
physical positions, velocities, forces, gravity, or simulation time.

The **Save games** panel is in the upper-right corner. **Save new** creates a
UTC-timestamped save. Choose an existing file from the dropdown and use the
mouse wheel to scroll the list. **Load** installs the chosen state at the next
tick boundary. To replace a save, click **Overwrite** and then **Confirm**.
Use **Refresh** to see files added or removed outside the game. Results appear
below the buttons.

The panel shows the absolute save directory, which defaults to
`~/SpaceFlight/saves`. Override it with the JVM option
`-Dspaceflight.saveDirectory="D:/SpaceFlight/saves"`. For the generated launch
script, set that option in `JAVA_OPTS`. Save writes and loads run on the local
server thread between simulation advances.

Controls while the window is focused:

| Input | Action |
| --- | --- |
| Mouse wheel up/down | Zoom in/out around the viewport center when no wheel target is under the cursor; scales by 1.2 per notch |
| Arrow keys | Pan at 400 screen pixels per second and enter free mode; diagonal speed is normalized |
| Space | Toggle free mode / tracking the last selected visual |
| W | Toggle the stationary world debug grid, once per press; enabled at startup |
| O | Toggle the two-body predicted orbit and apsis labels, once per press; enabled at startup |
| C | Toggle collision geometry and contact vectors for the inspected body; disabled at startup |
| A / D | Follow the previous / next registered visual, wrapping through the registry |
| Left or right mouse drag on unoccupied space | Drag from the initial click to set a world heading and thrust power |
| Ctrl + primary mouse drag | Rotate camera orientation; add Shift to snap at 45° increments |
| R / T / Y | Toggle orientation lock / select next / previous orientation target |
| F | Request one server-authoritative projectile shot |
| `[` | Increase simulation time by 1x per press |
| `]` | Decrease simulation time by 1x per press, down to 0x (paused) |

The displacement direction selects the heading and its length selects power,
reaching the requested 5 N cap at 200 pixels. A four-pixel dead zone prevents
small pointer jitter from commanding thrust. The initial camera orientation
rotates the screen gesture into a world heading and remains fixed for that drag;
camera position, tracking, zoom and later camera rotation cannot move the target.
The arrow shows the requested heading and power in the current view. Both mouse
buttons use the same gesture calculation. Releasing the owning button clears
the intention without resetting linear or angular momentum.

The client sends only bounded power and heading data. The server applies a
moment-of-inertia-aware PD controller and allocates its requested torque and
forward thrust across the ship's mounted thrusters. The starter pair can turn
only while producing forward thrust. When a turn requires differential output,
the allocator may lower actual thrust below the requested power, but it never
exceeds the requested thrust budget. Throttle in snapshots and exhaust markers
comes from the server's actual allocation.

See [Flight controls](docs/FLIGHT_CONTROLS.md) for controller gains, starter
thruster limits and the measured response checks.

Press **F** once to request a server-configured projectile shot. The starter
round has a 0.05 kg mass, 0.03 m radius and 300 m/s muzzle speed, uses the
existing collision/material-failure pipeline and appears in world snapshots.
The starter launcher limits active rounds to 64. See
[navigation and initial combat](docs/NAVIGATION_AND_COMBAT.md) for the navigation
axes, prediction assumptions, test environment, weapon limits and benchmark.

`UIRegistry` chooses a target at the press location. Eligible screen hits take
priority over world hits, then the viewport fallback. The most recently
registered target wins within the same space. Each button keeps its target until
release, even when dragged across another component. The same component can
provide both screen and world hit areas. Passive rendering components have no
hit areas. Wheel input selects a target that accepts it at the current pointer,
with unclaimed rotation going to the camera. Keyboard controls run independently.
Unregistering the thrust component ends its current drags and keeps held buttons
from starting another interaction until a new press.
Gravity and contact response continue acting when thrust is released; a supported
ship rests on the surface, while an airborne ship continues its flight.
Simulation starts at 1x time. Holding either bracket does not repeat changes at
the engine's update rate; simultaneous new presses cancel. `collectTimeAcceleration`
receives the same keyboard state as ship controls, and custom controls default
to 1x through `SpaceShipControls`. The server multiplies its physics duration by
the lowest connected player's requested factor. At 0x it continues receiving input but skips force
preparation and integration, preserving position, velocity and rotational state.
Camera controls and input still use real time, so panning, zooming and resuming
work while paused. The HUD shows requested and authoritative multipliers. Larger factors
increase the duration of each fixed-count physics substep; adaptive substeps and
collision-safe warp modes are not implemented.
The client paints the orange hull at the authoritative heading and keeps a
minimum-size marker at orbital zoom. Exhaust markers show the latest
authoritative engine throttle. The same local geometry types support rendering
and collision, with independent assignments for visuals and colliders.
Force offsets produce torque via `offset.x * force.y - offset.y * force.x`.

The bottom-right physics HUD draws a world-axis force vector and SI values for
force, thrust, acceleration, velocity, position and angular velocity. The arrow
shows total prepared force (including gravity and compliant contact) before contact impulses. Its legend
starts at 50 pixels per 0.5 N and expands the displayed range when necessary.
Acceleration is likewise the stored force/mass result before contact impulses;
it is not a measurement of the contact-corrected velocity difference. Velocity
and position are in world axes. The shared physics snapshot retains the last prepared force because
integration clears the live accumulator. It replaces the periodic console
diagnostics and never advances simulation. Engine's pixel-space overlay pass
keeps its location and size independent of camera movement, zoom and partial
repaints; it scales down when the window is too small for the panel.

The HUD also shows position, velocity and acceleration relative to the selected
reference, alongside the original universe-coordinate readings. Its force and
thrust are actual world-axis forces on the observed body; they do not include
fictitious forces for an accelerating frame. Angular state stays universe-aligned.
The signed collider-surface separation refers to the selected body too. The
velocity label names that body's kind and persistent world-local ID. The default automatic
reference scans all star systems using captured positions
and collider radii, falling back to geometric radius when a body's collider is
disabled; it follows the nearest surface rather than the nearest center.
Relative velocity is `observedVelocity - referenceVelocity` in world axes and excludes
surface motion from rotation. Separation is center distance minus both collider
radii: positive means a gap, zero means contact, and negative means overlap.
Near-zero numerical residuals remain visible. Universe-relative inspection shows
absolute position/velocity/acceleration and no surface separation. Separation
also shows `N/A` if either collider is disabled or the reference is the observed body. These are
read-only diagnostics and do not affect targeting, gravity or contact resolution.

## Reference frames and entity inspection

The left inspection panel controls what the physics HUD, orbit overlay, and collision overlay show.
It starts with the player and the nearest other celestial surface as the
reference. With no celestial reference, such as in Empty Space, it uses the
stationary universe frame. Camera tracking and player controls are independent
of inspection.

`EntityInspection` still supports selecting any registered physical body and
choosing a reference body, the universe, or automatic selection in code. A missing
observed body falls back to the player when present, otherwise the first remaining
body. A missing explicit reference falls back to automatic selection.

### Optional force, acceleration, and collision diagnostics

Click **Show diagnostics** to expand the readout. Scroll with the wheel or
drag the scrollbar, and use **Copy readout** to copy the full text. The refresh
rate defaults to 10 Hz. The minus and plus controls adjust it by tenths, and the
wheel over the rate adjusts by one Hz per notch. The range is 0.1 to 60 Hz,
independently of simulation time.

Each registered gravitational source shows its force and acceleration on the
observed body, its force and acceleration on the reference, and the difference
`a_observed - a_reference`, with components and magnitudes in scientific notation.
Universe reference acceleration is zero. The reference's gravity and the
observed body's backreaction form the central pair; other sources are external
perturbations. Separate summaries show external gravity, noncentral acceleration
including applied forces, and the recorded total acceleration before rigid impulses.

Signed projections use outward radial, counterclockwise tangential, and
relative-velocity directions. Positive velocity-aligned acceleration increases
relative speed. Central gravity normally changes kinetic energy during an
elliptical orbit even when two-body orbital energy is conserved; use the
**noncentral** rows to investigate changes in predicted orbital elements.
Undefined directions display `N/A`, including radial/tangent axes for Universe,
self-reference and coincident positions, and velocity alignment at zero speed.

Gravity rows are explicitly **reconstructed**, not historical source measurements.
`ForceSampleSnapshot` retains matching mass, position, velocity, total force and
actual propulsion once, just before the final substep integrates velocities.
Diagnostics reconstruct that frozen preparation phase so subtracting gravity
from the recorded total does not manufacture a timing residual. The ordinary
HUD/orbit snapshot still uses the completed outer update. The detailed panel
shows its own update stamp and sample/publication times; it can be older than
the HUD between refreshes. While paused, a changed control command is not
relabeled as previously applied propulsion.

Other prepared force is an **inferred aggregate residual**, potentially including
roundoff. The total is the prepared external force before impact impulses. The active
rigid response adds no contact force or position correction. Before the first force sample,
gravity is reconstructed from the current publication and recorded totals/residuals
remain unavailable. All calculations use published immutable data.

The collision section still displays legacy material and geometry fields. The active
impact path does not yet publish contact impulses, compression cuts, or material failure
through those diagnostics. See the [collision model status](docs/CONTACT_MODEL.md).

The on-demand work is O(N) for two selected bodies, with at most 2(N−1) pair checks
per refresh, sharing `GravitySolver.calculateForce` and its zero-mass/coincident
rules. Gravity source records are reconstructed on demand. Two additional immutable vectors and matching scalar inputs are captured
per body at the existing once-per-outer-update force sampling boundary, even when
the detailed panel is hidden. Both the numerical result and formatted text are
cached. See [diagnostic architecture, limitations and measured costs](docs/FORCE_DIAGNOSTICS.md).

`ReferenceFrame` represents a translating and rotating coordinate system. A
physical body's stored position, velocity, acceleration, heading, angular
velocity and angular acceleration are expressed relative to its assigned parent
frame. The stationary universe frame is the root. Frames can be nested without
making a planet, moon or spacecraft a separate physics environment:

```java
ReferenceFrame moonFrame = new ReferenceFrame(moon.physicalBody);
Vec2 position = moonFrame.getPos(ship.physicalBody);
Vec2 velocity = moonFrame.getVel(ship.physicalBody);
Vec2 acceleration = moonFrame.getAccel(ship.physicalBody);
Vec2 local = moonFrame.toLocal(worldPosition);
Vec2 world = moonFrame.toWorld(local);
ReferenceFrame universeFrame = ReferenceFrame.universe();
```

The API supports position, direction, velocity, acceleration, orientation and
angular-rate conversions between parent, universe and arbitrary frames. Velocity
and acceleration conversions include frame rotation, Coriolis, centrifugal and
angular-acceleration terms. Transformations use the nearest common ancestor to
retain local precision at large universe coordinates. Ancestor paths are cached
and invalidated when a parent changes; pose values stay live because simulation
state changes each step. Reassignment preserves inertial state, rejects cycles
and requires frames to share a GameState identity allocator. Physics interactions
still resolve in inertial universe coordinates. `getAccel` exposes the last
force-based acceleration, not contact-corrected measured acceleration.

`ReferenceFrame.capture()` freezes a live pose into an immutable
`ReferenceFrame.State`; `capture(PhysicsSnapshot)` works from a published body
snapshot. Inspection uses rotating-frame velocity so a landed ship reports its
velocity relative to the surface. Orbital elements instead use inertial relative
velocity expressed in the primary's current axes; subtracting the planet's spin
would produce a wrong orbit. Published entity positions and orientations remain
in inertial coordinates, so remote clients need no replicated physical hierarchy.

Camera position and orientation locks are independent. You can follow a ship
while locking the view axes to a planet, or follow a body without inheriting its
rotation. Space toggles positional tracking, A/D change its target, R toggles the
orientation lock to the position target, and Y/T change the orientation target.
Arrow panning uses the camera transform. Flight gestures capture camera
orientation at press time; their screen-space displacement stays independent of
camera position and zoom. All camera state stays client-side.

Planets, moons and stars rotate through the normal angular integration and
collision torque path. Their local surface velocity participates in contact and
randomized player placement. Celestial surface detail is generated client-side
from a persistent appearance seed. It uses deterministic local-coordinate marks
at zoom-adaptive scales and clips work to the visible disk; it does not transmit
or allocate a full-resolution planetary texture and has no physical terrain.

The debug grid is permanently aligned with the world X/Y axes and anchored at
`(0, 0)`. It follows no entity or camera target: panning, zooming, and changing
targets reveal other parts of the same stationary grid. Minor spacing is a power
of ten in world meters, chosen each paint to keep lines roughly 30-300 pixels
apart. Every tenth line, including both world axes and negative multiples, is
slightly brighter. Spacing can change by a factor of ten at a zoom threshold.

`Frame` draws celestial and other background visuals first, then the translucent
grid and predicted orbit, then the oriented ship visuals. This keeps the grid visible over
solid-colored planets and the ship visible over the grid. `WorldGrid` uses only
the visible graphics clip and double-precision world indices and camera-relative
coordinates. Line counts depend on viewport size and zoom, never distance from
world zero. The grid creates no physical bodies or registry entries and changes
no simulation state. Its line width stays at one screen pixel while zooming.

Toggle and target selection act once per press. The initial scale remains
`new WorldScale(4e-6)`, configured in Main. Zoom replaces the Camera's scale object;
the engine reads that current immutable value for drawing and inverse mouse
conversion. Zoom is bounded between 1e-12 and 1000 pixels per world unit. The
engine retains double coordinates throughout body position views, camera following,
and viewport tracking. `Frame` receives the engine's double camera origin and
subtracts it before drawing circles and ship markers. Scaling and geometry use
doubles through Java2D rendering. Existing float Engine accessors remain available,
while SpaceFlight uses double accessors for rendering and mouse world targeting.

`BodyRenderer` uses Engine's reusable `CircleRenderer` for filled celestial bodies.
Visual radii are retained as doubles independently of the legacy float bounds.
The renderer skips offscreen circles, fills a viewport wholly inside a circle,
uses bounded ellipse curves for small circles, and tessellates only visible arcs
of the true mathematical circle at close zoom. Geometry stays within 0.25 device
pixels of the circle; a tighter internal budget keeps strategy transitions below
that limit. This prevents the former growing surface gap caused by Java2D's
approximation of a complete, enormously magnified ellipse. It does not change
colliders, physical positions, camera following, or simulation behavior. Java2D
still handles normal clipping, paint, and rasterization, so pixel coverage remains
subject to its current antialiasing policy.

Each simulation step follows this order:

1. `ClientLoop` calls `OrbitControls` for O and `GridControls` for W, routes the
   mouse through `UIRegistry`, runs component updates, and calls `CameraControls` with the unmodified
   step duration and any remaining wheel rotation. `PlayerControls` converts its
   captured screen displacement into normalized thrust power and a world heading
   in a `SpaceShipIntent`.
2. `ServerLoop` applies time acceleration and passes the duration and configured
   subdivision to `GameSimulation`. The local server defaults to 10 substeps;
   this is configurable through the `ServerLoop` constructor.
   Within each physics interval, registered spacecraft reapply explicit intents and
   `Universe.updateForces` delegates through each star system for force preparation.
3. `GravitySolver.updateForces` adds pairwise gravity over the shared physics
   registry. The optional final-substep observer reads the prepared external loads.
4. `RigidCollisionAdvancer.advance` integrates through swept closing impacts,
   applies normal impulses, recalculates trajectories, and consumes the prepared
   loads once after the full interval.
5. After each completed interval, `GameState` advances authoritative simulation
   time. At its publication cadence, `ServerLoop` publishes immutable observations
   through `SnapshotGenerator`. Entity snapshots and orbital calculations run
   at publication boundaries, outside the intermediate substeps.

## Shared observations and orbital prediction

`ClientLoop.getLatestSnapshot()` exposes the latest complete publication.
`getEntitySnapshots()` supplies that publication to the inspection UI. Each
publication follows the configured snapshot cadence while a client is connected.
Paused steps still publish input and time context at that cadence.
All entities and celestial reference states in a publication share its update
number, elapsed simulation seconds, environment and time multiplier.

Snapshots compose immutable `SnapshotComponent` values keyed by type. Physical
state lives in `PhysicsSnapshot`, thrust in `ShipSnapshot`, celestial metadata in
`CelestialSnapshot`, selected-frame observations in `InspectionSnapshot`, and
matching force-preparation inputs in `ForceSampleSnapshot`. The independently
cached `ForceBreakdownSnapshot` carries its own context rather than being attached
as stale data to a newer `EntitySnapshot`. Future
fluid, fuel, temperature or construction observations can implement that same
component contract; implementations must contain immutable values or defensive
copies. `SnapshotVector` is an immutable double pair, unlike mutable simulation
`Vec2`. Component maps and orbit lists are copied. Celestial references contain
stable persistent identity and frozen physical state, never a live entity,
collider or registry. IDs are observation identities, not persistence IDs.

Physics observations include both masses, position, velocity, force acceleration,
prepared force, inertial momentum, wrapped heading in radians, angular velocity,
angular acceleration, prepared torque, angular momentum and moment of inertia.
Force/torque and force acceleration describe the final substep before contact
impulses; final velocity and position include collision response. They are not
contact-force estimates. Publication never clears accumulators or changes bodies.

An entity has an `OrbitSnapshot` for each other registered celestial body, sorted
by distance to its surface. `EntityInspection` selects an observed snapshot and
reference from one immutable publication. It caches a composed snapshot until
that publication or selection changes, including while paused. Existing celestial
predictions are reused; choosing a non-celestial reference derives just that pair.
`EntitySnapshot.inspectedOrbit()` returns the selected pair, preserving
`nearestOrbit()` for automatic selection. `PhysicsSnapshot` remains in universe
coordinates; `InspectionSnapshot` carries relative position, velocity, acceleration,
surface gap and the chosen orbit. Both `PhysicsHud` and `OrbitOverlay` read the
same immutable observation captured by `InspectionObservation` when the shared
`UIRegistry` prepares a frame.

Universe inspection has no central mass, so no two-body orbit is invented.
Self-reference gives zero relative position, velocity and acceleration, with no
surface gap or orbit. Distinct coincident bodies retain their relative readings
and report a degenerate prediction. Repulsive configurations report unsupported
elements; zero attraction permits only an inertial straight-line prediction.
These cases never substitute an automatic celestial orbit for the selected frame.

`OrbitalCalculator` accepts immutable relative position/velocity, relative
gravitational parameter and combined clearance radius, or frozen physical state
and a `BodyReference`. The latter uses the shared frozen `ReferenceFrame` math.
It uses
`mu = G * g1 * g2 * (1 / m1 + 1 / m2)`, evaluated without forming the large
mass product. This matches relative acceleration under the existing pair forces.
For ordinary masses it reduces to `G * (m1 + m2)`. Inertial masses determine
momentum and reduced mass; `OrbitSnapshot.orbitalEnergy` is total pair energy in
joules (reduced inertial mass times specific energy). Elements also expose
specific energy in J/kg, eccentricity vector/magnitude, signed specific angular
momentum, semi-latus rectum, semi-major axis, and focus-centered apsis radii.
Altitude and surface intersection subtract the sum of both collider radii;
geometric celestial radius is the fallback if its collider is disabled. The
separate contact-gap diagnostic is unavailable when either collider is absent.

Circular and elliptical conics are bound; parabolic and hyperbolic conics escape.
Radial trajectories have their own type and finite turning point when bound.
Future surface intersections take precedence over bound/escape classification.
An outbound escape whose periapsis lies in its past is not labeled a future
impact solely because of that past crossing. Zero attraction produces an inertial
straight-line prediction with a future closest-approach check. Repulsive negative
`mu` is explicitly unsupported. Coincident centers, invalid inputs or derived
values outside double range produce unavailable elements. Optional values are
absent instead of exposing infinite axes/apoapsides. Nearly parabolic energy is
treated as zero within 64 ulps of the dimensionless energy scale; circular and
radial direction tolerances are 1e-10 eccentricity and 1e-12 relative transverse
speed. Eccentricity vectors retain small values for geometry; near-circular
classification does not replace the conic with a less accurate circle.

The HUD adds periapsis/apoapsis altitude, eccentricity and trajectory classification.
O toggles the predicted trajectory and apsis markers/altitudes. Green means bound,
blue means escape/inertial, and red means a predicted future surface intersection.
The overlay labels its curve as a ballistic two-body prediction that ignores thrust
and contact support, and shows the current signed collider gap when available. A
near-surface label warns that a supported body's actual path can differ from that
instantaneous conic. The inspection navigation readout separately shows universe
inertial velocity, target-relative inertial velocity, and velocity relative to the
target's rotating surface. Deterministic surface marks rotate with each planet to
make that distinction visible in gameplay.
Markers and labels use camera-relative world coordinates. Label size compensates
for zoom to stay readable, and glyphs stay upright in the Y-up world.
The registry draws the grid and orbital path above celestial bodies and below
ship markers. Apsides and labels appear above the ship in the world annotation
pass, with the HUD drawn last in screen pixels.
Circular orbits omit non-unique apsis markers; unavailable quantities show N/A.
Closed bound paths show the full instantaneous conic, including any interior
surface crossing. Escapes show only the future branch; a periapsis marker may
therefore describe an earlier point on the underlying conic.

`OrbitGeometry` intersects the exact focus-form conic with the visible rectangle
before tessellation. Exact rational quadratic control triangles bound each
chord's error. Subdivision targets at most 0.25 device pixels (0.125 internal
budget), using the graphics transform including HiDPI scaling. Only visible
arcs are subdivided; all Java2D line endpoints remain viewport-clipped doubles.
Camera subtraction precedes scaling, and fused operations limit cancellation.
No full oversized ellipse or arbitrary finite escape-orbit radius is drawn.
Work is capped at 4096 segments, 16384 subdivision evaluations and depth 48 per
paint. Unsafe chords are omitted when the work budget is exhausted. A small
notice appears when the geometry/precision budget limits detail. Beyond scales
where world-state double ulps already exceed a fraction of a screen pixel,
rendering cannot recover discarded position precision.

Snapshots cost O(registered bodies * celestial references) per outer update and
allocate immutable records; no per-substep orbital work is added. Geometry cost
depends on visible curvature and pixel resolution, with finite bounds even for
escapes. Predictions are instantaneous two-body observations with a frozen
reference position, not integrations of the multi-body system. They ignore other
bodies, thrust, contact and future reference motion, and never feed physics.
Inspection adds O(registered bodies) lookup work per publication,
one small relative-state composition, and at most one additional two-body
calculation for a non-celestial reference. Repeated paints reuse that composition
and its orbital data. Published entity lists are immutable and reused between
updates instead of allocating a list for every reader.

The convenience `PhysicsRegistry.update` still performs both integration phases
without collision resolution for callers that only need free-body integration.

`PlayerControls` is the named keyboard/mouse implementation of `SpaceShipControls`.
It converts captured screen displacement to normalized power and a world-space
heading target without consulting spacecraft position or heading. `SpaceShipIntent`
contains the requested heading and its angular reference rate. `FlightController`
uses the shortest wrapped heading error and angular velocity relative to that
reference to request torque. `ThrusterAllocator` maps the requested force and
torque into individually bounded mounted thrusters; `Thruster` alone applies
the resulting forces to the physical body. Controller gains are configurable
through `FlightController.Configuration`; the starter values are 9 s⁻² and
6 s⁻¹. The current protocol is version 3 because projectile requests were added.
Ship and universe code do not accept raw device input, and rendering does not advance
simulation. No lambdas or anonymous callbacks are used.

Construction, editable body presets, physical state storage, registration, force
accumulation, hierarchy delegation, translational and rotational integration,
geometry-derived center of mass and inertia, rotation-aware contact response,
and mounted, PD-allocated thrusters are wired. SpaceFlight publishes
generic shape and thruster snapshots so clients render the authoritative hull
without constructing simulation entities. Compound shapes currently use one
enclosing box as their collision proxy, and contact uses a representative point
rather than a full manifold. Permanent deformation, fracture, fragmentation,
and complete universe generation remain future work. `UniverseGenerator` seeds
the selected setup through the bound factory and sets initial body states;
ongoing force preparation belongs to the world's existing update path. The
player's physical body receives and exerts gravity through the shared solver,
alongside its control and thruster forces. See
[TODO.md](C:/Users/antho/Desktop/devenv/Angellight/SpaceFlight/TODO.md).

`src/test/java` contains focused JUnit Jupiter tests for system ownership,
registration, translational integration, force clearing, timestep validation,
camera modes and controls, zoom limits, and actual headless rendering/mouse
conversion after camera changes. Orbital tests check live barycentric state,
nested velocity changes, drift removal, and unchanged simulation registration.
Mass-contract tests cover independent signed gravitational masses, zero-mass
interaction skipping, equal/opposite forces, inertial integration and barycenters,
and rejection of unsupported circular-orbit inputs.
Gravity tests also cover ship/celestial interactions, live registry membership,
cross-system forces, coincident positions, and gravity throughout simulation substeps.
Collision tests cover circle detection, live radii, optional proxies, inertial
momentum conservation, depenetration without added velocity, zero-bounce impact,
static thresholds, kinetic sliding, moving and accelerating surfaces, long-term
gravity support, and liftoff. Starter-system tests also check exact surface
placement, relative spawn velocity, resting through orbital motion, and sliding
and liftoff under the existing thrust limit.
Control tests cover zoom-independent screen gestures, event-time click anchors,
centered and rotating off-center forces, coasting in isolation, independent
intent snapshots, force application throughout the substeps at normal time,
button priority, release behavior, and the ship's visible marker at the starter zoom.
Environment tests verify all four initial states, combat targets, single-planet support/friction
and liftoff, planet motion after contact ends, and linear/angular momentum after
release in empty space. HUD tests check a fixed overlay through camera changes
without mutating physical state.
Snapshot/orbit tests cover defensive composition and frozen historical references,
shared publication stamps, pause/empty-space updates, inertial/gravitational mass
contracts, known conics, circular/near-circular and radial cases, future impacts,
escape branches, singular inputs, large-coordinate relative state, error-bounded
visible geometry at multiple zooms/angles, apsis labels, one observation per paint,
and the O toggle. Reference-frame and inspection tests cover moving origins,
universe-aligned axes, defensive results, large-coordinate conversions, relative
velocity/acceleration, every solar-body pair, universe/self cases, added/removed
body choices, publication consistency, preserved camera/control/physics results,
and custom selector rendering. The physical algorithms remain independent of those tests.
Rendering tests compare the same scene near the origin and at 1e12 meters through
camera pan, zoom, and target changes, including double-precision mouse conversion.
Surface-rendering regressions also check extreme zoom at multiple surface angles,
astronomical coordinates, and non-float radii through the real Frame/WorldView path.
Grid tests cover decimal spacing, positive and negative major lines, stationary
world anchoring, distant clipped views, overlay order, zoom/target changes, and
one toggle per held W press with unchanged simulation input. The desktop smoke
test also checks the grid toggle through Engine's actual keyboard listeners.
Tests run headlessly by default. To run the real-window input and cleanup smoke
test, use `./gradlew.bat test --tests com.angellight.spacegame.camera.CameraDesktopTest -Pheadless=false`.
The launcher smoke test verifies that both the custom inspection panel and the HUD paint in the Engine's view.
Run it with
`./gradlew.bat test --tests com.angellight.spacegame.inspection.InspectionDesktopTest -Pheadless=false`.

```powershell
.\build.ps1
.\test.ps1
.\run.ps1
```

The equivalent Gradle commands are `gradlew.bat assemble installDist`,
`gradlew.bat build`, and `gradlew.bat run`. PowerShell scripts also accept
`-Offline`, `-Clean`, and `-GradleArguments` where appropriate.

The Gradle install and ZIP outputs are under `build/`. For a recipient-ready
client archive, run `package-client.ps1`; it writes `dist/SpaceFlight-Client.zip`.
The `lib` directory contains the game and its binary runtime dependencies as
separate JARs. Sources, Javadocs, Gradle, and test libraries are not runtime dependencies.

Build the standalone engine explicitly, then run `update-engine.ps1` here to
select that build. It imports existing binary, source, and optional Javadoc
archives; it never builds the engine. To import archives from another location:

```powershell
.\update-engine.ps1 -BinaryJar C:\EngineRelease\angellight-engine.jar `
    -SourcesJar C:\EngineRelease\angellight-engine-sources.jar `
    -JavadocJar C:\EngineRelease\angellight-engine-javadoc.jar
```

`engineVersion` in `gradle.properties` selects the exact local dependency.
`implementation` in `build.gradle` puts only the binary on the compile and runtime
classpaths. The `-sources` and `-javadoc` classifiers are IDE companions.
`update-engine.ps1` removes superseded engine versions after the new pin and
artifacts have been verified.
