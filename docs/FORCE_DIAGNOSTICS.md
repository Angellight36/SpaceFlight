# Force and acceleration inspection

State/simulation ownership is described in [the architecture notes](STATE_AND_SIMULATION.md).
The Engine adapter owns these observations; authoritative `GameState` contains no
snapshots or diagnostic cache, and `GameSimulation` only exposes an optional
once-per-batch preparation observation boundary.

Current rigid-impact advancement applies instantaneous normal impulses and does not
add contact forces to the prepared-force sample. Contact-related material, compression
and impulse output described in the historical sections below belongs to the inactive
compliant solver and is not produced by the current runtime.

## Inspection panel

The custom `InspectionPanel` selects the observed and reference bodies. **Show
force breakdown** opens the scrollable readout. **Copy readout** copies the full
text. The optional force breakdown refreshes at 10 Hz by default, configurable
from 0.1 to 60 Hz in real elapsed time. Tests and tools can configure the same
model through `EntityInspection`. Inspection selection is independent of the
controlled ship and camera target.

Every gravitational source lists:

- Actual force on the observed body and on the reference, in N.
- Their individual force/mass accelerations, in m/s².
- Differential acceleration `a_observed - a_reference`.
- Both components and magnitude for each vector.
- Signed radial, tangential and velocity-aligned components of the difference.

Here “actual force” identifies which body's force is being described; the gravity
values are **reconstructed**, not recorded historical per-source measurements.
All values use six digits after the decimal in scientific notation, so small
perturbations remain visible rather than rounding to `0.0000`.

The moon's acceleration of the ship appears under `REFERENCE_GRAVITY`. The ship's
gravity on the moon appears under `OBSERVED_BACKREACTION`: subtracting the moon's
response is also part of their central two-body acceleration. Planet/star/other
sources appear under `EXTERNAL_GRAVITY`. For each external source, the reference's
acceleration is subtracted separately. The large absolute planetary acceleration
of both bodies is therefore not confused with its smaller differential effect.

The overview separates central gravity, external gravity, their sum, noncentral
acceleration including applied forces, and the recorded total before rigid impulses.
Propulsion is the force actually prepared for the controlled ship, wherever that
ship appears in the selection. Other applied force is an aggregate residual
after subtracting reconstructed gravity and known propulsion. It can include
roundoff and does not identify individual unknown force producers.

## Signs, kinetic energy and degenerate directions

Axes remain universe-aligned. The radial unit vector points from reference to
observed body: positive radial acceleration is outward. Positive tangential
acceleration is counterclockwise, a 90° rotation of that radial unit vector;
for clockwise motion it points against the prograde tangent. Velocity alignment
uses the actual relative velocity regardless of orbit direction.

Positive velocity-aligned acceleration increases relative kinetic energy; negative
decreases it. For relative speed `v`, specific kinetic-energy rate from a row is
`v * a_along_velocity`. Central gravity naturally exchanges kinetic and potential
energy on an eccentric orbit. A positive central velocity-aligned value alone is
not evidence of changing two-body orbital energy. For constant masses, the
noncentral acceleration is the relevant perturbation when investigating changes
to osculating two-body energy; these readouts do not prove which source caused a
historical periapsis/apoapsis change.

Universe has zero reference force/acceleration. There is no radial/orbital tangent
about an assigned central body, so those projections show `N/A`; velocity alignment
can still describe universe-relative speed. Self-reference gives zero relative
vectors with undefined directions. Coincident centers have no radial/tangent
direction and their pair's gravity is skipped, exactly as in the simulation.
Zero relative velocity has no velocity-aligned direction. Geometric radial/tangent
axes can still describe a radial or otherwise unsupported two-body trajectory;
they do not imply that the orbital predictor has valid orbital elements.

## Sampling and provenance

The existing physics HUD retains the total force just before the final substep
consumes it, while position/velocity snapshots describe the completed outer
update. Subtracting gravity reconstructed from that later position would introduce
a small time mismatch into an “other force” residual.

`SnapshotGenerator.capturePreparedForces` therefore retains a `ForceSampleSnapshot`
alongside each existing sample. It freezes inertial/gravitational mass, position,
velocity, total prepared force/torque, known propulsion and simulation sample
time. This happens **once per outer update**, at the existing final-substep
sampling boundary. Intermediate substeps perform no diagnostic source logging.
The one-argument compatibility overload has time zero and no identified
propulsion; the game uses the overload supplying the player, force and time.

On demand, `ForceDiagnostics` reconstructs source gravity using these matching
inputs. Force/mass totals, residuals and projection axes all use the same phase.
No per-source forces are recorded. If a complete matching preparation sample is
unavailable, such as the initial publication before any integration, gravity is
reconstructed from the ordinary published state and recorded totals/applied-force
residuals are marked unavailable.

`ForceBreakdownSnapshot` is independently immutable, carries its own context and
sample time, and defensively copies its contribution list. It is not attached
as a stale component to a newer `EntitySnapshot`. Between refreshes the ordinary
HUD/orbit can be newer than the breakdown. The panel prints both its sample time
and its own publication time/update number. A paused control command can change
`ShipSnapshot` without changing the force sample; it is not presented as applied
propulsion until physics actually prepares it.

Source gravity is tagged `RECONSTRUCTED`, prepared totals/propulsion `RECORDED`,
and other/noncentral residuals `INFERRED_RESIDUAL`. All accelerations are derived
with the sampled **inertial** mass. Gravity exclusively uses captured
**gravitational** masses, including zero and negative values.

## Architecture and cost boundaries

