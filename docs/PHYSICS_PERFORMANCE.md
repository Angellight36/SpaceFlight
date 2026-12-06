# Milestone 10.9: surface contacts and server load

## Confirmed causes and corrections

The dedicated entry point `ServerMain` retained a separate `SUBSTEPS = 1000`
constant. `Main` already used `ServerLoop.DEFAULT_PHYSICS_SUBSTEPS = 10`.
`server/run.ps1` did not override subdivisions, and deployment copied the
dedicated entry point unchanged. This source-level configuration split explains
the old deployed default; the remote process and its command line were not
inspected or changed during this task.

Both gameplay entry points now use `ServerLoop.configuredPhysicsSubsteps()`:
10 unless `-Dspaceflight.physicsSubsteps=N` supplies a positive integer. The
remote launcher accepts `-PhysicsSubsteps` and the optional `PhysicsSubsteps`
entry in `server.psd1`. An omitted value delegates to Java's shared default.
Startup logging and F3's pong telemetry show subdivisions **per tick**, including
while paused, separately from executed substeps per second. Existing explicit
constructor overrides remain valid. The standalone headless runner deliberately
retains its independently configured 100-step default and `--substeps` option.
Scale/contact/orbit benchmarks explicitly vary subdivisions; the network probe
uses the shared setting and accepts `-PphysicsSubsteps=N`.

### Hierarchical state writeback

There was a physical state error in both contact and screened free-flight
writeback. Contact positions/velocities were converted into a parent's old axes,
then the parent heading changed, moving the already advanced child a second
time. Screened free flight ordered final positions by parent depth but did not
restore inertial velocities/accelerations after that heading change. A body
motionless in the universe could gain velocity merely because its coordinate
parent rotated.

`ContactInterval.advance()` now captures the final inertial state and applies
each parent's complete pose and derivatives before reexpressing children.
`PhysicsRegistry.updatePositions()` similarly restores the captured inertial
velocity and acceleration after the parent pose advances. Constraint-only
writeback applies parent angular velocity before child linear velocity.
This changes coordinate bookkeeping, not the integration formula or attachment
rules. Regression tests compare parented and universe-frame contact motion and
exercise a stationary child with a rotating parent, in reversed registry order.

### Conservative sweep work

Rotation was expensive even with friction disabled. A short JFR recording found
most sampled game frames inside convex shape construction, axis/vertex tests,
and `ContactInterval.advanceToDepth()`. The conservative closing-speed bound
counted about 36 m/s of orbital surface translation even when the gap barely
changed. Its 256-scan continuation repeatedly returned tiny intervals, causing
more contact-force evaluations, searches and trajectory recalculations.

The search now uses a common frame rotating at the initial line-of-centers
rate. This preserves signed separation and does not modify body motion. For
constant search-frame rate Ω and prepared quadratic relative trajectory,

```
r(t) = r0 + v0*t + a0*t*t/2
q'(t) = R(-Ω*t) * (v0 - Ω*J*r0 + (a0 - Ω*J*v0)*t - Ω*J*a0*t*t/2)
```

Taking the sum of term magnitudes over the horizon gives a conservative bound.
Polygon/offset-circle surface speeds add their angular rate relative to Ω and
their angular acceleration bound. Centered circles need no rotational radius.
At zero separation Ω is zero. This cancels common surface motion in the search
while retaining bounds for acceleration, rotation, impacts and remaining motion.
No interval is discarded when a scan cap is reached; the old safe continuation
and explicit event/refinement failure remain available.

### Adaptive friction estimates

The full RK4 trial used stopping horizon `h`, while its two half-step estimates
used `h/2`. Friction demand includes `-contactTangentSpeed/horizon`, so the
estimates were integrating different force laws. The half-step correction was
stronger, and the difference could be mistaken for truncation error near rest.
All RK stages in an attempted interval now share its stopping horizon. Rejected
trials still refine normally; static/kinetic coefficients, effective mass,
rotational lever arms, equal/opposite forces and rigid limits are preserved.

