# Resting-contact deterministic reproduction

## Summary

The intermittent overlap corrections reproduce deterministically in a 60-second, zero-input surface-rest scenario at the current 240 TPS / 10 subdivision configuration. Two executions with the same seed produced identical final states and workload totals. The rotating-surface baseline first corrected an overlap at tick 11,424 (about 47.603 s); the zero-spin control completed 60 s without any correction. Similar rotating-surface cases in the universe frame and with planetary friction disabled also corrected, so this is not specific to parent-frame commits and friction is not a necessary condition.

The overlap correction is a late tolerance response. Before it begins, the detector gap drifts inward from approximately zero. The first correction occurs only after the signed gap exceeds the scale-aware 0.5 mm contact tolerance by about 8.5 nm. It moves the ship about 5.7 nm and changes its heading about 11.5 nanoradians. Across the full run, the maximum single ship pose correction was 32.4 nm. The repeated count is real, but it does not represent large pose jumps.

The evidence points to a small, rotating-contact geometry/support consistency error that accumulates while the support feature and angular reactions evolve. It rules out solver non-convergence, a HUD-only distance formula, and parent-frame conversion as the initiating explanation. The traces do not yet isolate whether the remaining source is changing contact-feature kinematics, the acceleration constraint’s treatment of a moving curved support, or discrete trajectory integration. No solver mathematics or settings were changed in this investigation.

## Reproducible setup

The reusable fixed-step setup is in [DeterministicPhysicsScenario.java](C:/Users/antho/Desktop/devenv/Angellight/SpaceFlight/src/test/java/com/angellight/spacegame/physics/DeterministicPhysicsScenario.java:16). It seeds initial-world/player spawning, then explicitly sets the ship’s surface angle, clearance, orientation, linear velocity, relative angular velocity, reference frame, planetary spin, input, TPS and subdivision count. The production default `GameInitializer.create(environment)` still uses `ThreadLocalRandom`; the seeded overload exists for repeatable setup only.

The retained runner is [RestingContactReproductionRunner.java](C:/Users/antho/Desktop/devenv/Angellight/SpaceFlight/src/test/java/com/angellight/spacegame/physics/RestingContactReproductionRunner.java:15), exposed as the Gradle task `reproduceRestingContacts`.

Primary configuration:

| Setting | Value |
| --- | ---: |
| Environment / seed | `SINGLE_PLANET` / `20261207` |
| Planet angular velocity | `2π / 86400` rad/s |
| Planet surface speed at the ship | about `36.361` m/s |
| Ship surface clearance / radial speed / relative tangential speed | `0 m` / `0 m/s` / `0 m/s` |
| Ship orientation / relative angular velocity | tangent to surface / `0 rad/s` |
| TPS / physics subdivisions / simulated duration | `240` / `10` / `60 s` |
| Time scale / player input | fixed-step `1x` / none |

The ship starts with the planet’s inherited surface velocity and angular velocity. The zero-spin, universe-frame, no-planetary-friction, different-angle, thrust, and rotation-input variants are declared beside the baseline in the same runner. `RigidContactTrace.open(path, true)` enables every-subdivision sampling for short, high-resolution traces; normal opt-in traces sample contact state on the final subdivision and always retain impact and overlap events.

Commands used:

```powershell
.\gradlew.bat --console=plain reproduceRestingContacts -PrestingSeconds=60 -PrestingOutput=investigations/resting-contact-reproduction-2026-12-07/run-01 -PrestingScenario=all
.\gradlew.bat --console=plain reproduceRestingContacts -PrestingSeconds=3 -PrestingOutput=investigations/resting-contact-reproduction-2026-12-07/all-substeps-3s -PrestingScenario=rest-angle-0 -PrestingTraceEverySubdivision=true
.\gradlew.bat --console=plain test --tests com.angellight.spacegame.physics.RestingContactDeterminismTest
```

## Reproduction results

