# Authoritative state and simulation boundaries

## Conventions and responsibilities

The reference was SurviveOneNight's existing `GameState` and `GameLoop`: shared
Engine `Registry` instances contain actual entities, entity-owned physical
components stay authoritative, and simulation proceeds through readable, ordered
phases. That game currently uses static registries and still performs its physics
inside its Engine loop; it does not already provide a standalone simulation class.
SpaceFlight keeps the registry/phase conventions while making state instance-owned
and extracting one `GameSimulation` class. There is no ECS, global state singleton,
new scheduler framework, transport, or save format.

| Class | Responsibility |
| --- | --- |
| `GameState` | Owns the ID generator and adopts the universe, physical registry, spacecraft membership, player/craft associations, environment metadata and elapsed simulation seconds. |
| `GameStateProvider` | Holds the active state and its runtime replacement revision. Each running game has its own provider. |
| `GameInitializer` | Explicit new-game creation: invokes the existing generator, registers the starter player/craft and applies the existing surface spawn. |
| `GameSimulation` | Advances an existing state using explicit simulated duration and player intents, with caller-selected physics intervals. Owns stateless-between-steps gravity/contact solver instances. |
| `GameLoop` | Engine/client adapter: runs orbit, grid and camera handlers, samples one local player's intent and time acceleration, invokes simulation, then refreshes presentation and publishes snapshots. |
| `WorldPresentation` | Client-only registration of existing entity visuals, including the local ship's initial follow flag. Tracks attached views without reattaching client-hidden visuals. |
| `SnapshotGenerator` | Client-owned immutable publications and optional final-force sampling, including metadata for all registered spacecraft. |
| Camera, inspection, diagnostic caches, HUD/overlay | Client presentation and selection; none controls or owns authoritative world state. |

SurviveOneNight and Engine remain unchanged.

The public `Engine` facade receives `GameLoop` as its `SimulationLoop`. The loop creates its camera after
initial presentation registration so the existing local-ship follow target is
available, and exposes the same camera, grid and orbit overlay to the frame. The
three presentation input handlers remain separate from `GameSimulation`; camera
panning uses the real engine step even when simulation time is accelerated or paused.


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
keys, not registry indexes or session-local inspection labels. `getID()` supplies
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
SpaceShipIntent intent = new SpaceShipIntent(new Vec2(0.25, 0.1), new Vec2(0.3, -0.2));

// Exactly one physics interval selected by the caller.
simulation.step(0.001, Map.of(playerId, intent));