## Measurements

Collected on the local Windows development machine with GraalVM JDK 21.0.10.
These runs use the actual `GameSimulation` and starter hull/materials at 240
updates per simulated second. The benchmark isolates physics from scheduling,
snapshot publication, rendering and sockets. Reported `physics_capacity_tps`
is throughput capacity, **not scheduled server TPS**. CPU readings use the
simulation thread clock; zero in very short trials means below timer resolution.

### Short before/after comparison

Each row measures 12 ticks following two warmup ticks. These short timings are
JIT/GC sensitive; work counts are stronger evidence than precise speedup ratios.
The baseline places ships in universe coordinates. The corrected run uses the
actual planet-parented configuration; frame-equivalence tests protect the
comparison, but the extra frame conversion cost makes timings conservative.

| Scene, one subdivision | Baseline ms/tick | Corrected ms/tick | Baseline checks / corrected checks over 12 ticks |
| --- | ---: | ---: | ---: |
| Sparse, 1 ship | 0.033 | 0.041 | 0 / 0 |
| Rotating, no friction, 1 ship | 7.351 | 0.232 | 181,843 / 186 |
| Rotating, friction, 1 ship | 6.558 | 0.087 | 182,113 / 90 |
| Rotating, friction, 4 ships | 25.286 | 0.447 | 729,650 / 772 |
| Rotating, friction, 8 ships | 76.802 | 1.488 | 1,470,500 / 3,756 |
| 8 surface wrecks plus 1 flying ship | 74.796 | 1.858 | 1,476,980 / 4,692 |

All six scenes were tested at 1, 10, 100 and 1,000 subdivisions with 1, 4 and 8
surface ships/wrecks where applicable. The complete matrix is retained beside
this report in [the measurements CSV](benchmarks/milestone-10.9-contacts.csv).
At 1,000 subdivisions, global force preparation, frame conversions
and whole-registry integration still dominate. The corrected solver does not
make that configuration inexpensive: eight rotating ships still took hundreds
of milliseconds per tick. That is why fixing the dedicated default is necessary
as well as fixing contact search.

### Ten simulated seconds, one subdivision

These are 2,400 measured ticks per row, after the same two warmup ticks.

| Scene | 1 ship ms/tick | 4 ships ms/tick | 8 ships ms/tick |
| --- | ---: | ---: | ---: |
| Sparse flight | 0.013 | 0.031 | 0.045 |
| Static planet, no friction | 0.130 | 1.108 | 1.825 |
| Static planet, friction | 0.020 | 0.346 | 0.920 |
| Rotating planet, no friction | 0.179 | 1.722 | 5.175 |
| Rotating planet, friction | 0.153 | 0.578 | 1.383 |
| Surface wrecks plus one flying ship | 0.101 | 0.564 | 1.659 |

For rotating friction contacts, simulation-thread CPU cost was 25.0, 115.6 and
306.3 ms per simulated second at 1/4/8 ships. At eight ships, p95 physics time
was 2.30 ms and the largest sampled tick was 5.20 ms. There were zero sweep-cap
continuations and zero accepted geometric separations/recontacts. The eight-ship
case accepted 16,476 numerical segments and rejected 17,027, with 387,409 force
evaluations. Remaining cost is adaptive convex contact evaluation across the
whole candidate group, not a hidden fixed local stepping frequency.

An independent post-fix JFR run collected 209 execution samples. The most common
first game frames were convex axis tests (32), `ConvexContact.find` (29), contact
construction (24), convex edge tests (23) and force evaluation (20). Position
frame conversion was the first game frame in three samples. This small profile
supports convex geometry/adaptive trial work as the remaining local bottleneck;
it is not a precise CPU percentage attribution.