| Scenario | First overlap correction | Total corrections | Other result |
| --- | ---: | ---: | --- |
| Resting, surface angle `0` | tick `11,424` / about `47.60 s` | `30,940` | repeated baseline runs matched exactly; no impacts or convergence failures |
| Resting, surface angle `0.37` | tick `11,430` / about `47.63 s` | `7,786` | no impacts or convergence failures |
| Resting, surface angle `1.21` | tick `11,417` / about `47.57 s` | `10,113` | no impacts or convergence failures |
| Headfirst impact, then zero thrust | none | `0` | `2` impacts in 60 s; no convergence failures |
| Headfirst, sustained inward thrust | tick `421` / about `1.75 s` | `56,586` | no convergence failures |
| Resting, rotation input | tick `7,494` / about `31.23 s` | `27,003` | no convergence failures |
| Resting, zero planetary spin | none | `0` | final detector gap approximately `0`; no impacts or convergence failures |
| Same rotating baseline in universe frame | tick `11,448` / about `47.70 s` | `8,539` | similar delayed onset; no convergence failures |
| Rotating surface, planetary friction set to zero | tick `5,200` / about `21.67 s` | `61,887` | friction is not required for the drift; no convergence failures |

The two 60-second baseline executions had the same final position, velocity, heading, angular velocity, detector gap, trajectory-check count, constraint/friction iteration counts, correction count, impact count and convergence-failure count. The identical rows are retained in `run-01/summary.csv`.

The short every-subdivision run narrows the onset. Its first measurable negative gap is about `-2.6×10⁻⁸ m` at `0.232 s`, while the contact point is still on the supporting edge. By about `0.290 s`, the solver’s contact point is near a hull-edge endpoint (`local y ≈ 0.292 m` for a 0.3 m half-span), the normal reaction is `0.2142 N`, and the tangent reaction is `-0.0860 N`. At about `1 s`, the contact point is at the opposite endpoint and the reactions have changed sign. Thus the gap begins drifting before the corner contact and long before the first correction; the later corner/torque switching accompanies and amplifies the evolving motion but is not proven to be the initial perturbation.

## Diagnostic evidence

Opt-in collection is implemented by [RigidContactTrace.java](C:/Users/antho/Desktop/devenv/Angellight/SpaceFlight/src/main/java/com/angellight/spacegame/physics/RigidContactTrace.java:12), attached through [GameSimulation.java](C:/Users/antho/Desktop/devenv/Angellight/SpaceFlight/src/main/java/com/angellight/spacegame/GameSimulation.java:45) and [RigidCollisionAdvancer.java](C:/Users/antho/Desktop/devenv/Angellight/SpaceFlight/src/main/java/com/angellight/spacegame/physics/RigidCollisionAdvancer.java:40). It writes time/tick/subdivision, body IDs, signed detector gap and tolerance, point/normal/tangent, both bodies’ poses and linear/angular velocities, external loads sampled before support reactions, solved normal/friction reactions, residuals/iterations for force, velocity and overlap phases, and pre/post integration or correction geometry. The diagnostic detector is separate and is created only when tracing is enabled. Tracing does not participate in event selection or solver decisions. I/O failures disable recording and are exposed to the caller.

Baseline measurements over 60 seconds:

| Measurement | Value |
| --- | ---: |
| Trajectory checks | `894,940` |
| Constraint iterations | `9,433,849` (`65.5` per physics subdivision on average) |
| Friction iterations | `9,433,059` |
| Contact trace rows | `14,368` (final-subdivision samples) |
| Force solve iterations per sampled phase | average `31.0`, range `14–34` |
| Velocity solve iterations per sampled row | average `3.77`, range `1–18` |
| Sampled final force residual | average `6.82×10⁻¹¹`, maximum `1.00×10⁻¹⁰ m/s²` |
| Sampled velocity residual | average `1.91×10⁻¹⁰`, maximum `1.00×10⁻⁹ m/s` |
| Convergence failures | `0` |

At the first overlap correction, the gap was `-0.00050008056 m` against a tolerance of `0.00050000058 m`. The correction changed ship position by `5.704×10⁻⁹ m` and heading by `-1.150×10⁻⁸ rad`, leaving a gap of `-0.00049999973 m`. Across the baseline trace, maximum per-event ship displacement and heading correction were `3.242×10⁻⁸ m` and `5.157×10⁻⁸ rad` respectively.

