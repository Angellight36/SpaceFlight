# R8 regression migration

Date: 2026-12-08

Branch: `experimental/rigid-physics`

R8 removes the retired compliant collision path and reconciles tests with the
authoritative rigid advancer. Structural material properties, impact stress,
fatigue, failure events, projectile removal, collidable wrecks, authoritative
respawning, and their persistence remain active. No compliant compatibility
layer or legacy snapshot fields remain.

## Full-suite result

The exact command used before and after the migration was:

```powershell
.\gradlew.bat test --offline --no-daemon --max-workers=2 -Pheadless=false --console=plain
```

| Run | Tests | Failures | Skipped |
| --- | ---: | ---: | ---: |
| Baseline, before R8 | 465 | 9 | 1 |
| Final, 2026-12-08 | 421 | 3 | 1 |

The final suite is not green. Three physical regressions remain at their
existing assertions; none was hidden by increasing tolerances or deleting the
reproducing test. `compileBenchmarkJava` also completes successfully.

## Baseline failures and disposition

| Baseline failure | Classification and disposition |
| --- | --- |
| `GameSerializationTest.freshJvmRestoresWatermarkAndContinuesWithoutIssuingReplacementIds` | Windows command-line length prevented the child JVM from starting. The test now writes the encoded input to a file and passes the short file path. The fresh-process ID-watermark assertion remains. |
| `ServerLoopTest.collisionFaultPublishesAClientVisibleNumericalPauseAndCompleteLogText` | The test still triggered the removed compliant failure route and asserted an obsolete exception. It now creates an overlapping rigid contact with no finite effective mass and verifies the shared rigid-resolution exception, paused authoritative time, and client-visible complete log text. |
| `CollisionFailureTransactionTest.materialFailureCallbacksFromAnAbortedIntervalDoNotMutateTheCommittedState` | This tested rollback of compliant solver callbacks from an aborted force interval. That interval and callback path no longer exist. Rigid resolution failures follow the server's explicit exception/pause path; structural damage and failure publication remain covered by rigid-path integration tests. |
| Three `CollisionVerificationTest` cases: elastic/damped compliant rebound, compliant material-failure publication, and spring-supported gravity equilibrium | The spring/dashpot material model is retired. Rigid restitution and friction are exercised by `RigidCollisionResponseTest`, `RigidPersistentContactTest`, `SurfaceContactTest`, and `RestingSurfaceTest`; structural failure and publication use the damage, projectile, save/load, and networking tests below. |
| `CompliantCollisionTest.sweptFailurePersistsWithoutReplayingTheEventAfterLoad` | The assertion depended on compliant swept failure state. Rigid collision state is derived from bodies and is not serialized as a pending compliant event; structural failure persistence is covered by `StructuralPersistenceTest` and `GameSerializationTest`. |
| `MotionTrajectoryTest.observationAndDiagnosticsDoNotRunCompliantSolverForOverlappingBodies` | The removed solver side effect is no longer a valid observation contract. Read-only trajectory and collision queries remain covered by `RigidCollisionDetectorTest`; rigid advancement and work counters are covered by `RigidCollisionAdvancerTest`. |
| `RestingSurfaceTest.rotatingSurfaceRemainsBoundedAndStationaryRelativeToTheSurfaceForTenSeconds` | This remains a known deferred rotating-surface regression. It was retained without relaxing its physical thresholds; see the final results below and the existing rotating-contact investigation notes. |

## Test migration and retained coverage

The compliant-only `CollisionSolverTest`, `CollisionVerificationTest`,
`CompliantCollisionTest`, `CollisionFailureTransactionTest`, and
`RotationalContactTest` were removed with their implementation. Their
model-specific spring, damping, deformation, failed-collider, and rollback
expectations are not requirements for rigid collision response. The obsolete
`LegacyGameLoopReference` was also removed; `GameLoopSeparationTest` now compares
the shared loop with direct `GameSimulation` advancement.

Other fixtures were migrated where they represented useful current behavior:

- `PlanetShipImpactRegressionTest` now builds its overlapping production fixture
  with the rigid detector. It still checks resolved impulse, stress, damage,
  failure timing, and one-versus-100 subdivision behavior.
- `SurfaceContactTest` advances the full `GameSimulation` rigid path and retains
  strict support, friction, and liftoff assertions.