The one-ship rotating-friction trial sampled 18 static/kinetic mode changes in
208,274 force evaluations (66 kinetic trials). These counters include rejected
RK trials and are not claims of 18 accepted sliding events. Four/eight-ship
trials stayed in the static branch throughout. Constraint iterations were zero
in these compliant rest fixtures because no rigid deformation limit was reached.
Counters remain available for hard-contact workloads through `collisionWork()`.

### Stability and subdivision choice

The initial uncompressed ship settles into compliant support; its approximately
1.2 mm/s peak normal speed is an initial settling transient. After ten simulated
seconds, rotating-friction relative speed was approximately 5.08 µm/s for one
ship and 0.21 µm/s for eight. Maximum spin error relative to the planet was
1.27e-5 rad/s for one ship and 9.63e-7 rad/s for eight. At **10 subdivisions**,
the one-ship maximum spin error fell to 1.08e-7 rad/s and final relative speed
to 3.44e-8 m/s; physics averaged 0.773 ms/tick, p95 2.02 ms.

This residual small rocking is timestep-sensitive under the representative-point
convex model and its absolute angular error floor. It is not proven physically
exact equilibrium. Do not claim all angular variation has been eliminated.
The bounded ten-second regression verifies no millimeter-scale drift, failure,
runaway sweep work or large angular jitter. No body is attached, velocity-clamped,
or excluded from contact; friction remains active and liftoff tests still apply.

A body stationary relative to a rotating surface has nonzero inward inertial
centripetal acceleration. Its gravity and normal force mostly cancel. Small
residual force direction and a force sample taken before integration should not
be read as a contact-corrected velocity difference. The hierarchy bug was a
real motion error; near-zero diagnostic-vector direction alone is not proof of
one. Current force samples retain their existing phase/time semantics.

Thirty simulated seconds of Solar System motion compared with 1,000 subdivisions
gave maximum position/velocity differences of 1.45 mm / 9.69e-8 m/s at one
subdivision, and 0.154 mm / 8.05e-9 m/s at ten. Relative energy drift was around
1e-15; normalized momentum error around 1e-15. Very fine subdivisions accumulated
more roundoff, so the reference is a numerical comparison, not exact truth.
At 1,000x acceleration, one 4.167-second global interval differed by 0.200 m
from the 1,000-step reference; ten subdivisions differed by 0.0199 m. External
forces remain held between global boundaries. A future elapsed-time/force-change
criterion is preferable to permanently multiplying all ordinary ticks by 1,000,
but no new global adaptive stepping policy is implemented here.

**Keep 10 as the ordinary gameplay default for now.** One is useful for experiments
and is far cheaper, but its residual angular-contact variation is greater.
Long high-warp surface contacts and remote multi-player load remain acceptance
work for 10.9. No automatic acceleration cap was added.

## Energy, momentum and instrumentation limits

The controlled impact suite still preserves equal/opposite momentum. Undamped
radial rebound had energy residual below 1.82e-13 J, damped rebound below
6.62e-14 J, and rotation-only impacts below 4.10e-12 J. The existing coarse-step
compliant-box limitation remains: residual 2.44e-10 J at 0.2 ms, 6.51e-8 J at
1 ms, 1.66e-5 J at 8 ms and 0.0444 J at 60 ms. The change does not remove that
known approximation error. Starter planetary rotational energy is so large
that a zero absolute energy residual cannot validate tiny contact energy losses.

`ContactBenchmark` formerly mixed `getPositionRef()`/`getVelocityRef()` from
different parent frames in its momentum/energy calculations. It now uses
inertial getters and initializes a starter ship with the correct surface spin
and translation. Its starter speed reading is ground-relative. The corrected
world-space momentum check and controlled small-mass energy fixtures should be
used instead of interpreting the old mixed-frame readings as a physics failure.

The corrected starter momentum residual was 7.11e-15 to 2.56e-13 kg·m/s across
the measured intervals. The transform microbenchmark measured approximately
1.03 µs per position/velocity/acceleration set at depth zero and 2.94 µs at depth
eight. Frame conversion remains much cheaper than a runaway sweep, but repeating
it throughout 1,000 whole-universe subdivisions is still expensive.

