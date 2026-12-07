# Resting-contact performance and stability investigation

**Branch:** experimental/rigid-physics\
**Revision observed:** 9f634be (the checked-out tree also contained pre-existing uncommitted edits)\
**Capture date:** December 7, 2026\
**Scope:** Read-only investigation. No production code, solver settings, or tests were changed or run.

## Summary

The requested desktop configuration was verified: the game ran with its in-process authoritative server at 240 updates/s, 10 physics subdivisions per update, 30 snapshots/s, and default 1x time acceleration. The player and spacecraft were assigned, and the friction/constraint telemetry confirms the craft was in persistent surface contact without input or thrust. The game was closed through its window and the process exited.

The 120-second JFR recording and complete application stderr log are retained beside this report. During the broader 5 minute 11 second game session, the reported overlap-correction burst did not reproduce. Every rate-limited slow-physics warning in the captured interval reported zero overlap corrections, zero impacts, and zero convergence failures. Consequently, this recording cannot establish the cause of the previously observed repeated penetration. It does establish that a resting contact can consume hundreds of friction solver iterations per outer update without overlap correction.

The largest overall sampled CPU hotspot was snapshot decoding on the client event thread. On the authoritative physics thread, rigid contact solving and reference-frame transformations were the main sampled work. Reference-frame transforms and immutable-list iteration also dominate estimated allocation pressure. Planet texture rendering had almost no Java execution samples in this profile.

## Capture and artifacts

The application was started without arguments, which selects the solar-system desktop game. Console configuration reported 240 updates/s, 10 subdivisions, and 30 snapshots/s. The server's default acceleration is 1x. Console output confirms assignment of player 12 and spacecraft 10. The game was left alone, without input or thrust.

JFR profile recording started at 18:07:23.542 and ran for exactly 120 seconds. It began about 96 seconds after game startup, so the overall console log also covers startup and the later clean shutdown. Java util logging wrote to stderr; stdout was empty.

- [JFR recording](C:/Users/antho/Desktop/devenv/Angellight/SpaceFlight/investigations/resting-contact-2026-12-07/resting-contact-120s.jfr) — 15,937,325 bytes
- [Console stderr log](C:/Users/antho/Desktop/devenv/Angellight/SpaceFlight/investigations/resting-contact-2026-12-07/game-stderr.log)
- [Console stdout log](C:/Users/antho/Desktop/devenv/Angellight/SpaceFlight/investigations/resting-contact-2026-12-07/game-stdout.log) — empty
- The JFR summary reports two chunks and 120 seconds duration. Runtime was Oracle GraalVM 21.0.10 on Windows.

## Ranked performance findings

Percentages from JFR execution samples describe where sampled Java stacks were observed; they are not method wall-time measurements. Inclusive stack counts overlap and must not be added together. Allocation percentages are sampled/weighted estimates.

