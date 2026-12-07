# Navigation, flight usability, and initial combat

This document retains the original navigation and combat implementation notes.
Navigation calculations consume immutable observations and do not alter reference
frames or simulation state. Current authoritative combat uses discrete rigid-impact
response; the material-failure and compliant-contact behavior described below is
historical and inactive.

## Navigation axes and measurements

The selected reference body and the axes used to display velocity are separate
choices. The inspection panel offers:

| Representation | Displayed position and velocity |
| --- | --- |
| Universe | Absolute values in universe X/Y axes; selected-target range predictions remain target-relative |
| Target universe axes | Relative to the selected body, expressed in universe X/Y axes |
| Target rotating axes | Relative values rotated into the target's current orientation |
| Target radial/tangential | Relative inertial velocity projected onto outward radial and counterclockwise tangential axes |
| Surface radial/tangential | The same projection after subtracting the target surface velocity `omega x r` |

Radial velocity is `(r dot v) / |r|`: positive means moving away from the
reference center and negative means approaching it. Closing speed is its
negative, so positive closing speed indicates approach. Tangential velocity is
`(rx * vy - ry * vx) / |r|`; positive means counterclockwise. These conventions
are display choices only. They do not assign a physical reference frame to an
entity or change orbital predictions.

When a target is available, the inspection readout shows universe inertial
velocity, target-relative inertial velocity, and target-surface-relative velocity
as separate X/Y vectors. It also shows inertial and surface-relative radial and
tangential speeds alongside the selected display convention. This makes rotation
of the reference surface explicit: `v_surface = v_ship - v_target - omega x r`.
The readout also includes center distance, surface clearance, constant-velocity
closest approach, and a possible current-surface intersection time. Surface
clearance uses the target's displayed surface radius plus the observed body's
collision bound when those measurements are available. Coincident, missing,
self, removed and invalid references produce unavailable values rather than
fabricated finite predictions.

An inspected planet renders deterministic surface marks in planet-local
coordinates. Larger, high-contrast landmarks are derived from the body's fixed
appearance seed, stay attached to its local surface, and rotate with the captured
body orientation; smaller procedural marks fill the visible surface. The orbit
overlay is an instantaneous ballistic two-body prediction from inertial relative
position and velocity. It does not include thrust, third-body gravity, or contact
support. The overlay states this and shows the current signed collider gap when
available; when that gap is near zero it warns that the displayed conic omits
support forces. A landed ship can therefore have a curved or impact-classified
ballistic projection while its actual motion remains supported by the planet.

Persistent rigid contact uses a Coulomb friction pair. Near-stationary contact
points first use static friction up to the geometric-mean static limit. Contacts
that exceed that demand, or already have visible tangential slip, use kinetic
friction opposing relative point velocity. That velocity includes the angular
motion of both the ship and a rotating or translating surface. The solver splits
at predicted slip-stop times and retries static support, so friction does not
continue through zero and reverse the ship. This remains a single-sample contact
model: it does not solve a full manifold, and one-point support can permit slow
rolling where a multi-point shape would remain fixed.

For inertial relative position `r` and velocity `v`, constant-velocity closest
approach uses `t = max(0, -(r dot v) / (v dot v))` and evaluates `|r + v*t|`.
Surface intersection solves `|r + v*t| = R` for the first nonnegative root,
where `R` is the available combined surface/collision radius. Both are short-term
linear estimates: they ignore gravity, thrust, future target motion and rotation
of the surface boundary.

The ideal braking estimate uses current inertial relative speed `s` and
spacecraft acceleration `a = maximum thrust / inertial mass`: distance is
`s^2 / (2a)` and time is `s / a`. The turning-and-braking estimate additionally
uses the spacecraft's maximum torque divided by moment of inertia, first
allowing existing angular velocity to stop and accounting for its angular
drift, then estimating a rest-to-rest turn. It assumes maximum rotational
authority, no thrust during the turn, constant acceleration during braking,
and no gravity or target acceleration. The estimate can therefore be optimistic
for the starter's coupled two-thruster arrangement. A warning is advisory only;
it never overrides pilot input. If surface-relative velocity is selected, the
braking estimate still uses inertial relative velocity because contact support
is not a controllable navigation actuator, and kinetic friction and rotational
braking are not modeled as navigation actuators.

## Interception calculations

`InterceptionCalculator` is a reusable pure calculation over position and
velocity vectors expressed in a common universe coordinate system. For a
requested time `T`, it predicts the target as `rt + vt*T`, then calculates the
spacecraft arrival velocity `(targetPredicted - shipPosition)/T` and required
initial delta-v by subtracting current ship velocity. Rendezvous additionally
reports the arrival delta-v needed to match target velocity; simple interception
does not. Its ideal feasibility estimate compares the sum of required delta-v
magnitudes with `maximumAcceleration * T`. This is a two-impulse straight-line
estimate, not an instantaneous velocity change command. It ignores gravity,
turn limits, thrust saturation during the maneuver and target acceleration.

## Camera and controls

The camera stores an angular offset from its selected orientation target.
Locking preserves the current visible orientation, and changing targets or
unlocking avoids an orientation jump. **Ctrl+primary drag** rotates the camera;
**Ctrl+Shift+primary drag** snaps the offset to 45-degree increments. The camera
captures that gesture before the fallback flight control, so camera rotation
does not also activate thrust. **R** toggles orientation lock, while **T/Y**
select the next/previous orientation target. The captured flight gesture still
uses the camera orientation sampled when the gesture began.