## Gameplay and connection findings

* Respawn was fixed at x=400, under the expanded inspection panel at ordinary
  desktop widths. Its drawing/hit bounds now follow the viewport's right edge.
  An expanded-panel regression verifies the button sends respawn and no thrust.
* `completeHandshake()` compared the dispatch time with the challenge deadline.
  A valid response received before the deadline could be rejected after a long
  simulation tick. It now compares the server transport's complete-frame receipt
  timestamp. Delayed-dispatch and ordinary expiry tests cover both cases.
* A passive client status reports connection verification/failure and warns after
  two seconds without a new authoritative publication. Local camera/UI movement
  therefore cannot silently imply that simulation is advancing. A fresh snapshot,
  including paused publications, clears the warning.
* Slow authoritative physics ticks log their duration, budget, subdivision/body
  counts, checks, accepted/rejected trials and sweep continuations, at most once
  per five seconds. Solver failures are still explicit; unresolved time is never
  skipped to manufacture responsiveness.

Existing server assignment/respawn tests retain player identity, reject duplicate
or unauthorized respawns, keep collidable wrecks, and verify save/load. Additional
coverage advances an independently thrusting airborne ship while a previous
wreck remains on the rotating surface. These demonstrate the local paths; they
do not prove the exact cause of every reported remote symptom.

The scheduled loopback TCP probe reached 237.7–240.9 server TPS and approximately
30 snapshots/s in its final steady windows using the shared 10-step setting.
Physics averaged 0.639–0.698 ms/tick in the last windows. Initial JIT/catch-up
windows ranged much more widely, and the off-screen client only painted about
33–44 FPS near the end. Median application RTT was 6.23 ms, input-to-snapshot
22.26 ms, and input-to-paint 56.46 ms (p95 102.95 ms). These are measured local
end-to-end results, not remote-host predictions or physics-only capacity claims.

The equivalent in-process probe settled at 238.4–241.9 TPS and about 30
snapshots/s. Its last physics averages were 0.60–0.83 ms/tick; median RTT,
input-to-snapshot and input-to-paint were 4.97, 19.04 and 54.48 ms. Both paths
completed the handshake, applied changing pilot commands, delivered snapshots
and shut down cleanly. Cold startup and Java2D/text-codec work still caused
individual tick/frame budget misses.

## Reproduction and remaining verification

```
gradlew.bat benchmarkRestingContacts --args="12"
gradlew.bat benchmarkRestingContacts --args="2400 1"
gradlew.bat benchmarkRestingContacts --args="2400 10 rotating-friction 1"
gradlew.bat benchmarkRestingContacts --args="2400 1 rotating-friction 8" -PcontactProfile
gradlew.bat benchmarkOrbitalTimesteps --args="30 1000"
gradlew.bat benchmarkContacts --args="2"
gradlew.bat benchmarkReferenceFrames
gradlew.bat probeNetworkLatency --args="local-tcp 8"
gradlew.bat test assemble benchmarkClasses -Pheadless=false
```

Contact arguments are ticks, optional subdivision count, optional scene, and
optional surface ship count (1, 4 or 8). Omitting a subdivision count runs
1/10/100/1,000. Wreck scenes add one separate airborne ship. Optional JFR records
to `build/contact-profile.jfr`; profiling timings should not be compared directly
with uninstrumented runs. Benchmark capacity excludes render/network/scheduler
cost. Remote TCP, extended GUI landings and sustained high-warp verification
remain outstanding. Milestone 10.9 remains open.

Final verification: 328 desktop-enabled tests, zero failures, one platform
symbolic-link skip; assembly and benchmark compilation succeeded. PowerShell
syntax parsing and isolated launcher `-Check` runs verified explicit and PSD1
subdivision overrides without binding a port or contacting the remote host.