| Rank | Area | Measured evidence | Interpretation and likely follow-up |
|---|---|---|---|
| 1 | Client snapshot parsing | Of 982 execution samples, AWT-EventQueue-0 accounts for 570 (58.0%). Pattern$Branch.match is the top sampled frame overall at 456 samples (46.44%). SerializationParser appears in 533 stacks and PacketSerializer in 570. | Client snapshot decoding is the largest total Java CPU hotspot in this in-process session. SerializationParser splits every packet with a regex at line 14 and validates each field using String.matches at line 57, which compiles a regex per call. Consider a line scanner and a direct character check or reused pattern, then benchmark parser compatibility. This work occurs on the client thread, outside the authoritative physics timing window. |
| 2 | Rigid contact solve and frame conversion | Engine-Loop accounts for 404 execution samples (41.1%). RigidContactSolver occurs in 256 stacks (63.4% of Engine-Loop samples); ReferenceFrame occurs in 133 stacks (32.9%). The solver prepares support twice and applies velocity constraints once in each contact preparation. | This is the main sampled server-side physics path. Each of 10 substeps can perform three projected constraint solves. The reported 626–687 iteration loops per warned outer update are about 21–23 loops per solve phase per substep on average, when all three phases have friction rows. The absolute acceleration residual tolerance is 1e-10. Useful next measurements are per-phase residuals and iterations by contact row; solver reuse/warm starting can be evaluated later without relaxing tolerances blindly. |
| 3 | Reference-frame and collection allocation | Estimated allocation during JFR is about 94.8 GB total (about 790 MB/s): Engine-Loop 78.0 GB (82.28%), AWT-EventQueue-0 16.8 GB (17.69%). Top allocation classes: immutable-list iterators 35.40%, ReferenceFrame.Transform 20.90%, int[] 9.35%, byte[] 8.02%. Top sites include immutable-list iteration 35.35%, ReferenceFrame.compose 9.00%, transformToAncestor 8.78%, pathToRoot 4.84%, and relativeTransform 3.60%. | This is substantial allocation churn, primarily on the physics thread. The frame path is cached as an array, but pathToRoot() returns List.of(cached) and repeated frame traversals allocate iterators and transforms. Reuse immutable cached paths and reduce temporary transform/vector creation while preserving rotating-frame velocity and acceleration terms. |
| 4 | Swept collision and convex geometry | Each captured slow warning with the four-body world reported 360 trajectory checks, 10 sweep iterations, and zero impact events. RigidCollisionDetector appears in 192 execution stacks (47.5% of Engine-Loop samples); ConvexContact projection and axis-test frames account for 18 and 14 top-frame samples respectively. ConvexContact.find is 1.63% of allocation pressure; trajectory-check counter updates are 1.55%. | Collision work is material but secondary to the constraint and transform path for this resting scene. The checks include current-state contact searches and swept pair searches, repeatedly recapturing trajectories. A future profile can separate current-state geometry, sweep sampling, and trajectory construction. This recording has no impact workload, so it does not characterize collision-heavy gameplay. |
| 5 | Allocation collection cost | JFR recorded 814 GC pauses totaling 806 ms over 120 seconds: average 0.990 ms, median 0.904 ms, P95 1.50 ms, P99 2.65 ms, maximum 8.16 ms. VM-operation view's longest operation was 8.19 ms. | GC pause time is about 0.67% of recording wall time. The high allocation rate warrants attention, but no recorded pause is long enough to account for the 99–122 ms physics outliers. Those outliers were not explained by this JFR; OS scheduling or other unmeasured contention remains possible. |
| 6 | Texture, snapshot generation, encoding | PlanetTextureRenderer appears in one execution sample (about 0.1%). SnapshotGenerator appears in one sample; SnapshotCodecs in 23 inclusive stacks. UTF-8 encoding appears in nine top-frame samples. | There is no evidence that Java-side planet texture drawing or snapshot generation/encoding is a significant CPU cost at this scene size. JFR does not provide GPU timing and Java samples do not fully measure native Java2D paint work, so this is not a graphics benchmark. |

### Physics timing and counters

ServerLoop times simulation.advance(...) plus wreck-intent cleanup, before snapshot publication. The nominal per-update budget is 4.167 ms. The warning is emitted only when a tick exceeds that budget, and is rate-limited to one warning per five seconds; these values are therefore a sparse, over-budget-only sample, not the distribution of all 240 Hz updates.

In the two-minute JFR window there were 16 such warnings:

- Physics work duration: minimum 4.178 ms, median 4.824 ms, mean 18.831 ms, maximum 121.809 ms.
- Excluding the two warnings above 20 ms, the remaining 14 averaged 5.737 ms; their maximum was 13.506 ms.
- The two large warnings were 99.170 ms at 18:08:25 and 121.809 ms at 18:09:03.
- Mean trajectory checks were 360 per warning; mean constraint and friction iteration counts were 662.3, with a maximum of 683.
- All 16 warnings reported zero overlap corrections, zero impact events, zero convergence failures, and zero search-limit hits. Each four-body warning reported 10 integration segments.

Across the full game log, all 35 slow-physics warnings also reported zero overlap corrections. This says only that no correction was present in those sampled over-budget ticks; telemetry is not recorded for every tick. The 121.809 ms warning is a measured peak among those warnings, not a measured maximum over every simulation update.

The profile contains 982 Java execution samples. Their thread split was AWT-EventQueue-0: 58.0%, Engine-Loop: 41.1%, other threads: 0.9%. Allocation pressure was even more concentrated on Engine-Loop at 82.28%. The JFR thread-load view's last emitted sample showed AWT at 6.80% user / 0.46% system and Engine-Loop at 2.24% user / 0.11% system; these are endpoint samples, not averages over the recording.

## Resting-contact and overlap stability

### Confirmed behavior in this run