- `GravitySolver.calculateForce` is the shared scalar/vector-output kernel. Its
  mass validation, zero-mass skip, coincident skip and normalization match the
  original solver; no distance cutoff or softening was added. Integration still
  applies equal/opposite forces once per unordered pair. A reusable output vector
  replaces its previous temporary vector chain without changing operation order.
- `ForceDiagnostics` queries that kernel only for the selected observed/reference
  pair against registered sources. It preserves registry ordering, including mass
  multiplication and summation order, for agreement with recorded preparation.
  Work is O(N), at most `2 * (N - 1)` pair checks, never a new all-pairs solve.
- `EntityInspection` owns the optional `ForceDiagnosticsCache`. Unchanged
  publications reuse results. New publications respect the wall-clock deadline;
  selection, enable and refresh-rate changes invalidate immediately. Disabling
  the breakdown performs zero diagnostic gravity calculations.
- `InspectionPanel` reformats text when the cached diagnostic object changes.
  The registry routes input to the custom controls, and the readout preserves its
  scroll offset across refreshes when it still fits. The HUD and orbital overlay
  continue reading one shared inspection observation per paint.
- Matching sample inputs add two immutable position/velocity vectors and scalar
  fields per body at the existing outer sampling boundary, even while hidden.
  State remains O(N) and no history is accumulated. This fixed metadata overhead
  is common to both enabled and disabled benchmark modes.

No Engine changes, collision changes, new physical forces, orbital stabilization,
integration/timestep changes or time-acceleration changes are part of this work.

## Verification and measured overhead

```powershell
# Full tests, including actual Swing popup/input/focus/cleanup checks.
.\gradlew.bat test assemble -Pheadless=false --console=plain

# Headless physics and UI-image tests, excluding the two real-window smoke tests.
.\gradlew.bat test --console=plain

# Rendering-free measurement; does not require launching the game window.
.\gradlew.bat diagnosticBenchmark --console=plain

# Longer trials if needed; defaults are 2400 updates and five repetitions.
.\gradlew.bat diagnosticBenchmark -PbenchmarkFrames=4800 -PbenchmarkRepeats=7 --console=plain
```

The full desktop-enabled suite passed **150 tests, zero failures and zero skips**
on 2026-12-01. Coverage includes individual source forces, different inertial and
gravitational masses, negative/zero gravitational mass, tiny external differential
acceleration at large coordinates, exact cancellation, radial/tangent/velocity
projections, Universe/self/coincident/zero-speed cases, sampling-phase alignment,
immutability, reference-ship propulsion, throttle/invalidation, and paused input.
Simulation state compares exactly with diagnostics enabled and disabled across
all four startup environments. Five hundred numerical comparisons preserve the original
gravity expression's double-bit results. Panel and widget tests exercise
expansion, selection, diagnostic refresh, scrolling, and input isolation.
The desktop launcher test verifies that the panel and HUD paint together.

The following is the initial force-diagnostics benchmark, before the subsequent
state/simulation separation; rerun the command above to measure the current build.
Benchmark sample: Windows 11, Intel i7-11370H, JVM 21.0.10 amd64, 1,000 physics
substeps per outer update, nominal 240 updates/s and diagnostic refresh 10 Hz.
Five trials rotate the order of disabled/enabled/text modes after warmup. Each
2,400-update enabled trial performed **100 diagnostic refreshes**, compared with
zero while disabled. Current-thread CPU time excludes other threads; wall time
includes scheduling/GC delays. Initialization, Swing layout and rasterization
are excluded. Formatting mode includes the same text formatter used by the UI.

| Mode | Median CPU µs/outer update | Median wall µs/outer update |
| --- | ---: | ---: |
| Disabled | 494.791 | 515.804 |
| Enabled, reconstruction/cache | 481.770 | 487.403 |
| Enabled, reconstruction/cache + text | 507.812 | 520.822 |

The observed CPU deltas were −2.63% and +2.63%. They are not evidence that numerical
diagnostics speed up physics: background variation, JIT/GC and the coarse Windows
CPU timer exceed the tiny direct reconstruction cost. Do not interpret these
pipeline percentages as a precise incremental overhead estimate.

Repeated isolated batches give a clearer estimate of the direct work:

| Registered bodies | Pair checks/refresh | Reconstruction CPU µs/refresh | Text formatting CPU µs/refresh |
| --- | ---: | ---: | ---: |
| 4 | 6 | 1.640 | 120.192 |
| 64 | 126 | 8.645 | 593.750 |
| 256 | 510 | 30.571 | 2625.000 |

At 10 Hz, the four-body direct work is about **1.22 ms of CPU per real second**,
or **5.08 µs amortized per outer update** at 240 Hz. Formatting dominates; the
numerical reconstruction alone is about 0.0164 ms/s. These measurements are local,
not a frame-rate guarantee. Large readouts have additional Swing layout/painting
cost not represented here, and increasing refresh rate increases diagnostic cost.
The benchmark source lives in `src/benchmark`, with no benchmark dependencies or
classes added to the game runtime distribution. Raw logs can be saved under
`build/reports` without adding generated output to source control.

## Remaining limitations

The active force sample contains external prepared loads before rigid response.
The current runtime does not publish impact impulses in the force diagnostics. The
impulse changes velocity and angular velocity directly; it is not measured as a force
or converted from position correction.

The other-force residual cannot identify unknown individual force generators and
may contain floating-point addition/subtraction error. Reconstruction assumes
sampled gravitational masses represent the force pass; arbitrary side effects
inside custom mass getters cannot be replayed from a snapshot. Very small
differences below the precision of two nearly identical double accelerations can
still cancel numerically; scientific formatting prevents display rounding, not
loss below machine resolution. There is no historical force recorder or integrated
perturbation/energy budget. Use this as instantaneous evidence while observing an
orbit, not as proof of the cause of an earlier change in predicted apsides.
