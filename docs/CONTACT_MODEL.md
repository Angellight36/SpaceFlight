# Rigid impacts and legacy contact model

## Current runtime behavior

Authoritative simulation uses `RigidCollisionAdvancer` with swept trajectories,
`RigidCollisionDetector` contacts and one-shot `RigidCollisionResponse` impulses.
The response uses the normal velocity of both contact points, effective inverse
mass from translation and rotation, and the geometric mean of collider restitution.
It does not apply friction, compression, material failure, positional correction
or persistent resting support. Initial overlaps deeper than the detector tolerance
are ignored while they remain overlapped. External forces and torques stay prepared
across interrupted trajectory segments and are consumed once after the full interval.
Relative normal speeds under `1e-9 m/s` are treated as non-closing. Each interval allows
4096 impact events and 128 consecutive events within its near-zero-time tolerance; exceeding
either budget advances the remainder under prepared loads without more collision queries and
returns its duration in `AdvanceResult.uncheckedCollisionSeconds()`.

## Historical compliant implementation (inactive)

The sections below document the retained compliant `CollisionSolver` path. Its
force, deformation, failure, support, diagnostic and benchmark results are not
produced by current authoritative simulation.

`Collider` owns immutable local geometry, material, and active contact
planes. `getRadius()` is exact for a centered circle and gives an enclosing
radius for other shapes. The effective shape is the intersection of the true
shape and its active contact half-planes. A contact cuts
only the part of each surface facing the other body. The solver distributes
compression in inverse proportion to material stiffness. When one side
reaches its limit, the other side takes the remaining compression. Every
cut leaves a positive core, including when several cuts oppose each other.

```java
CircleCollider collider = new CircleCollider(0.5);
collider.setMaterial(new CollisionMaterial(1000, 2, 0.05, false, 0.2));
```

The parameters are stiffness in N/m, damping in N·s/m, maximum compression
in meters, breakability, and restitution from zero to one. Friction
coefficients remain on the collider. The default surface is rigid and
inelastic.

## Advancing an interval

Milestone 10.9 corrected two sources of excessive resting-contact work: convex
sweeps now bound surface motion in a common rotating search frame, and adaptive
full/half estimates keep the same friction stopping horizon. The search-frame
rotation never changes physical body state. Parent-first inertial writeback now
commits each body's complete pose and derivatives before reexpressing children;
updating a parent orientation no longer moves an already advanced child twice.
See [the performance investigation](PHYSICS_PERFORMANCE.md) for measurements,
numerical tolerances, diagnostic counter meanings and remaining limitations.

1. GameSimulation prepares propulsion and pairwise gravity once per global
   physics interval. A conservative swept bound lets intervals with no
   possible contact use the existing semi-implicit Euler update. Candidate
   intervals hold external acceleration constant and advance it with the
   contact response. Shape trajectories include orientation and angular
   velocity. The contact solver uses contact-point velocity and rotational
   inertia for friction and impulses, and applies forces at their contact
   offsets from the center of mass.
2. Constant-velocity circular flight uses a circle intersection. Accelerated circular flight
   finds roots of the squared relative circle distance, with derivative
   roots delimiting monotone brackets. The next event can be entry into
   the true radius, the hard compression limit, or separation. The solver
   advances to the event before changing motion and searches for another
   interaction over the remaining time. An outward rebound can return
   under load within the same interval. For shapes whose orientation affects
   contact, conservative advancement uses a bound on the speed of their
   surfaces, including rotation about stationary centers.
3. An isolated pair whose relative motion stays radial uses a closed-form
   spring/dashpot response. On a material branch the compression obeys
   `δ'' = a_ext − (k δ + F_offset + c δ') / μ`, where `μ` is reduced
   inertial mass. Underdamped, critically damped and overdamped solutions
   cover the relevant materials. A short-time expansion avoids cancellation
   for a very distant equilibrium. Turning points bound the search for
   compression caps, stiffness changes, force cutoff and exit. A pair at
   rest against a rigid limit can carry a sustained load through a continuous
   reaction, including static friction.
4. Glancing and coupled contacts use RK4 with step doubling and local
   error control. Stiffness and damping supply a trial ceiling. Swept
   predictors and a quadratic fit through the trial's start, midpoint
   and end shorten the interval around additional contacts. Trial lengths
   respond to motion and accuracy without adding a fixed collision tick
   rate. Pair forces are evaluated against the same intermediate state.