After connection, warnings report four registered bodies and roughly 640–680 friction solver iteration loops per slow outer update. That is consistent with a supported spacecraft at rest. The manually observed surface-relative speed of 0.187 mm/s is far below the current 0.05 m/s static/kinetic classification threshold, so that observation describes the static-friction path, not a sliding transition. That speed was reported from the earlier gameplay observation; it was not sampled into this JFR.

The current solver runs contactsAtCurrentState, overlap correction, contact search, and support solving on each prepared substep. Within preparation it solves support forces, velocity constraints, then support forces again. The iteration counter increments once per projected Gauss-Seidel loop, not once per contact or once per solver phase. Therefore several hundred counted loops do not imply hundreds of distinct contacts.

Overlap correction telemetry increments for each contact-row correction applied, not for each outer correction pass. In this recording the correction cost was exactly zero in all logged slow ticks. The observed large correction cost is therefore a different behavior from the friction-solver cost seen here.

### Why the previously reported penetration is not explained

The default starter planet radius is 500,000 m. Detector tolerance is the larger of 1e-9 times the sum of collider sweep radii or eight coordinate ULPs. The planet-radius contribution alone is about 0.5 mm (plus the spacecraft radius contribution). At coordinate magnitudes around 1e8 m, eight double-precision ULPs are about 0.12 micrometers. If the reported 1.62 mm HUD penetration is the same geometric separation used by the detector, it is over three times the expected tolerance. Double-precision coordinate rounding alone is not a sufficient explanation for that value.

The solver's correction pass is designed to run whenever penetration exceeds this scale-aware tolerance. A repeated correction count can result when the next integration segment again leaves one or more contact rows beyond tolerance. However, the recording contains neither the penetration series nor contact normals, angular pose changes, body accelerations, support reactions, or per-substep residuals needed to determine which input caused the earlier drift. The exact symptom did not reproduce in this run, so the source cannot responsibly be assigned to contact geometry, force integration, angular motion, friction convergence, or reference-frame transforms from these data.

The startup surface point is selected with ThreadLocalRandom in GameInitializer.placePlayer; a new launch therefore does not reproduce the exact position and heading from an earlier session. It is a useful control to fix in a future reproduction, although the circular starter planet and matching radial ship heading should make the ideal contact geometry rotationally symmetric.

### Numerical and force-accounting review

The code path is structured to preserve external force and torque over collision-split motion: the advancer prepares contact reactions, integrates segments with prepared loads retained, and the temporary PreparedLoads.close() restores the pre-contact force/torque values. At the end of the segment interval, prepared loads are cleared once; GameSimulation prepares fresh spacecraft, universe, and gravity forces at the next physics substep. Forces and contact impulses use world axes, and state is committed parent-first. This is consistent with the JFR run's sustained support and provides no evidence of lost or double-applied external forces. It does not substitute for a contact-by-contact force trace in the failing setup.

The contact point and rotational terms are included in point velocity/acceleration and the effective-mass matrix. Reference-frame conversions are expensive in the profile, but no measured transform discontinuity or penetration trace links them to the earlier overlap. Likewise, this recording's zero impact events cannot test impact-event progression.

## Proposed next diagnostic pass

Before changing the solver, reproduce with a fixed surface spawn and record one row per substep containing body IDs, signed separation, detector tolerance, normal/tangent, contact point, world and local position/velocity, angular velocity, external force/torque, solved normal/tangent reactions, correction magnitude, and the force-solver residual/iteration count for each phase. Keep the existing workload counters, and distinguish pair corrections from solver passes. Comparing those values before and after the reported ~56-second onset should identify whether penetration tracks unsupported normal acceleration, orientation/contact-point drift, a frame conversion, or a friction/constraint residual.

Separately, the 99–122 ms physics outliers need wall-time correlation with host scheduling and engine-loop timing. The recorded GC and VM-operation durations do not explain them.

## Verification and limits

- Confirmed the selected branch and desktop startup settings from source and runtime logs.
- Captured exactly 120 seconds using JFR's profile recording and retained the whole process console output.
- Confirmed player assignment, surface-contact solver activity, zero input/thrust, and clean game-process exit.
- No production files were changed, no solver values were tuned, and no tests were run. This pass was an observation/profile investigation, not a code change.
- The reported overlap-correction onset and original HUD measurements remain unverified against this capture. The current data explain performance costs in a stable resting-contact interval, but do not establish the cause of the other session's overlap growth.
- JFR execution and allocation samples are statistical estimates; no GPU profile, per-update instrumentation, or deterministic replay was available.

