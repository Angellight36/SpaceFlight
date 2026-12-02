# SpaceFlight

Open this directory in VS Code. Install the recommended Java and Gradle extensions,
then wait for Java project import to finish. Gradle declares the source layout and
attaches the selected engine's sources and Javadocs from `lib/repository`.

Classes are grouped under `com.angellight.spacegame` by responsibility:

| Package | Contents |
| --- | --- |
| Root | `GameState`, `GameSimulation`, `GameInitializer`, `GameLoop`, and `Main`: authoritative ownership, physics, startup and client adaptation |
| `math` | `Angle2D`, `Vec2`, and `VectorMath` |
| `physics` | Physical state, integration, circle colliders, collision/gravity solvers, mass contracts, orbital aggregates, and translating reference frames |
| `world` | Universe hierarchy, celestial bodies, body factories, and world initialization |
| `ship` | Spacecraft state, player controls, and ship intent |
| `camera` | Camera state and camera controls |
| `inspection` | Independent observed/reference selection and native dropdowns embedded in the game view |
| `snapshot` | Immutable component observations, update stamps, frozen celestial references, and snapshot generation |
| `orbit` | Pure instantaneous two-body orbital calculations and trajectory classification |
| `render` | Frame supply, visual components, HUD, grid, adaptive orbit overlay, input wrappers, and the renderable registry |

Tests mirror these packages. The entry point remains
`com.angellight.spacegame.Main`, so existing launch scripts keep the same target.
Related world and factory classes stay together to preserve package-private
lifecycle boundaries.

`Main` asks `GameInitializer` for a new `GameState`, then creates a separate
`RenderableRegistry`, controls and a `GameLoop` client adapter. State owns the
universe, shared physical registry, spacecraft/player associations and simulation
clock. The initializer generates the selected contents and places the starter
ship on the planet's surface when present. The initial
center-to-center separation is the sum of both collision radii, and the ship
copies the planet's velocity so it starts with zero relative motion.
`Main` then creates the presentation `Camera`, wraps the game loop in
`CameraControls`, and supplies `Frame`. A rendering-only `GridControls` wrapper
handles the world-grid toggle before forwarding the unchanged input and duration.
`OrbitControls` similarly handles the rendering-only prediction toggle.
`Main` composes the Engine's existing `WorldView`/`SwingWorldHost` APIs directly
so `InspectionView` can add native Swing dropdowns to the view. Playback retains
the same EDT input, cleanup and default 240-update host used by `Engine.start()`;
Engine and game remain independently built, and no Engine API changes are needed.
`SpaceShip.spawn` registers the ship's
physical body. `GameState` retains authoritative spacecraft membership;
`WorldPresentation` binds existing entity views to the client render registry and
marks the local ship as the initial camera target. The same physical components
are shared throughout. See [state and simulation ownership](docs/STATE_AND_SIMULATION.md)
for headless use and attaching an existing state without generation.

## Startup environment

Select the environment at launch; no initialization code needs editing. Solar
System remains the default, including its existing masses, positions, orbital
initialization, surface spawn and initial zoom.

| Argument | Contents | Initial view scale |
| --- | --- | --- |
| `--environment=solar-system` | Existing star, planet and moon | 4e-6 px/m |
| `--environment=single-planet` | One 1e21 kg, 500000 m radius planet at rest at the origin; ship on its surface | 64 px/m |
| `--environment=empty-space` | Only the ship, at the origin with zero linear and angular velocity | 64 px/m |

```powershell
.\run.ps1
.\run.ps1 -GameArguments '--environment=single-planet'
.\run.ps1 -GameArguments '--environment=empty-space'
# Or: .\gradlew.bat run --args="--environment=empty-space"
```

`SimulationEnvironment` contains the startup selection and initial viewing scale.
`GameInitializer` creates startup state in every mode. `GameLoop`'s compatibility
constructors delegate to it: three arguments select Solar System and a fourth
environment argument selects a test setup. Constructors accepting a `GameState`
never regenerate or reposition its entities. `UniverseGenerator` reuses the same starter planet preset.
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