Press **F** to request one projectile shot. Holding the key does not repeat.
Flight intent, camera movement, time acceleration and weapon requests remain
separate client actions.

## Starter projectile and authority

The client sends `FIRE_PROJECTILE` with its assigned spacecraft ID and a
monotonic request sequence. It cannot provide projectile mass, muzzle speed,
direction, impulse, damage or cooldown. The server rejects unassigned craft,
wrecks, repeated/stale sequences and requests above the per-connection wall
rate. The launcher also enforces a 0.25 simulated-second per-craft cooldown and
a global cap of 64 active projectiles. Both TCP and in-process clients use the
same packet path. Protocol version is now 3; deploy matching client and server
builds together.

The current fixed launcher creates a 0.05 kg circular projectile with 0.03 m
radius at 300 m/s, mounted 0.15 m off the centerline and just beyond the ship's
forward support. In the controlled direct-hit fixture, 150 m/s did not cross
the starter ship's failure limit while 300 m/s did; this is an initial gameplay
value, not a realistic ballistic calibration. The projectile inherits spacecraft translation and angular
point velocity. An equal and opposite impulse for the relative muzzle ejection
velocity is applied at the mount, including recoil torque. The initial shot
creates projectile mass without removing it from an ammunition store or
accounting for that store's momentum, mass distribution or energy. This is an
explicit temporary abstraction, not a closed-system conservation claim.

Projectiles use the normal physical body and collision registries, appear in
remote snapshots with a persistent ID, serialize with game state, and expire
after 30 simulated seconds. Lifetime expiry removes mass and energy from the
simulation; it is a temporary resource bound, not a conservative physical
process. Starter rounds are rigid and unbreakable. A sufficiently energetic
impact can exceed spacecraft material deformation limits; a failed ship becomes
an uncontrollable but collidable wreck under the existing failure behavior.

## Combat test environment

Select the optional environment without editing initialization code:

```powershell
.\run.ps1 -GameArguments '--environment=combat-test'
# Or: .\gradlew.bat run --args="--environment=combat-test"
```

It creates three stationary starter spacecraft targets at practical distances
around the origin. The player starts at a randomized unoccupied point 3–8 m
from the center and faces outward. Respawn uses the same existing authoritative
player lifecycle and retains prior wrecks. This environment is a navigation and
projectile test scene, not an NPC or progression system.

## Verification and performance

Automated tests cover navigation axis transforms and signs, rotating-surface
velocity, constant-velocity predictions, braking warnings and angular stopping
drift, interception/rendezvous math, camera lock/target changes and input
routing, projectile mount position and point velocity, linear/angular recoil,
save/load, snapshots, expiry, cap enforcement, server packet authorization,
in-process firing and a high-speed projectile impact that causes a target ship
to become a collidable wreck. The prior production Moon/spacecraft rotating
impact regression remains in the suite and is also exercised by
`benchmarkMoonShipImpact`.

`benchmarkProjectileLoad` runs without rendering at the normal 240 outer updates
per second and 10 physics subdivisions. It compares sparse empty-space worlds
with 16, 64 and 128 projectile bodies. The 128-body case is an experimental
stress measurement above the launcher's 64-body runtime cap. The current
pairwise contact broad phase means cost grows substantially with projectile
count; read the measured values below as local microbenchmark data, not a server
capacity guarantee.

| Active projectile bodies | Median wall time per update | Median simulation-thread CPU per update | CPU per simulated second |
| ---: | ---: | ---: | ---: |
| 16 | 0.225 ms | 0.195 ms | 46.9 ms |
| 64 (runtime cap) | 0.785 ms | 0.781 ms | 187.5 ms |
| 128 (stress only) | 3.054 ms | 2.930 ms | 703.1 ms |

These are medians of five 240-update samples after warmup on the development
workstation. They include 10 physics subdivisions and pairwise broad-phase
screening, but no rendering or network work. The benchmark command is
`./gradlew benchmarkProjectileLoad -PprojectileCounts=16,64,128 -PprojectileUpdates=240 -PprojectileRepeats=5`.
The measured 64-body cap consumes about 19% of the 4.167 ms desktop/server tick
budget by itself in this sparse setup. The 128-body stress case takes about
73% of that budget. Dense contact and additional entity types add cost, so the
cap is a resource bound rather than a guarantee of 240 TPS.

For the production Solar System Moon/starter-ship impact fixture,
`benchmarkMoonShipImpact -PimpactRepeats=30` completed at intervals from
0.208 ms through 1.667 ms. The 0.208 ms trial stayed below the failure boundary
and averaged 0.281 ms wall time with 15 force evaluations and 20 trajectory
checks. The three intervals that crossed material failure averaged 2.77–4.59 ms
wall time per collision interval, used 3,654–5,041 force evaluations and
2,024–2,687 trajectory checks, and accepted 221–275 segments (139–197 rejected
refinements). All completed without the earlier event/refinement budget crash.
Collision cost varies non-monotonically with interval size because event
localization and adaptive refinement take different paths; these short samples
are not a real-time server capacity guarantee.

Final desktop-enabled verification ran 361 test cases with zero failures and
zero errors; one symbolic-link security test was skipped because Windows denied
symlink creation to the test process. `assemble` and `benchmarkClasses` both
completed successfully. The automated TCP integration test now fires from one
of two clients and confirms the resulting persistent projectile appears in the
same authoritative snapshot received by both clients.

Remote two-client combat, physical mouse feel and sustained high-warp contact
behavior still require live gameplay checks. Milestone 10.9 remains open until
those checks are completed.