5. Hard-limit contacts resolve equal and opposite impulses as a batch.
   Each Jacobi iteration evaluates all constraint increments before
   applying them, in persistent-ID order. Hard restitution is the larger
   surface coefficient. For compliant motion, restitution contributes a
   damping target. Measured rebound for damped unilateral release can
   differ from the configured coefficient. Static and kinetic friction use
   the geometric mean of the associated coefficients, capped at the force
   or impulse needed to cancel slip. Excess hard penetration is corrected
   separately from velocity.

## Geometry and mass

Circles, convex polygons and oriented boxes provide local occupied regions.
Compounds place several immutable shapes in a shared local coordinate system.
The collision proxy for a compound is one enclosing box. Its inertia and
centroid use the actual union of the components at uniform density, counting
overlapping occupied regions once. The implementation integrates exposed
line and circular arc boundaries. Explicit mass scales the resulting
centroidal inertia. A body's world position refers to its center of mass.

New ships use a 1 m by 0.6 m hull and collide using its oriented box. They
spawn facing outward with their rear support at the planetary surface.
The snapshot carries local visual geometry independently of the collider,
and the client combines it with the authoritative position and heading.
Legacy saves retain their serialized collision proxies and inertia.

Bare circular proxies without configured mass geometry retain the legacy
translation-only circular contact behavior when paired with each other.
Generated celestial circles and ships use geometry-derived inertia.

A breakable surface fails when the available compliance is exhausted and
continued compression requires a rigid reaction. This includes a sustained
overload while the surface is at rest. `GameSimulation.drainMaterialFailures()`
returns the event once. A spacecraft immediately becomes an uncontrollable
wreck: its collider keeps the same geometry and compliance, but is made
unbreakable, so the current contact continues without deleting its stored
spring energy or making it intangible. Other breakable surfaces still become
inactive; the starter celestial materials are unbreakable. An inelastic hard
impact spends only the closing momentum left after compliant motion.

## Starter materials and respawning

`StarterMaterials` contains the editable prototype values. All use static and
kinetic friction coefficients of 0.6 and 0.4. Stars use the rigid, unbreakable,
zero-restitution material. Planets, moons and asteroids use 100,000,000 N/m
stiffness, 10,000 N·s/m damping, 0.2 restitution, and a compression limit of
the smaller of 1% of radius and 0.002 m; they are unbreakable. Spacecraft use
10,000 N/m, 50 N·s/m, 0.1 m, and 0.2 restitution and are breakable. These are
test-oriented values, not measured real materials. Configured restitution
contributes damping in compliant contacts rather than guaranteeing that exact
rebound ratio.

The server samples spawn angles uniformly, rejecting positions occupied by
other colliders, and places ships at the planet's true radius plus their own
radius, with a coordinate-precision margin. The ship inherits planet velocity
and faces outward. If 10,000 attempts fail, spawning reports failure rather
than placing a craft inside an object. Empty-space starts retain their existing
separate placement path.

On failure, thrust is ignored and the server clears the stored intention.
The client offers Respawn; the server checks that the connection owns the
specified failed craft before creating a new ship and reassigning the existing
player. Repeated requests naming the old ship cannot create another. Wrecks,
their collision material and player assignments survive saves. The wreck is an
interim representation; permanent deformation, fracture and mass-conserving
fragmentation remain future work. Applied forces are held for an entire physics
interval, so thrust prepared before failure can continue through the remainder
of that interval; later intervals ignore it.

In a controlled starter Solar System run sampled every 0.1 s for 2 s at
1 ms physics intervals, the maximum sampled surface compression was about
0.0000267 m and maximum sampled relative speed about 0.0000017 m/s. Automated
checks also exercise a 1 m/s landing and 300 m/s failure, subsequent wreck
contact, eight simultaneous opposing contacts in both registration orders,
and save/respawn behavior. These are development fixtures rather than a
guarantee of material realism or stability at arbitrary time acceleration.
For a radial 300 m/s starter-planet impact, the post-failure relative
velocity was 49.357158425 m/s with a 0.1 s interval and 49.357158159 m/s
with 0.001 s intervals in the controlled fixture.

Position and velocity carry ongoing contact across intervals. The spring
compression is reconstructed from overlap and material limits, so a save
contains the state needed to continue an active contact without persisting
temporary event or trajectory data. Persistent material properties and the
failed flag use the existing collider codec.