// Or an explicit duration divided into caller-selected intervals.
simulation.advance(0.1, 100, Map.of(playerId, intent));
```

The map keys identify players in this state. Values reuse the existing immutable
intent: world-axis force and ship-local force application offset. Missing intents
mean no commanded thrust; momentum, gravity and contacts still operate. An intent
for an unknown player is rejected before physics changes. Multiple entries route
to independent registered spacecraft; the iteration order of the command map
does not choose force-preparation order. There is no keyboard, mouse, window,
render registry, snapshot generator or diagnostic cache needed to call these APIs.

Every interval preserves the original sequence:

1. Prepare each registered spacecraft's forces from its explicit intent.
2. Prepare universe/system/body forces.
3. Add shared pairwise gravity.
4. Integrate velocities, accelerations and rotation; consume force accumulators.
5. Resolve contacts.
6. Integrate positions/headings.
7. Resolve contacts again.
8. Advance the authoritative simulation clock to the completed interval.

Gravity calculations, collider configuration, friction/contact response,
integration algorithms and celestial parameters are unchanged. No numerical
stabilization or adaptive timestep selection was introduced. Durations must be
positive/finite, subdivision positive, and the resulting interval/clock must be
representable. Pause is a client decision not to invoke physics.

`GameSimulation` does not reference `PHYSICS_SUBSTEPS`, a desktop frequency or a
snapshot rate. The independent Engine scheduler supplies the headless intervals and
command cadence. Choosing different interval sizes normally changes a discrete
integrator's results; compare identical intervals when exact reproduction matters.
`step(dt, intents)` repeated N times and `advance(N * dt, N, intents)` have the
same physical operations for a held command. Clock accumulation across different
batch boundaries can differ by double roundoff; desktop batches retain the old
single-addition final timestamp exactly.

## Client adapter and observations

The normal client explicitly creates new state through `GameInitializer`, wraps it
in a `GameStateProvider`, then attaches
`GameLoop(provider, playerId, renderables, uiRegistry, controls, physicsSubsteps)`.
The player ID selects the local association. Attaching an existing state never
runs generation or surface placement.

The desktop passes `GameLoop.PHYSICS_SUBSTEPS = 1000`; another caller may pass
a different subdivision. Input is sampled once per outer update in its
original order, then the duration is multiplied by requested time acceleration
and passed to `GameSimulation.advance`. At zero time acceleration it continues
sampling controls and publishing snapshots while leaving authoritative time,
forces, positions and momentum unchanged. Camera input still receives real time.

One optional `DoubleConsumer` observation hook is available immediately after the
final interval prepares forces and before it consumes them. `GameLoop` supplies a
named observer that retains the last prepared force and calls the existing force
sample capture. It runs once per client batch, **not once per intermediate physics
interval**. Standalone simulation does not require or allocate any snapshots.
Observers must only observe state; there is no event bus or callback-driven game
logic. The completed outer publication remains separate from this sample phase.

`SnapshotGenerator` recognizes every state-registered spacecraft and its known
explicit propulsion, rather than treating one simulation-wide player as the only
ship. Compatibility overloads remain for existing single-ship fixtures/callers.
The HUD, inspection, orbital prediction and force breakdown retain their previous
immutable publication consistency, including retaining previously applied
propulsion while a new input command is collected during pause.

`WorldPresentation` attaches derived views at publication boundaries. Rendering
uses the same position/heading components and never creates another physical body.
Its attachment cache is client-owned; changing follow flags or explicitly hiding
a visual is not undone by state membership refresh. Visual removal tied to future
entity despawning is not implemented here.

## Resuming and persistence

To attach an already constructed state to a running client, call
`GameLoop.requestStateReplacement(candidate)`. It checks the client's local
control key and physical registration before queuing the candidate. The caller
hands over ownership after the request. If more than one valid request is pending,
the latest one wins.

At the start of the committing tick, `GameLoop` cancels pointer interactions,
rebuilds `GameSimulation` against the replacement physical registry, and attaches
the new entity visuals. The same camera follows the loaded ship at the loaded
environment's default scale. The loop publishes a fresh snapshot, resets
inspection to the player and automatic reference, and advances the provider's
revision. Physics resumes on a subsequent tick. A held pointer button stays
suppressed until release and diagnostic preferences and time acceleration carry
over. The provider revision belongs to the running client and is outside the save
format. The replacement API accepts in-memory states. Its receipt completes
successfully after installation. The desktop save panel uses that receipt to
report when a load has taken effect.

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
selection, time-acceleration preference, camera/zoom, render registries, snapshot
IDs, force samples and diagnostic caches are client/transient data, not a second
authoritative save model. A newly attached client starts fresh observation IDs
and has no historical prepared-force sample until physics next advances; ordinary
physical continuation does not require that history.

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
and uses the same desktop configuration. Across all three environments and a
sequence of thrust, off-center rotation, pause and time-acceleration changes, the
refactored adapter matches **all physical values and complete immutable entity
snapshots exactly**, including force-sampling times and control sample counts.

`GameSimulationHeadlessTest` launches a separate JVM with `java.awt.headless=true`.
Its test-only probe initializes all three environments and advances them using
explicit 1 ms intervals. Class-load assertions verify that Engine input/window,
game snapshots/inspection and `GameLoop` classes were not loaded; no AWT event
thread starts. The process log is generated under `build/reports`. Lightweight
entity view classes remain on the shared classpath as described above.