- `StarterCollisionTest` and `StructuralPersistenceTest` use current rigid
  colliders and the independent structural-damage model.
- `RestingSurfaceTest` keeps its rotating-surface reproducer and rigid contact
  cases. Its parent-rotation/free-flight case no longer uses the removed
  compliant contact path; rigid contact between moving and rotating frames is
  covered by `RigidCollisionResponseTest`.
- `GameSerializationTest` preserves its fresh-JVM watermark check while moving
  the large serialized argument into a temporary file. Structural persistence,
  wreck retention, and respawn continue to be exercised by
  `StructuralPersistenceTest` and `RespawnIntegrationTest`.
- Projectile launch, impact, authority, snapshots, and removal remain covered by
  `StarterProjectileLauncherTest`, `ProjectileIntegrationTest`, and
  `PlanetShipImpactRegressionTest`.

The current test coverage is organized around the rigid path:

| Behavior | Main coverage |
| --- | --- |
| Swept and current-state detection, overlaps, read-only queries | `RigidCollisionDetectorTest` |
| Momentum transfer, restitution, friction, angular response, simultaneous impacts | `RigidCollisionResponseTest`, `RigidCollisionAdvancerTest` |
| Persistent support, static/kinetic friction, sliding, liftoff, gravity equilibrium | `RigidPersistentContactTest`, `SurfaceContactTest`, `RestingSurfaceTest` |
| High-speed planetary impact and structural failure | `PlanetShipImpactRegressionTest` |
| Projectile launch, recoil, collision, and authoritative snapshots | `StarterProjectileLauncherTest`, `ProjectileRecoilStressTest`, `ProjectileIntegrationTest` |
| Wreck conversion, respawn, and save/load persistence | `StructuralPersistenceTest`, `RespawnIntegrationTest`, `GameSerializationTest` |
| Server pause publication and multiplayer behavior | `ServerLoopTest`, `RespawnIntegrationTest`, `ProjectileIntegrationTest` |
| Contact diagnostics and rendering | `ContactOverlayTest`, `GeometryRenderTest` |

## Remaining rigid-path failures

1. **Planet impact subdivision consistency.** In
   `PlanetShipImpactRegressionTest.highSpeedPlanetaryImpactAppliesResolvedStressAndFailsByIntegrityDepletion`,
   the 1-substep normal impulse is `216.23731845084728 N·s` and the 100-substep
   value is `216.2683801970799 N·s`. Their difference exceeds the existing
   `1e-4` relative comparison. The fixture now uses the active rigid collision
   query, and both cases still produce the expected structural failure. The
   assertion and fixture are retained for a focused follow-up.
2. **Accelerating-surface support.** After five seconds of tangential
   acceleration, `SurfaceContactTest.staticFrictionCarriesTheShipWithAnAcceleratingPlanet`
   expects the original 101 m center separation but observes
   `100.99226674437523 m` (about 7.73 mm of penetration). The test's `1e-7 m`
   tolerance is unchanged.
3. **Rotating-surface drift (deferred).** After ten seconds,
   `RestingSurfaceTest.rotatingSurfaceRemainsBoundedAndStationaryRelativeToTheSurfaceForTenSeconds`
   observes `1.2381853730249106e-4 m/s` surface-relative center speed and
   `2.1242525176649695e-4 rad/s` angular-velocity difference, above the existing
   `1e-4` bounds. This is the already deferred rotating-contact investigation;
   R8 does not expand into solver redesign.

These are retained reproductions for subsequent physics work. No collision
tolerance was loosened to obtain the recorded suite result.

## Interactive desktop smoke

On 2026-12-08, `gradlew run` started the desktop client and in-process server
with its save directory redirected to the ignored
`build/r8-smoke-saves-20261208` folder. The server completed protocol 4 handshake
and player assignment. The world, inspection panel, physics HUD, and save/load
panel rendered. The Save new action wrote a save, and Load reported that same
save loaded; the app then shut down cleanly. This checks launch and desktop
persistence wiring, not flight feel, projectile combat, or two-client play.

The short run also logged periodic slow-physics warnings, including 4.374 to
30.117 ms ticks against a 4.167 ms budget with four bodies and 648 to 686
constraint iterations. This is recorded in `TODO.md` for a longer measurement;
the short desktop run does not establish whether those overruns are repeatable.