## Collision diagnostics

Press **C** for the selected body's overlay and use **Show diagnostics** for
the numerical readout. Orange marks the true disk, cyan the effective disk,
pale yellow the outward normal, green the continuous force, and violet
the rigid impulse. A failed surface retains its true disk for inspection.
An ended contact marker follows the body's current center using the last
measured offset and normal.

The authoritative server publishes the existing immutable
`CollisionSnapshot` component. Geometry, kinetic energy, and stored elastic
energy describe the completed advance. The green vector shows the last
sampled continuous contact load. An analytical segment reports its mean
contact force. A rigid resting load can therefore show a green support
force and no violet impulse. Rigid impulses and dissipated energy sum across
the advance. Both contact endpoints report the same pair losses. Count one
endpoint per pair when adding them.

Stored elastic energy is `½ k δ²` per cut. The existing `DampingLoss` wire
field now covers material dissipation, including dashpot work, unloading
cutoff and released elastic energy on fracture. The readout labels this
field **material**. The radial calculation measures the difference between
initial and final mechanical energy after accounting for the held external
load's work. The numerical fallback estimates material and friction work
using its accepted segments. Hard-impulse work uses the mean relative
velocity before and after the simultaneous transfer. Position-only correction
of pre-existing overlap has no work estimate. The HUD does not show
gravitational potential energy or a global energy ledger.

The separate prepared-force sample still observes the start of the final
physics interval, with instantaneous compliant forces. Its temporary
sampling forces are restored before integration. Rigid support and rigid
impulses are available in the contact snapshot. TCP and in-process clients
use the same published observations. Loading rebuilds geometry and starts
transient diagnostic history fresh.

## Benchmark method

Run `gradlew.bat benchmarkContacts`. The benchmark creates a fresh scene for
each repetition and uses the production `GameSimulation`. It reports
simulation-thread CPU and elapsed time per simulated second, momentum
error, energy residual after measured contact losses, and collision work
counts. The sparse test normalizes energy error by initial energy and
momentum error by the sum of body momentum magnitudes. Work counts include
broad checks, swept candidate scans, branch events, and numerical trials.
The earlier hybrid solver was run from a separate pre-change class build
using the same fixtures. Baseline work counts were unavailable.

The historical desktop nominal step was 4.17 µs at 240 updates per second and 1,000
substeps per update. Steps of 0.2, 1, 8 and 60 ms are approximately the
effective step sizes at 48×, 240×, 1,920× and 14,400× time acceleration.
The benchmark varies the effective step directly. It does not change the
scheduler, snapshot rate, or time acceleration policy.

### Accuracy

| Fixture | Prior solver | Continuous solver |
| --- | --- | --- |
| Undamped rebound, 0.2–60 ms | Separation speed dropped from 0.988 to 0.547 m/s. At 60 ms it lost 0.234 J from 0.5 J initial kinetic energy. | Separation stayed at 1.000 m/s. Largest energy residual was approximately 1.8 × 10⁻¹³ J. |
| Damped rebound, 0.2–60 ms | Separation ranged from 0.441 to 0.575 m/s. The measured loss left up to 0.143 J unaccounted. | 0.581 m/s separation across all four steps, with the energy residual below 7 × 10⁻¹⁴ J. |
| Soft-margin graze, 60 ms | No material contact detected. | 0.786 N·s transferred, agreeing with the 0.2 ms run to within 5 × 10⁻⁹ N·s. |
| Gravity rest, 60 ms | Settled at 1.001 mm compression. Energy residual was 1.79 × 10⁻⁴ J. | Same equilibrium, with a 2.11 × 10⁻⁷ J residual. The isolated rigid-rest fixture stayed at zero relative speed with zero measured energy residual. |
| High-speed cap, 400 m/s closing | At 60 ms the rigid response was reached with no compliant deceleration, yielding 200 m/s rebound. | Compliant compression preceded the rigid response. Rebound was 198.94 m/s at all tested steps. Largest momentum error was about 1.2 × 10⁻¹³ kg·m/s. |
| High-speed fracture | One failure per case. At 60 ms separation resumed at 400 m/s. | One failure per case and 397.88 m/s separation at all four steps, with pre-failure material work accounted for. |
| Opposing springs, 60 ms | Center stayed fixed and residual energy loss was 27.31 J. | Center stayed fixed with an energy residual of about 8.6 × 10⁻⁸ J. |
| Simultaneous rigid impacts | Symmetric fixture already preserved the center body's velocity. | Center stayed fixed for either registration order. Energy residual remained below 10⁻¹¹ J. |