After the solver’s contact point moved to a hull corner, a representative sample at tick 1,000 had normal reaction `0.211848 N`, tangent reaction `0.087462 N`, and a contact-force torque on the ship of approximately `+0.019825 N·m`, computed from the traced reaction axes and the solver’s logged contact lever arm. At tick 10,000 the corner/reaction direction had reversed and the net contact torque was approximately `-0.019834 N·m`. Angular velocity also oscillated around the planet’s `7.272×10⁻⁵ rad/s` spin. These are finite, converged reactions; they are not evidence of an iteration failure.

The 0.5 mm tolerance is the solver’s existing scale-aware geometric tolerance. `correctOverlaps` only projects penetration beyond that allowance. The correction count therefore measures repeated crossings of the tolerance boundary, not repeated 0.5 mm pose changes.

Trace interpretation: `normal_speed_mps` is copied from the detector’s contact sample, before the velocity-constraint projection. Body linear/angular velocities are captured at the phase’s recording point, so derive a post-projection relative point speed from those state columns when needed. External force/torque columns are sampled before adding support reactions.

## Geometry and root-cause assessment

The HUD’s surface separation is not using a separate enclosing-radius estimate in this scenario. [OrbitalCalculator.surfaceSeparation](C:/Users/antho/Desktop/devenv/Angellight/SpaceFlight/src/main/java/com/angellight/spacegame/orbit/OrbitalCalculator.java:54) and [RigidCollisionDetector](C:/Users/antho/Desktop/devenv/Angellight/SpaceFlight/src/main/java/com/angellight/spacegame/physics/RigidCollisionDetector.java:406) both use [ConvexContact](C:/Users/antho/Desktop/devenv/Angellight/SpaceFlight/src/main/java/com/angellight/spacegame/physics/ConvexContact.java:16) with the body collider geometry and pose. The regression test compares the HUD snapshot value with `contactAtCurrentState` and found agreement within `1×10⁻⁷ m`. The HUD and detector consequently agree on the reported gap; the trace independently records the detector’s signed gap.

The relevant state path is [MotionTrajectory](C:/Users/antho/Desktop/devenv/Angellight/SpaceFlight/src/main/java/com/angellight/spacegame/physics/MotionTrajectory.java:10) captured and committed by [PhysicsRegistry.advancePrepared](C:/Users/antho/Desktop/devenv/Angellight/SpaceFlight/src/main/java/com/angellight/spacegame/physics/PhysicsRegistry.java:113). Persistent support rows are built in [RigidContactSolver.accelerationRows](C:/Users/antho/Desktop/devenv/Angellight/SpaceFlight/src/main/java/com/angellight/spacegame/physics/RigidContactSolver.java:569), with point acceleration in [RigidContactSolver.pointAcceleration](C:/Users/antho/Desktop/devenv/Angellight/SpaceFlight/src/main/java/com/angellight/spacegame/physics/RigidContactSolver.java:875); tolerance projection is in [RigidContactSolver.correctOverlaps](C:/Users/antho/Desktop/devenv/Angellight/SpaceFlight/src/main/java/com/angellight/spacegame/physics/RigidContactSolver.java:358).

The earliest observable change is the gap drift at about `0.23 s`, when the force and velocity phases still converge tightly. A few hundredths of a second later, the support feature migrates to an edge endpoint; the normal/friction moment arms and angular velocity then oscillate. This associates the delayed overlap with rotating-surface contact kinematics and the evolving polygon/circle support feature. The controls narrow, but do not fully identify, the underlying term:

- **Reference-frame conversion:** unlikely to be the cause. The universe-frame run shows similar drift and onset.
- **Planetary friction:** not necessary. Removing it still reproduces the drift, earlier in this configuration. Friction does add a coupled solve; the baseline averages about 31 force iterations in each force phase.
- **Solver non-convergence:** not observed. Force/velocity residuals remain small and no convergence failures occur.
- **Contact geometry:** the traced point moves from the edge interior to alternating endpoints. This is a real geometric state change in the detector output, but the trace does not prove that the selected feature or its derivative is incorrect.
- **Integration / constraint kinematics:** still unresolved. `MotionTrajectory` integrates frozen constant acceleration over each 1/2400-second subdivision, while `RigidContactSolver.accelerationRows` solves point accelerations at the current contact sample and `ConvexContact` may select a different feature on the next sample. The trace shows a small gap drift despite converged instantaneous constraints. It does not isolate whether changing-feature/curved-surface kinematics or the discrete integration of those reactions introduces that drift.
- **Numerical precision:** not established as the root. Zero spin remains stable at the same large world coordinates; the rotating and universe-frame controls drift. Precision may affect the nanometer-scale onset, but does not explain the rotation-dependent pattern by itself.