`CollisionSolver` processes circle contacts across that same physical registry,
independently of entity types or star-system ownership. Bare `PhysicalBody`
instances have no collider and do not collide until one is attached. Celestial
bodies receive a circle matching their geometric radius unless their supplied
physical component already has a collider. The prototype ship uses a 0.5 m
collision radius; its square visual and minimum pixel marker are unchanged.

Collision configuration remains independent of mass and rendering:

```java
physicalBody.setCollider(new CircleCollider(2.5, 0.8, 0.5));
physicalBody.getCollider().setRadius(3);
physicalBody.getCollider().setFriction(0.7, 0.4);
physicalBody.setCollider(null); // Disable contact response while retaining gravity and integration.
```

Radii must be positive and finite. The dimensionless friction coefficients must
be finite with `0 <= kinetic <= static`; values greater than one are allowed.
Defaults are 0.6 static and 0.4 kinetic. Each coefficient is combined between
surfaces using a geometric mean, following the material mixing used by
[Box2D](https://box2d.org/documentation/md_simulation.html).

Contacts use relative velocity and inertial mass exclusively. Equal and opposite
normal impulses remove closing speed with fixed zero restitution. Overlaps are
corrected separately in inverse-mass proportions, preserving the inertial center
of mass without adding separating velocity. A small distance tolerance accounts
for double rounding at large world coordinates. The solver makes up to eight
passes for interacting contacts and stops early once nothing changes.

The normal contact impulse supplies the friction limit. Static friction cancels
the requested tangential relative motion when its required impulse is within
`staticFriction * normalImpulse`. Otherwise kinetic friction applies an opposing
impulse bounded by `kineticFriction * normalImpulse`, capped so it cannot reverse
sliding. Both impulses act equally and oppositely. Separating contacts receive
no attractive or friction impulse. Friction observes the other body's movement,
so a resting ship rides the translating and accelerating planet.

Contact solving occurs before position movement to prevent static-friction drift,
then again afterward for new overlaps. Without input the ship remains on the
surface while the planet orbits. Outward thrust must exceed the current effective
weight to lift off; tangential thrust must exceed static friction to slide.
The configured maximum thrust is sufficient for both on the starter planet.
Thrust uses screen displacement from the click anchor, so its strength is
independent of world scale and camera movement.

This is translation-only, discrete circle contact. Rotational response, contact
torque, detailed terrain, and swept collision detection are deferred. A fast
enough body can pass completely through another between substeps. Acceleration
snapshots still report the last external-force/mass result before contact
impulses; a supported ship can have downward force acceleration and zero
relative velocity at the same time.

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
CelestialBody star = BodyFactory.star().build();
CelestialBody heavierStar = BodyFactory.star().adjustMass(50).radius(12).build();
CelestialBody planet = BodyFactory.planet().mass(20).build();
CelestialBody movingPlanet = BodyFactory.planet()
        .position(1000, 2000)
        .velocity(0, 5)
        .build();
```

`mass` replaces the configured value; `adjustMass` adds a signed amount. Each
preset call creates a fresh factory, and each `build` creates a new body that
retains its own kind and radius, plus an independent physical component holding
mass, position, and velocity. Position and velocity default to zero. Later factory
edits do not change earlier bodies. Builds require finite, positive mass and radius and do not register or
attach bodies to a system.

For construction tied to a system, select the same presets through a bound factory:

```java
StarSystem starSystem = new StarSystem(physicsRegistry, renderables);
var bodies = BodyFactory.forSystem(starSystem);
bodies.star().spawn();
CelestialBody planet = bodies.planet()
        .mass(20)
        .position(1000, 2000)
        .velocity(0, 5)
        .spawn();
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

`GameLoop` implements `SimulationLoop`. `CameraControls` processes presentation
input and forwards the original step duration, keyboard, mouse snapshot, and run
condition to that loop. Camera movement uses the engine's original duration,
independently of the physics substeps and selected simulation-time multiplier. `Frame`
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

Controls while the window is focused:

| Input | Action |
| --- | --- |
| Mouse wheel up/down | Zoom in/out around the viewport center, multiplying scale by 1.2 per notch; fractional rotation is supported |
| Arrow keys | Pan at 400 screen pixels per second and enter free mode; diagonal speed is normalized |
| Space | Toggle free mode / tracking the last selected visual |
| W | Toggle the stationary world debug grid, once per press; enabled at startup |
| O | Toggle the two-body predicted orbit and apsis labels, once per press; enabled at startup |
| A / D | Follow the previous / next registered visual, wrapping through the registry |
| Left mouse drag | Apply screen-displacement thrust through the ship's center of mass |
| Right mouse drag | Apply the identical thrust at the ship-local point selected by the initial world click |
| `[` | Increase simulation time by 1x per press |
| `]` | Decrease simulation time by 1x per press, down to 0x (paused) |

Thrust increases linearly with screen displacement from the original click,
reaching the configured maximum (currently 5 N) at the configured default distance
(currently 200 pixels). `PlayerControls.MAX_THRUST_NEWTONS` and
`DEFAULT_THRUST_DISTANCE_PIXELS` hold these settings; a constructor argument can
override the distance with `new PlayerControls(distancePixels)`.
Dragging right applies +X force; dragging upward applies +Y force, regardless of
heading, zoom, tracking or panning. Right-click selection is transformed into a
ship-local offset once, then rotated back into world axes during every physics
substep. The attachment therefore moves with the ship while force direction
continues to follow the screen gesture. The selected point is not restricted to
the starter square's outline. There is no fuel consumption or temporary thrust multiplier.
Each button retains its own anchor; secondary takes priority while both are held.
Release, leaving the view, or losing focus cancels thrust without resetting
velocity or angular velocity. Event-time press anchors preserve quick drags and
re-clicks between simulation snapshots; manually supplied snapshots without press
metadata use their first held sample as the anchor.
Gravity and contact response continue acting when thrust is released; a supported
ship rests on the surface, while an airborne ship continues its flight.
Simulation starts at 1x time. Holding either bracket does not repeat changes at
the engine's update rate; simultaneous new presses cancel. `collectTimeAcceleration`
receives the same keyboard state as ship controls, and custom controls default
to 1x through `SpaceShipControls`. GameLoop multiplies its physics duration by the
selected nonnegative factor. At 0x it continues collecting input but skips force
preparation and integration, preserving position, velocity and rotational state.
Camera controls and input still use real time, so panning, zooming and resuming
work while paused. The HUD title shows the current multiplier. Larger factors
increase the duration of each fixed-count physics substep; adaptive substeps and
collision-safe warp modes are not implemented.
The orange starter square has a minimum displayed size of eight pixels so the
ship remains visible at orbital zoom; its physical geometry is unchanged.
A white heading line runs from its center to `center + r * (cos(theta), sin(theta))`,
using half the displayed square's width for `r`. It observes the body's stable
`Angle2D` instance, so both `setHeading(...)` and `getHeadingRef()` edits appear
on the next paint. Force offsets produce torque via `offset.x * force.y - offset.y * force.x`.
Rotational integration uses moment of inertia, angular velocity and angular
acceleration. The square remains axis-aligned; its heading line displays rotation.

The bottom-right physics HUD draws a world-axis force vector and SI values for
force, thrust, acceleration, velocity, position and angular velocity. The arrow
shows total prepared force (including gravity) before contact impulses. Its legend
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
velocity label names that body's kind and session-local ID. The default automatic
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

The two dropdowns at the top left independently choose the **Observed body** and
**Reference body**. Both list every registered physical body using a session-local
kind/ID label, including bare bodies and ships. Reference choices also include
**Universe** and **Automatic nearest celestial**. Startup observes the player
with automatic reference selection. Automatic means the nearest other celestial
surface to the observed body, which can change as bodies move. Explicit choices
stay fixed when the observed entity changes. The selectors are independent of
camera tracking and the controlled ship; use the existing camera controls to
follow a different visual when desired.

These are native Swing combo boxes, supporting normal popup scrolling and
keyboard navigation. Panel clicks and wheel events are consumed by the UI;
they do not start thrust or change camera zoom. Closing a popup returns keyboard
focus to the world. The body list updates when registration changes without
rebuilding menus on ordinary physics updates. A missing observed body falls back
to the original player when present, otherwise the first remaining body. A missing
explicit reference falls back to automatic selection. With no celestial reference,
automatic resolves to the stationary universe, including in Empty Space.

### Optional force and acceleration breakdown

Click **Show force breakdown** below the existing selectors. It expands a
scrollable, copyable diagnostic readout without changing the controlled ship,
camera, grid, physics or orbital overlay. **Diagnostic refresh Hz** defaults to
10 and can be set independently from simulation time acceleration (0.1–60 Hz).
Hide the panel to disable reconstruction. Closing it returns keyboard focus to
the world; clicking/selecting text does not apply thrust and scrolling does not zoom.

Each registered gravitational source shows its force and acceleration on the
observed body, its force and acceleration on the reference, and the difference
`a_observed - a_reference`, with components and magnitudes in scientific notation.
Universe reference acceleration is zero. The reference's gravity and the
observed body's backreaction form the central pair; other sources are external
perturbations. Separate summaries show external gravity, noncentral acceleration
including applied forces, and the recorded total acceleration before contact.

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
roundoff; it is not a log of individual force producers. Contact impulses are
currently **not recorded** and are marked unavailable. The total excludes normal
and friction impulses and position correction. Before the first force sample,
gravity is reconstructed from the current publication and recorded totals/residuals
remain unavailable. All calculations use published immutable data.

The on-demand work is O(N) for two selected bodies, with at most 2(N−1) pair checks
per refresh, sharing `GravitySolver.calculateForce` and its zero-mass/coincident
rules. There are no diagnostic source logs or allocations in intermediate physics
substeps. Two additional immutable vectors and matching scalar inputs are captured
per body at the existing once-per-outer-update force sampling boundary, even when
the detailed panel is hidden. Both the numerical result and formatted text are
cached. See [diagnostic architecture, limitations and measured costs](docs/FORCE_DIAGNOSTICS.md).

`ReferenceFrame` follows a live `PhysicalBody` and returns independent mutable
`Vec2` results in SI units:

```java
ReferenceFrame moonFrame = new ReferenceFrame(moon.physicalBody);
Vec2 position = moonFrame.getPos(ship.physicalBody);
Vec2 velocity = moonFrame.getVel(ship.physicalBody);
Vec2 acceleration = moonFrame.getAccel(ship.physicalBody);
Vec2 local = moonFrame.toLocal(worldPosition);
Vec2 world = moonFrame.toWorld(local);
ReferenceFrame universeFrame = ReferenceFrame.universe();
```

Only translation follows the body; axes never inherit heading or angular motion.
Position, velocity and acceleration subtract the current reference values, in
doubles, without changing either body. `toLocal`/`toWorld` convert positions only.
`getAccel` subtracts stored force-based acceleration, not measured contact-corrected
acceleration. There is no rotating-frame dynamics or fictitious-force simulation.

`ReferenceFrame.capture()` freezes a live origin/velocity/acceleration into an
immutable `ReferenceFrame.State`. `ReferenceFrame.capture(PhysicsSnapshot)` makes
the same frame from already frozen state, and is used for orbital calculations
and inspection. Neither HUD nor orbital rendering retains live reference bodies.
Collision/gravity solvers, barycentric aggregate initialization, ship-local thrust
offsets, camera transformations and the stationary grid keep their existing math.

The debug grid is permanently aligned with the world X/Y axes and anchored at
`(0, 0)`. It follows no entity or camera target: panning, zooming, and changing
targets reveal other parts of the same stationary grid. Minor spacing is a power
of ten in world meters, chosen each paint to keep lines roughly 30-300 pixels
apart. Every tenth line, including both world axes and negative multiples, is
slightly brighter. Spacing can change by a factor of ten at a zoom threshold.

`Frame` draws celestial and other background visuals first, then the translucent
grid and predicted orbit, then the prototype square ship markers. This keeps the grid visible over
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

1. `OrbitControls` handles O, `GridControls` handles W, then `CameraControls` applies camera input and calls `GameLoop` once with the
   unmodified engine step duration. `PlayerControls` samples input once and
   produces a `SpaceShipIntent` containing copied force and offset vectors.
2. `GameLoop` applies time acceleration and passes the duration and configured
   subdivision to `GameSimulation`. `PHYSICS_SUBSTEPS` remains its 1000-step desktop
   default; the core has no dependency on this constant or the Engine update rate.
   Within each physics interval, registered spacecraft reapply explicit intents and
   `Universe.updateForces` delegates through each star system for force preparation.
3. `GravitySolver.updateForces` adds pairwise gravity over the shared physics
   registry without integrating state or clearing previously prepared forces.
4. `PhysicsRegistry.updateVelocities` computes force/mass acceleration, advances
   velocities, and clears consumed forces. `CollisionSolver.resolve` then applies
   support, friction, and depenetration before movement.
5. `PhysicsRegistry.updatePositions` advances positions using those constrained
   velocities. A second collision pass handles overlaps created by movement.
   Both integration phases reject non-positive or non-finite timesteps.
6. After each completed interval, `GameState` advances authoritative simulation
   time. At the client boundary, `GameLoop` publishes one immutable set
   of observations through `SnapshotGenerator`. Force, torque and matching reconstruction inputs are sampled by its optional observer immediately before the final
   substep consumes them; entity snapshots and orbital calculations never run
   during the intermediate substeps.

## Shared observations and orbital prediction

`GameLoop.getPlayerSnapshot()` returns the most recently published `EntitySnapshot`.
`getEntitySnapshot(physicalBody)` and `getEntitySnapshots()` support other registered
entities without putting diagnostic calculations on the entities. Construction
publishes update zero; each completed outer step publishes the next update. Paused
steps publish input/time context without advancing simulation time or physics.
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
stable session-local identity and frozen physical state, never a live entity,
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
surface gap and the chosen orbit. `PhysicsHud(Supplier<EntitySnapshot>)` consumes
this selection. `Frame.getFrame()` samples that source once per paint and
passes the same object to the HUD, orbit path and apsis annotations.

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
Inspection adds O(registered bodies) lookup/menu comparison work per publication,
one small relative-state composition, and at most one additional two-body
calculation for a non-celestial reference. Repeated paints reuse that composition
and its orbital data. Published entity lists are immutable and reused between
updates instead of allocating a list for every reader.

The convenience `PhysicsRegistry.update` still performs both integration phases
without collision resolution for callers that only need free-body integration.

`PlayerControls` is the named keyboard/mouse implementation of `SpaceShipControls`.
It reads the ship's position through `SpaceShipView`, which returns an independent
snapshot rather than exposing mutable physical state. Unknown screen/world input
or released buttons produce no thrust. `SpaceShipIntent` copies a world-axis
force and ship-local application offset. `SpaceShip.updateForces` rotates that
offset using the current heading on every substep before accumulating force and torque.
Ship and universe code do not accept raw device input, and rendering does not advance
simulation. No lambdas or anonymous callbacks are used.

Construction, editable body presets, physical state storage, registration, force
accumulation, single-system ownership, hierarchy delegation, translational
integration, rotational integration, force clearing, both mouse thrust modes, and circular contact/friction are wired. Further
ship setup, rotational contact response and complete universe generation remain TODOs.
`UniverseGenerator` seeds the selected setup through the bound factory
and sets initial body states; ongoing force preparation belongs to the world's
existing update path. The player's physical body both receives and exerts gravity
through the shared solver, alongside its control forces. The ship retains the orange starter square, drawn
through the renderable registry. See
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
cross-system forces, coincident positions, and gravity throughout GameLoop substeps.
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
Environment tests verify all three initial states, single-planet support/friction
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
and native selector rendering. The physical algorithms remain independent of those tests.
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
The native inspection popup/focus/input smoke test is
`./gradlew.bat test --tests com.angellight.spacegame.inspection.InspectionDesktopTest -Pheadless=false`.

```powershell
.\build.ps1
.\test.ps1
.\run.ps1
```

The equivalent Gradle commands are `gradlew.bat assemble installDist`,
`gradlew.bat build`, and `gradlew.bat run`. PowerShell scripts also accept
`-Offline`, `-Clean`, and `-GradleArguments` where appropriate.

Release `build/install/SpaceFlight` or the ZIP under `build/distributions`.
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