### Cost and trajectory work

These are simulation-thread CPU milliseconds per simulated second on the
development workstation. Short cases are batched and the thread timer has
coarse resolution, so the corresponding elapsed time is included where the
CPU column rounds to zero. Figures compare this implementation with the
copied baseline, using identical fixtures.

| Fixture and step | Prior CPU ms/s | Continuous CPU ms/s | Continuous trajectory work per fixture |
| --- | ---: | ---: | --- |
| Sparse Solar System, 4.17 µs | 833 | 357 | 7,200 conservative pair checks, zero contact segments across 2,400 global intervals |
| Isolated rigid rest, 4.17 µs | 278 | 243 | 14,400 analytical support segments across 14,400 global intervals |
| Undamped rebound, 1 ms | 1.59 | 0.56 | 243 checks, 3 events, 84 analytical segments |
| Soft-margin graze, 60 ms | Below timer resolution | 4.79 | 45 checks, 21 accepted and 22 rejected numerical trials |
| Opposing springs, 60 ms | 0.04 | 1.14 | 138 checks, 21 accepted and 19 rejected numerical trials |

Elapsed time for rigid rest was 384 → 483 ms per simulated second in this
run. The 60 ms graze cost 0.025 → 4.10 elapsed ms per simulated second.
The old 60 ms graze was cheap because it missed the contact. Sparse
orbital energy and momentum errors matched between builds. The benchmark
shows no need for continuous contact work on sparse flight, and shows the
cost of resolving short and coupled interactions when the global step is large.

## Limits and remaining work

### Rotational contact benchmark

The controlled rotational cases use the production solver and the same
benchmark harness. At intervals of 0.2, 1, 8 and 60 ms, the rotation-only
box/circle impact used 26.04, 4.08, 0.57 and 0.114 ms of simulation-thread
CPU per simulated second. It produced 10.2622732 m/s post-impact relative
speed at all four intervals, with energy residual below 4.1 × 10⁻¹² J.
The compliant off-center box impact used 45.14, 10.42, 5.34 and 3.96 ms/s.
The post-impact relative speed varied by approximately 10⁻⁹ m/s, momentum
error remained below 5.4 × 10⁻¹⁵ kg·m/s, and the energy residual stayed below
2.5 × 10⁻⁹ J. At 60 ms that case used 319 trajectory checks, 60 accepted
numerical trials and 58 rejected trials. The desktop's default subdivision
count used in this historical benchmark was 1,000.

The generated single-planet scene was also benchmarked with its starter hull
resting on the planet. One warmed run measured the following simulation-thread
CPU cost and physical state:

| Interval | CPU ms per simulated second | Relative speed (m/s) | Compression (m) | Energy residual (J) |
| --- | ---: | ---: | ---: | ---: |
| 4.17 µs | 1,562.50–2,083.33 | 4.9333 × 10⁻⁵ | 2.7244 × 10⁻⁵ | 7.28 × 10⁻¹⁰ |
| 0.2 ms | 29.48–35.92 | 4.8831 × 10⁻⁵ | 2.7217 × 10⁻⁵ | 0 |
| 1 ms | 5.09–8.00 | 4.8827 × 10⁻⁵ | 2.7217 × 10⁻⁵ | 0 |
| 7.5 ms | 0.65–0.98 | 4.8827 × 10⁻⁵ | 2.7217 × 10⁻⁵ | 0 |

No wrecks occurred and the linear momentum error was below 5 × 10⁻¹⁸ kg·m/s.
The ranges are two short runs; they vary with JIT and workstation load, but show that the
1,000-substep desktop interval is expensive even for one resting ship and
planet. The current desktop setting is 10 substeps. A benchmark comparing that
setting with 1,000 subdivisions and high-warp orbital drift is documented in
`docs/MILESTONE_10.md`; dense contacts still need longer runtime verification.

- Flight roots are for circles under the prepared acceleration. Gravity and
  thrust are recalculated at the ordinary physics boundary. Large steps
  still limit the accuracy of rapidly changing external fields.