## Source locations reviewed

- Desktop launch, in-process server, update rate, snapshot frequency, and default acceleration: [Main.java](C:/Users/antho/Desktop/devenv/Angellight/SpaceFlight/src/main/java/com/angellight/spacegame/Main.java), [ServerLoop.java](C:/Users/antho/Desktop/devenv/Angellight/SpaceFlight/src/main/java/com/angellight/spacegame/network/ServerLoop.java), and [SimulationEnvironment.java](C:/Users/antho/Desktop/devenv/Angellight/SpaceFlight/src/main/java/com/angellight/spacegame/world/SimulationEnvironment.java).
- Tick timing and slow-warning cadence: [ServerLoop.java](C:/Users/antho/Desktop/devenv/Angellight/SpaceFlight/src/main/java/com/angellight/spacegame/network/ServerLoop.java), lines 141–180 and 233–245.
- Solver constants, preparation passes, friction classification, PGS loops, overlap correction accounting, and temporary support loads: [RigidContactSolver.java](C:/Users/antho/Desktop/devenv/Angellight/SpaceFlight/src/main/java/com/angellight/spacegame/physics/RigidContactSolver.java), lines 20–30, 95–133, 161–229, 293–395, 473–560, and 658–695.
- Contact tolerance and pair searches: [RigidCollisionDetector.java](C:/Users/antho/Desktop/devenv/Angellight/SpaceFlight/src/main/java/com/angellight/spacegame/physics/RigidCollisionDetector.java), lines 180–203 and 349–355.
- Starter planet radius and randomized surface spawn: [UniverseGenerator.java](C:/Users/antho/Desktop/devenv/Angellight/SpaceFlight/src/main/java/com/angellight/spacegame/world/UniverseGenerator.java), lines 18–20, and [GameInitializer.java](C:/Users/antho/Desktop/devenv/Angellight/SpaceFlight/src/main/java/com/angellight/spacegame/GameInitializer.java), lines 94–149.
- Swept event advancement and remaining-time handling: [RigidCollisionAdvancer.java](C:/Users/antho/Desktop/devenv/Angellight/SpaceFlight/src/main/java/com/angellight/spacegame/physics/RigidCollisionAdvancer.java), lines 53–145.
- Force preparation and segmented integration: [GameSimulation.java](C:/Users/antho/Desktop/devenv/Angellight/SpaceFlight/src/main/java/com/angellight/spacegame/GameSimulation.java), lines 90–113; [PhysicsRegistry.java](C:/Users/antho/Desktop/devenv/Angellight/SpaceFlight/src/main/java/com/angellight/spacegame/physics/PhysicsRegistry.java), lines 108–138; and [PhysicalBody.java](C:/Users/antho/Desktop/devenv/Angellight/SpaceFlight/src/main/java/com/angellight/spacegame/physics/PhysicalBody.java), lines 465–489 and 611–614.
- Frozen trajectory capture and sampling: [MotionTrajectory.java](C:/Users/antho/Desktop/devenv/Angellight/SpaceFlight/src/main/java/com/angellight/spacegame/physics/MotionTrajectory.java), lines 25–50.
- Reference-frame path allocation and transform composition: [ReferenceFrame.java](C:/Users/antho/Desktop/devenv/Angellight/SpaceFlight/src/main/java/com/angellight/spacegame/physics/ReferenceFrame.java), lines 318–452.
- Client parsing and packet decode/encode: [SerializationParser.java](C:/Users/antho/Desktop/devenv/Angellight/SpaceFlight/src/main/java/com/angellight/spacegame/serialization/SerializationParser.java), lines 12–15 and 53–59, and [PacketSerializer.java](C:/Users/antho/Desktop/devenv/Angellight/SpaceFlight/src/main/java/com/angellight/spacegame/network/PacketSerializer.java), lines 33–80.
- Snapshot collection and planet rendering: [SnapshotGenerator.java](C:/Users/antho/Desktop/devenv/Angellight/SpaceFlight/src/main/java/com/angellight/spacegame/snapshot/SnapshotGenerator.java) and [PlanetTextureRenderer.java](C:/Users/antho/Desktop/devenv/Angellight/SpaceFlight/src/main/java/com/angellight/spacegame/render/PlanetTextureRenderer.java).
