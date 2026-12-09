# Authoritative state and simulation boundaries

## Conventions and responsibilities

The reference was SurviveOneNight's existing `GameState` and `GameLoop`: shared
Engine `Registry` instances contain actual entities, entity-owned physical
components stay authoritative, and simulation proceeds through readable, ordered
phases. That game currently uses static registries and still performs its physics
inside its Engine loop; it does not already provide a standalone simulation class.
SpaceFlight keeps the registry/phase conventions while making state instance-owned
and extracting one `GameSimulation` class. The desktop and authoritative server
use the existing Engine schedulers.

| Class | Responsibility |
| --- | --- |
| `GameState` | Owns the ID generator and adopts the universe, physical registry, spacecraft membership, player/craft associations, environment metadata and elapsed simulation seconds. |
| `GameStateProvider` | Holds an instance of game state for execution adapters such as the headless runner. |
| `GameInitializer` | Explicit new-game creation: invokes the existing generator, registers the starter player/craft and applies the existing surface spawn. |
| `GameSimulation` | Advances an existing state using explicit simulated duration and player intents, with caller-selected physics intervals. Owns gravity and rigid-impact advancement. |
| `ServerLoop` | Owns authoritative physics, assignments, and local save/load commands on the server thread. |
| `ClientLoop` | Sends input and maintains a snapshot-driven camera, UI, and presentation on the desktop thread. |
| `SnapshotGenerator` | Captures immutable publications and optional final-force samples for all registered spacecraft. |
| Camera, inspection, diagnostic caches, HUD/overlay | Client presentation and selection; none controls or owns authoritative world state. |

SurviveOneNight and Engine remain unchanged.

The desktop launcher connects `ClientLoop` and `ServerLoop` with in-process
transport. The same client also supports TCP. Camera input uses real elapsed time
while simulation time follows server requests.

## Ownership and registration

`GameState.universe` retains the existing `Universe -> StarSystem -> CelestialBody`
hierarchy. Celestial bodies are not copied into a second flat entity collection.
Each system still owns its members and each entity owns its `PhysicalBody`.
`GameState.physics` registers references to those **same components**, together
with spacecraft components and any explicitly registered bare physical bodies.
State does not maintain another position, velocity, mass or orientation model.

`state.spacecraft` and `state.players` are live read-only membership views backed
by Engine registries, following SpaceFlight's existing `StarSystem.bodies`
convention. `registerSpacecraft(ship)` performs identity-idempotent physical and
entity registration. `addPlayer(id, ship)` also establishes the player association.
Craft must target the same physical registry; a conflicting registry, player ID,
or second controlling player for an already assigned craft is rejected before
registration changes. Player `id()` values remain positive state-local control
keys. `getID()` supplies
the separate persistent object identity from the state-owned allocator; see
[persistent identification](PERSISTENT_IDENTIFICATION.md). The player association
is now an immutable class with privately allocated identity rather than a record.
Uncontrolled registered spacecraft are supported.

For example, an empty custom state can be populated without any startup generation:

```java
GameState state = new GameState(SimulationEnvironment.EMPTY_SPACE);
StarSystem system = new StarSystem(state.identification, state.physics);
state.universe.starSystems.add(system);
CelestialBody planet = BodyFactory.forSystem(state.identification, system).planet().mass(7e11).radius(100).position(300, 400).spawn();
SpaceShip ship = new SpaceShip(state.identification, state.physics);
ship.physicalBody.setPosition(999, 888);
state.addPlayer(42, ship);
```

`new GameState(identification, universe, physics, environment, elapsedSeconds)`
instead adopts an existing hierarchy, registry and clock without generating or
repositioning anything. The generator must match the one used by the hierarchy and
registry, and cannot already belong to another GameState. Existing systems must
target that registry. The loader rebuilds entities and associations with a fresh
generator, preserving shared references and registration order, which affects pair
summation/contact ordering.
Direct mutation of the low-level universe/physical registries remains possible,
as in the existing engine conventions; callers are responsible for maintaining
their ownership contracts. There is no general entity transfer/despawn system yet.

## Explicit physics execution

```java
GameState state = GameInitializer.create(SimulationEnvironment.SOLAR_SYSTEM);
GameSimulation simulation = new GameSimulation(state);
long playerId = state.getFirstPlayer().id();
SpaceShipIntent intent = new SpaceShipIntent(0.25, 0.1);

// Exactly one physics interval selected by the caller.
simulation.step(0.001, Map.of(playerId, intent));

// Or an explicit duration divided into caller-selected intervals.
simulation.advance(0.1, 100, Map.of(playerId, intent));
```

The map keys identify players in this state. Values reuse the existing immutable
intent: normalized forward power, a world-space heading target, and the target
frame's angular reference rate. Missing intents
mean no commanded thrust; momentum, gravity and contacts still operate. An intent
for an unknown player is rejected before physics changes. Multiple entries route
to independent registered spacecraft; the iteration order of the command map
does not choose force-preparation order. There is no keyboard, mouse, window,
render registry, snapshot generator or diagnostic cache needed to call these APIs.

Each interval uses this sequence:

1. Prepare each registered spacecraft's forces from its explicit intent.
2. Prepare universe/system/body forces.
3. Add shared pairwise gravity.
4. Optionally sample prepared external forces before the final interval advances.
5. Advance through swept rigid impacts. Each interrupted segment uses the same
   constant-load motion equations, and the full interval consumes force and torque
   accumulators once after parent-first commits.
6. Advance the authoritative simulation clock to the completed interval.

The [contact model](CONTACT_MODEL.md) describes the authoritative rigid response.
Durations must be positive and finite, subdivision must be positive, and the
resulting interval and clock must be representable. The caller decides when to
pause simulation advancement.

`GameSimulation` does not reference `PHYSICS_SUBSTEPS`, a desktop frequency or a
snapshot rate. The independent Engine scheduler supplies the headless intervals and
command cadence. Choosing different interval sizes normally changes a discrete
integrator's results; compare identical intervals when exact reproduction matters.
`step(dt, intents)` repeated N times and `advance(N * dt, N, intents)` have the
same physical operations for a held command. Clock accumulation across different
batch boundaries can differ by double roundoff; desktop batches retain the old
single-addition final timestamp exactly.

## Client adapter and observations

`ServerLoop` consumes connection and gameplay events before it invokes
`GameSimulation.advance`. For the local desktop, the server schedules 240
updates per second and uses 10 physics substeps per update by default. At zero time
acceleration it still publishes snapshots while preserving physical state.

The optional `DoubleConsumer` hook samples prepared forces immediately before
the final physics interval integrates them. `SnapshotGenerator` combines that
sample with the completed outer update. Standalone simulation does not generate
snapshots. The inspection benchmark runs the same simulation and sampling
directly, without transport or a desktop.

`ClientLoop` renders the latest complete publication and maintains visuals by
persistent identity. Inspection, the HUD, and the orbit overlay share that
publication without using live physical objects.

## Resuming and persistence

The desktop Save games panel queues a `LocalSaves` request. The local server
writes or reads the state between simulation advances, and a successful load
reassigns the retained local player, clears old commands, and publishes the
replacement world. The client then rebinds its camera and inspection. See
[the local transport flow](TRANSPORT.md#in-process-single-player).

The current solvers have no required persistent state between intervals beyond
the physical bodies themselves. Replacing `GameSimulation` with another instance
for the same state preserves body identity, motion, angular state, collider
properties, pending force/torque and elapsed time. No contents are regenerated.
Operate on one owning thread and hand off at completed physics boundaries; there
is no concurrent simulation ownership or rollback of a partially failed interval.

The custom codecs preserve universe membership, entity/component
identity, player/craft associations, registration order, elapsed seconds and
physical/rotational/collider state. Heading
coefficients matter for exact physical continuation. Commands, local player
selection, time-acceleration preference, camera/zoom, render registries, force
samples and diagnostic caches are transient. Snapshot identity comes from the
persistent entity ID (or a bare body's ID). A newly attached client gets its
first prepared-force sample after physics advances.

For compatibility, existing entities still expose lightweight derived visual
adapters, and legacy two-registry constructors may bind them directly. The new
state/startup path does not require such a sink or use these views to simulate.
Those views are not authoritative and codecs rebuild them. The current format and
its unsupported cases are documented in [serialization](SERIALIZATION.md). This
is not a renderer-stripped module distribution. The headless runner uses
`GameSimulation` with empty player intents. `HeadlessMain` owns startup and
optional persistence, `HeadlessLoop` advances the simulation with the Engine's
intervals, and `HeadlessDiagnostics` reports state on the separate rendering
schedule without creating frames. Player IDs and the explicit intent map are the
foundation for later routing.

## Verification

```powershell
.\gradlew.bat test assemble benchmarkClasses -Pheadless=false --console=plain
```

The desktop-enabled suite includes all
pre-existing tests remain in place, including actual Swing popup/input/focus
checks, camera behavior, orbit/HUD rendering, contacts, pause and force diagnostics.

New checks cover empty state versus explicit startup, state-local identity and
physical registration, rejecting conflicting registrations, adopting existing
hierarchy/clock, resuming with another simulation instance, caller-sized intervals,
exact batch/individual physical equivalence, independent spacecraft commands,
optional once-per-batch force sampling, explicit client player selection, attaching
presentation without regeneration, dynamic visual membership and client hiding.

`LegacyGameLoopReference` preserves the pre-refactor pipeline in test sources
and uses the same desktop configuration. It compares the original solar,
single-planet and empty-space environments over a sequence of thrust, off-center
rotation, pause and time-acceleration changes. The
refactored adapter matches **all physical values and complete immutable entity
snapshots exactly**, including force-sampling times and control sample counts.

`GameSimulationHeadlessTest` launches a separate JVM with `java.awt.headless=true`.
Its test-only probe initializes all four environments and advances them using
explicit 1 ms intervals. Class-load assertions verify that Engine input/window,
game snapshots/inspection and `GameLoop` classes were not loaded; no AWT event
thread starts. The process log is generated under `build/reports`. Lightweight
entity view classes remain on the shared classpath as described above.