- The exact compliant path requires an isolated pair with negligible
  tangential motion over the candidate interval. Glancing contacts and
  shared bodies use an error-controlled approximation. A turning normal,
  sticking transition, or crowded contact set can require additional
  trajectory checks and rejected trials.
- Hard contact batches use bounded iterations. Deep initial overlaps can
  require deterministic position correction, whose effect on mechanical
  energy is outside the impact work ledger. The solver rejects an interval
  if it cannot advance within its event/refinement budget. Controlled
  trials did not exhaust that budget.
- Collision separation is bounded by numerical tolerances and representable
  position precision. Distance and energy estimates can lose relative
  precision at extreme masses, stiffnesses or coordinates.
- The convex solver uses one representative shared point per pair. Full
  contact manifolds and independently collidable compound parts are deferred.
  Feature transitions can change the separating normal. Long resting
  multi-contact scenes and crowded overlaps remain bounded iterative solves.
- The starter values need gameplay tuning. Longer near-surface runs at high
  warp and larger, crowded contact groups remain useful follow-up work. No
  automatic time-acceleration restriction or global adaptive stepping exists.

## High-speed rotating Moon impact refinement incident

The production failure was reproduced with the Solar System initializer, the
Moon collider, the starter spacecraft's oriented-box collider and starter
materials. The regression fixture uses the reported contact state: 203.418 m/s
closing speed, 2.8718 × 10⁻⁶ m/s tangential speed, 20.9948 rad/s relative
rotation, 0.0435849 m penetration, 0.102 m combined deformation capacity, and
an interval of 1/2,400 s (the configured 240 updates/s divided into 10 physics
substeps). Neighbor cases vary closing and tangential speed, body and surface
orientation, angular speed, overlap depth, friction coefficients and interval
size. The sweep includes direct, angled and corner-first box contacts and an
active proportional-derivative steering command.

### Confirmed cause

The static-friction demand contained a finite-horizon velocity cancellation
term proportional to `-tangentSpeed / trialDuration`. Adaptive RK refinement
shrinks `trialDuration`; that made the requested static force grow as the
solver tried to reduce its local truncation error. The friction law therefore
fed a step-size-dependent discontinuity back into the error estimate. At the
reported state the solver repeatedly rejected smaller trials without making
representable progress. The captured log showed the contact still at 0.0436 m
depth against 0.102 m capacity. The crash therefore occurred before the
spacecraft's material-failure threshold; failure-boundary localization was not
the trigger.

The rotating oriented box made the problem easier to enter: RK trial stages
recomputed its contact normal and arms, which caused near-zero tangential
velocity to fluctuate in sign. Selecting static versus kinetic friction from
each unaccepted stage caused an additional mode discontinuity. This was a
contributing sensitivity, not the primary step-size feedback.

### Numerical correction

Static demand now cancels the instantaneous tangential acceleration demand;
it no longer tries to cancel a finite-horizon velocity. Contact friction mode
is held from the last accepted state through rejected RK trial samples. Sliding
zero crossings are localized as contact events, and a contact returns to
sticking only when the accepted-state load can support it. When kinetic
friction's stopping distance and stopping time are both below the pair's
geometric/time resolution, the solver applies one equal-and-opposite contact
impulse, records its dissipated energy as friction loss, and continues. It does
not encode that impulse as a sustained force. These changes preserve the
existing material-failure boundary, continuous contact events, pairwise
momentum transfer and desktop substep configuration; no segment budget or
global subdivision limit was raised.

The exact 1/2,400 s fixture now completes and reaches the spacecraft failure
boundary later in that interval. An earlier 10 ns interval remains below the
failure threshold. All swept nearby cases completed without event/refinement
budget exhaustion. Existing physics tests continue to cover momentum and
energy accounting for elastic, damped, rigid and compliant contacts.

### Targeted cost and server failure handling

Run `gradlew benchmarkMoonShipImpact` to measure the same production fixture at
four intervals. On the development workstation, 200 warmed runs per interval
measured approximately:

| Physics interval | CPU ns per step | Force evaluations | Accepted segments | Rejected segments |
| ---: | ---: | ---: | ---: | ---: |
| 1/4,800 s | 312,500 | 15 | 2 | 0 |
| 1/2,400 s | 5,078,125 | 5,041 | 275 | 197 |
| 1/1,200 s | 3,906,250 | 4,567 | 261 | 180 |
| 1/600 s | 3,359,375 | 3,654 | 221 | 139 |