The first justified next step is a narrow geometry/kinematics experiment that compares the signed gap derivative measured by `ConvexContact` over one prepared segment with the predicted contact-point normal acceleration, while recording feature location and tangential point velocity. That would distinguish a missing moving-normal/feature term from trajectory integration error before any solver change. This investigation did not implement that correction.

## Retained artifacts

- `run-01/summary.csv` and `run-01/rest-angle-0-run-1.csv.gz`: 60-second scenario results, baseline repeatability evidence, and its detailed trace.
- `universe-frame-run/summary.csv` plus `universe-frame-run/rest-angle-0-universe-frame-run-1.csv.gz`; `zero-spin-run/summary.csv` plus `zero-spin-run/rest-zero-spin-run-1.csv.gz`; and `rotating-no-friction-run/summary.csv` plus `rotating-no-friction-run/rest-rotating-no-friction-run-1.csv.gz`: controlled comparisons and detailed traces.
- `all-substeps-3s/`: the compressed every-subdivision trace and console output around initial drift and feature transition.
- `focused-tests.log`, `full-suite.log`: verification output.
- Reusable setup and tests: [DeterministicPhysicsScenario.java](C:/Users/antho/Desktop/devenv/Angellight/SpaceFlight/src/test/java/com/angellight/spacegame/physics/DeterministicPhysicsScenario.java:16), [RestingContactDeterminismTest.java](C:/Users/antho/Desktop/devenv/Angellight/SpaceFlight/src/test/java/com/angellight/spacegame/physics/RestingContactDeterminismTest.java:25), and the runner linked above.

The retained `.csv.gz` files are standard gzip-compressed CSV. Summary CSVs and logs are plain text.

## Verification and remaining failures

The focused suite passed: 6 tests, 0 failures. The full suite completed with 425 tests, 31 failures and 4 skips. The new deterministic/trace tests passed in that run. The failures are confined to existing collision-dependent areas and the two rendering checks; this diagnostic pass did not change collision decisions or rendering. A historical branch run recorded 36 contact-dependent failures before this pass, but because there was no same-source full-suite baseline at the start of this run, the current count alone cannot prove that each individual failure predates these diagnostic edits.

Failure categories:

1. **Compliant response, soft margins, and material failure not active in the rigid path:** all 5 `CompliantCollisionTest` cases; spring-equilibrium, soft-margin, opposing-spring, brittle-material and material-publication cases in `CollisionVerificationTest`; `CollisionFailureTransactionTest`; both `MoonShipImpactRegressionTest` cases; `StarterProjectileLauncherTest.highSpeedProjectileImpactUsesMaterialFailureAndPreservesLinearMomentum`; both `RespawnIntegrationTest` cases; and collision-fault/material-failure expectations in `ServerLoopTest` and `StarterCollisionTest`.
2. **Rigid collision or resting-contact behavior still failing:** `CollisionVerificationTest` cases for glancing/simultaneous impacts, elastic/damped rebound, next-impact recomputation, a separating surface returning under load, and the compliant-region/graze checks; `RestingSurfaceTest.rotatingSurfaceRemainsBoundedAndStationaryRelativeToTheSurfaceForTenSeconds`; and all 3 `RotationalContactTest` cases. The 10-second surface test is consistent with this investigation’s measured drift. Other detector/impact failures still need their own targeted diagnosis.
3. **Unrelated rendering failures:** `ContactOverlayTest.drawsBothCutsAndTheUncompressedCircleAtLargeWorldCoordinates` and `SurfaceRenderingTest.closeZoomMatchesTrueCircleAcrossAnglesAndAstronomicalCoordinates`.

The skipped cases were desktop-window or filesystem-link tests (`CameraDesktopTest`, `InspectionDesktopTest`, `MultiplayerIntegrationTest`, and `SaveStorageTest`). Tests were preserved; none were weakened or removed.