The reported production-size collision is still an expensive transient: its
measured mean step cost is about 5.1 ms for a 0.417 ms simulation interval.
The crash run had reached 16,384 event/refinement segments and about 377,000
force evaluations/trials before throwing. The fixed run finishes with 275
accepted and 197 rejected segments (about 5,041 force evaluations), roughly
98.7% fewer evaluations than the failed run's recorded count. Wall-clock
figures vary with JIT and scene state; the failed run never completed, so its
elapsed time is not a comparable full-step baseline. The solver is robust for
this tested impact, but dense high-speed contacts can still miss a real-time
server tick budget and need continued profiling.

For conservation cross-checks, the controlled breakable-impact benchmark
reported linear-momentum residuals from 0 to 5.7 × 10⁻¹⁴ kg·m/s and energy
residuals from 2.0 × 10⁻¹⁰ to 5.1 × 10⁻⁷ J over 0.2–60 ms steps. The
compliant-box benchmark reported momentum residuals from 8.9 × 10⁻¹⁶ to
5.1 × 10⁻¹⁵ kg·m/s; its energy residual rose from 2.4 × 10⁻¹⁰ J at 0.2 ms
to 4.4 × 10⁻² J at 60 ms. These are separate isolated fixtures, not a
conservation estimate for the production Solar System impact, which includes
gravity, active steering and material failure.

When an unrecoverable collision numerical exception does occur, `ServerLoop`
now latches a controlled authoritative pause, logs the complete interval
diagnostic, clears accumulated forces and thrust, and ignores further gameplay
intentions. It does not terminate the scheduler or continue stepping corrupted
contact state. The failing contact interval does not commit its trial body
poses. Previously completed physics substeps and synchronous material-failure
callbacks are retained, so this is a fail-closed pause rather than a full
transactional rollback. A known-good save can be loaded or the server can be
restarted after inspection. Save and overwrite requests are rejected while
faulted so the partially updated state cannot be persisted accidentally. The
detailed error includes IDs, true and
effective geometry, materials, masses, world pose/velocity/acceleration,
forces/torques, rotational state, reference-frame ancestry, contact arms,
compression, friction mode and solver work counts.

The regression validates the reported impact region and the server's pause
path. It does not establish stability for all high-warp crowded contacts,
arbitrary multi-contact failure callbacks, or every non-finite material
configuration. Milestone 10.9 remains open for manual gameplay verification.

## Local single-player projectile failure follow-up

The original paused process cannot provide its missing collision exception:
the old `{2}` logging template omitted that argument, and no durable copy of
the process log or state dump was present. The last successful snapshot alone
does not identify the later collision pair. The exact pair and exact cause of
that historical pause therefore remain unconfirmed.

A new deterministic reproduction follows the local desktop architecture:
`Main` uses the default Solar System, `InProcessTransport`, and a separately
scheduled `ServerLoop`; the regression drives that same server with nine
`FireProjectilePacket`s and no flight intention. This is not a remote-server
test. Before the numerical changes below, the production starter launcher
reproduced a budget failure involving planet body #6 and the ninth projectile
body #30. Its final trial had 0.0009974 m compression, 8.3609 m/s outward
normal speed, 4.18 × 10⁻⁸ m/s tangential speed and 1,126.16 rad/s relative
spin. The contact was classified as sticking. The spacecraft had a material
failure staged in that same uncommitted interval. This reproduction is
consistent with repeated firing in the default environment, but its state is
different from the supplied last snapshot and must not be presented as the
lost original pair.

### Confirmed defects in the new reproduction

The swept friction-event check treated a near-zero tangential velocity sign
change as an event even when the accepted contact mode was sticking. Small
sign changes in rejected RK stages are not physical sliding transitions while
static friction is holding the contact. They repeatedly cut the remaining
interval into tiny accepted segments until the segment budget expired. The
event search now localizes tangential zero crossings only for contacts whose
accepted mode is sliding. The 2,400 Hz Solar System firing regression now
reaches nine shots and continues for another simulated second without a
numerical pause.

The randomized high-spin, simultaneous-contact stress case exposed a second
adaptive-integration issue. Fixed absolute limits of 1 × 10⁻⁸ m/s and
2 × 10⁻⁸ rad/s were stricter than needed to bound the position and orientation
error over a candidate trial. Near Coulomb-friction branch changes, the
estimated local rate error sat just above those fixed limits even as the
solver reduced the trial to picoseconds. Velocity and angular-velocity error
limits now scale from the position and angle tolerances divided by trial
duration. This keeps their contribution to the candidate displacement and
rotation bounded without increasing the event budget or discarding elapsed
simulation time. The failure dump now includes minimum accepted segment
duration and the latest adaptive-error rejection (body, state component, error
and limit), making this class of exhaustion easier to distinguish from event
chatter.

The seeded 36-case stress test, including high spin, active steering, projectile
impacts and opposing simultaneous contacts, completes at the tested intervals
of 1/4,800, 1/2,400 and 1/1,200 s. The in-process server regression performs
the desktop-local handshake, fires nine rounds through the default Solar System
with no flight intention, then advances to 86.014 simulated seconds. It reports
no numerical pause in the current configuration. The current test fixes the
randomized surface spawn to a reproducible outward-facing position. The regular
desktop launcher was started, but UI automation could not activate its window;
the runtime F-key path still needs manual gameplay verification.
The separate empty-space launcher test still reaches 178.67647 rad/s after
nine shots and advances to approximately 86 simulated seconds without flight
input. Its projectile bodies have no contacts in empty space.

The historical last-successful snapshot reports nine projectiles still present
at 86.01375 s. In the current source, starter projectiles expire after 30 s
(`StarterProjectileLauncher.LIFETIME_SECONDS`), so that exact late snapshot
cannot be recreated without changing the established projectile lifetime.
The Solar System in-process test confirms that the current lifecycle removes
those rounds and still completes the 86 s run without a collision failure. This
version difference is another reason the unrecoverable historical collision
pair must remain unconfirmed.

After the error-tolerance and pending-failure changes, `benchmarkMoonShipImpact`
with 100 measured runs reported the following current solver work. The 1/2,400 s interval used
2,593 force evaluations and 3.28 ms mean CPU per step, compared with the
earlier 5,041 evaluations and 5.08 ms/step recorded above. The run counts and
warmup differed, so timing is indicative rather than a controlled A/B result.

| Physics interval | CPU ns/step | Force evaluations | Accepted segments | Rejected segments | Material failures |
| ---: | ---: | ---: | ---: | ---: | ---: |
| 1/4,800 s | 156,250 | 15 | 2 | 0 | 0 |
| 1/2,400 s | 3,281,250 | 2,593 | 131 | 90 | 1 |
| 1/1,200 s | 2,500,000 | 2,317 | 119 | 81 | 1 |
| 1/600 s | 2,500,000 | 2,570 | 140 | 93 | 1 |

### Logging, pause and interval integrity

`ServerLoop` now formats the collision exception eagerly as a complete string;
the `{2}` placeholder can no longer survive in the error message. Its
regression asserts that pair and body diagnostics reach the pause log text.
The pause is also represented in the snapshot context, so the client HUD marks
it as a numerical-failure pause rather than an ordinary 0× request.

Collision failure callbacks and material overrides stay staged until the full
physics interval commits. An aborted interval discards those staged effects
along with its trial poses. Earlier successfully committed substeps remain
authoritative; the server clears prepared forces and thrust, latches a pause,
and publishes that fault state. `CollisionFailureTransactionTest` covers the
staged callback rollback. This preserves a coherent last committed state, but
does not roll back the already committed substeps in the containing desktop
tick.

Once a non-wreck body reaches its failure limit, it stops participating in
contact resolution for the remainder of that tentative interval; its failure
state and callback still commit only if the interval succeeds. `GameSimulation`
marks spacecraft bodies as surfaces that survive failure because their
committed handler converts them to unbreakable wrecks. Those contacts continue
with the staged wreck material, preserving impact momentum and preventing a
failed ship from tunneling through the remainder of the interval. Regression
coverage includes brittle support failure, generic swept failure, starter ship
impacts at coarse and fine intervals, and later collisions with saved wrecks.

The historical exception itself is still missing, so the fixes above are
confirmed against the new launcher reproduction and seeded stress cases, not
against a reconstructed original pair. Continue to capture the complete next
failure dump before assigning a cause to that specific t = 86.014 s incident.
Milestone 10.9 remains open pending manual gameplay verification.

