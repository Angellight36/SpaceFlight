# Serialization and reference-frame performance pass

**Branch:** `experimental/rigid-physics`

**Capture:** December 7, 2026, Windows, Oracle GraalVM 21.0.10

**Scope:** Parser and reference-frame allocation reductions; no collision-solver equations, tolerances, or iteration limits were changed.

## Summary

The direct-scanning parser benchmark was 3.5x faster by measured thread CPU time and allocated 83.6% fewer bytes per parse. The reference-frame benchmark reduced depth-8 allocation from about 3.76 KB to below the benchmark's 0.01-byte/set resolution, while reducing measured CPU time by 36%.

In the repeated desktop profile, estimated total allocation fell from about 790 MB/s to 385 MB/s. The former immutable-list iterator and `ReferenceFrame.Transform` allocation classes fell out of the top 25 allocation classes. Reference-frame inclusive execution samples fell from 133 to 45. GC pause time fell from 806 ms to 142 ms.

The full-application client parser sample count did not materially fall: parser-inclusive stacks were 533 before and 522 after. Regex matching disappeared from the hot-method list, but direct parsing and map population remain visible. More importantly, the new desktop run reproduced sustained overlap correction during resting contact. This is a stability signal requiring a deterministic follow-up; the earlier randomized surface spawn was not recorded, so this profile cannot establish that the optimization caused it.

## Capture conditions and retained artifacts

The desktop `Main` launch used its in-process authoritative server and one automatically connected local player (player 12, spacecraft 10, connection 1). The console confirms 240 updates/s, 10 physics subdivisions/tick, and 30 snapshots/s. No player input or thrust was supplied; default time acceleration remained 1x. JFR `profile` recording ran for exactly 120 seconds, from 19:13:43 to 19:15:43 local time, beginning about 113 seconds after process startup.

The optimized launch's window was found minimized immediately before the profile and was left unmodified. The simulation and AWT event thread continued running, but this makes rendering load and visual responsiveness unsuitable for a direct comparison with the earlier session. The previous surface spawn was randomized and its pose was not logged, so exact matched starting conditions were not available. The machine and GraalVM version matched the prior recording.

- [Optimized 120-second JFR](C:/Users/antho/Desktop/devenv/Angellight/SpaceFlight/investigations/rigid-physics-performance-2026-12-07/optimized-120s.jfr) — 6,955,972 bytes
- [Optimized console stderr](C:/Users/antho/Desktop/devenv/Angellight/SpaceFlight/investigations/rigid-physics-performance-2026-12-07/game-stderr.log) — application configuration, player assignment, and rate-limited physics warnings
- [Optimized console stdout](C:/Users/antho/Desktop/devenv/Angellight/SpaceFlight/investigations/rigid-physics-performance-2026-12-07/game-stdout.log) — Gradle launch and clean `BUILD SUCCESSFUL` shutdown output
- [Previous JFR](C:/Users/antho/Desktop/devenv/Angellight/SpaceFlight/investigations/resting-contact-2026-12-07/resting-contact-120s.jfr)
- [Previous console stderr](C:/Users/antho/Desktop/devenv/Angellight/SpaceFlight/investigations/resting-contact-2026-12-07/game-stderr.log)
- [Previous analysis](C:/Users/antho/Desktop/devenv/Angellight/SpaceFlight/investigations/resting-contact-2026-12-07/analysis.md)

The game was closed through its normal window-close path; the Java process and Gradle run exited cleanly. The capture recorded 735 execution samples and 33,837 object-allocation samples. The earlier capture recorded 982 execution samples.

## Measured comparison

JFR execution counts are sampled stack observations, not exact method wall time. Allocation percentages are sampled allocation weights. Thread allocation totals are JFR estimates; per-class byte values below are approximate when derived by multiplying those totals by class pressure.

| Measure | Previous profile | Optimized profile | Change / interpretation |
|---|---:|---:|---|
| Total estimated allocation | 94.8 GB / 120 s (790 MB/s) | 46.2 GB / 120 s (385 MB/s) | About 51% lower |
| Engine-Loop allocated | 78.0 GB | 42.4 GB | 45.6% lower |
| AWT-EventQueue allocated | 16.8 GB | 3.8 GB | 77.4% lower |
| `ReferenceFrame`-inclusive execution samples | 133 | 45 | 66% lower |
| `RigidContactSolver`-inclusive samples | 256 | 119 | 54% lower; contact workload differed |
| `RigidCollisionDetector`-inclusive samples | 188 | 71 | 62% lower; contact workload differed |
| `MotionTrajectory`-inclusive samples | 95 | 28 | 71% lower; the new profile nevertheless allocated many more trajectory states |
| Execution samples by thread | Engine-Loop 404 (41.1%), AWT 570 (58.0%) | Engine-Loop 171 (23.3%), AWT 560 (76.2%) | Client sample count stayed similar; physics and render conditions differed |
| Parser-inclusive AWT stacks | 533 / 570 AWT samples | 522 / 560 AWT samples | Nearly unchanged in this whole-app recording |
| Snapshot/encoding stacks | PacketSerializer 570; SnapshotCodecs 23; UTF-8 encoder 25 | PacketSerializer 556; SnapshotCodecs 21; UTF-8 encoder 10 | SnapshotGenerator was 1 sample in each; texture renderer was 1 before and 0 after |
| GC pauses | 814, total 806 ms | 171, total 142 ms | Count 79% lower; total pause time 82% lower |
| Mean / median GC pause | 0.990 / 0.904 ms | 0.829 / 0.740 ms | Slightly shorter |
| Maximum GC pause | 8.16 ms | 2.29 ms | Lower |

The largest estimated allocation classes changed from `ImmutableCollections$ListItr` (35.40%, roughly 33.6 GB), `ReferenceFrame.Transform` (20.90%, roughly 19.8 GB), `int[]` (9.35%, roughly 8.9 GB), and `byte[]` (8.02%, roughly 7.6 GB) to `MotionTrajectory.State` (49.82%, roughly 23.0 GB), `byte[]` (13.66%, roughly 6.3 GB), `ImmutableCollections$MapN` (4.17%, roughly 1.9 GB), and `Object[]` (3.58%, roughly 1.7 GB). The per-class GB figures are estimates from sample pressure multiplied by total thread allocation; they are not exact class counters.

### Parser benchmark

`benchmarkSerializationParser` parses the same 12,692-byte, 128-entity nested input for 100 iterations. It measures five trials and reports medians; the old and new runs were separate JVM executions, not a JMH benchmark.

| Median per parse | Regex implementation | Direct scanner | Change |
|---|---:|---:|---:|
| Wall time | 1,131,910 ns | 249,683 ns | 4.53x faster (77.9% lower) |
| Thread CPU time | 1,093,750 ns | 312,500 ns | 3.50x faster (71.4% lower) |
| Allocated bytes | 2,333,213 B | 381,814 B | 6.11x fewer (83.6% lower) |

The profile corroborates removal of the regex hotspot: `Pattern$Branch.match` was the top frame at 456 samples (46.44% of all samples) before and did not appear among optimized hot methods. Parser work shifted to direct `section`, `readLine`, trimming/name validation, `charAt`, and `HashMap` frames. Yet the number of stacks containing the parser class barely changed. Packet serialization/decoding stayed near one sample in every AWT sample. The isolated speedup therefore does not translate into a demonstrated whole-client CPU reduction in this capture; workload and minimized-window differences, plus sampling noise, limit that conclusion.

### Reference-frame benchmark

`benchmarkReferenceFrames` reports the median cost of querying position, velocity, and acceleration across 250,000 operations at each hierarchy depth. The benchmark uses thread CPU and allocation counters; timing varies between JVM runs.

| Depth | CPU before → after | Allocation before → after | Wall time before → after |
|---:|---:|---:|---:|
| 0 | 375 → 188 ns/set | 1,632 → 96 B/set | 369 → 151 ns/set |
| 8 | 1,375 → 875 ns/set | 3,760 → <0.01 B/set | 1,394 → 841 ns/set |

In the whole-app JFR, `ImmutableCollections$ListItr` had been 35.40% of allocation pressure and `ReferenceFrame.Transform` 20.90%; neither appears in the optimized top-25 class list. The prior allocation sites `ReferenceFrame.compose`, `transformToAncestor`, `pathToRoot`, and `relativeTransform` were among the largest sites. Afterward, `MotionTrajectory.at` was the largest site at 43.03%, while `ReferenceFrame.transformToUniverse` was 2.18% and `transformPositionFrom` 1.04%.

## Ranked remaining costs

1. **Trajectory state construction and collision sampling.** `MotionTrajectory.State` accounts for 49.82% of optimized allocation pressure (roughly 23 GB if scaled by the 46.2 GB thread allocation total); `MotionTrajectory.at(double)` is the top allocation site at 43.03%. This aligns with substantially elevated trajectory-check counts in the reproduced contact-drift run. The allocation is now a more visible target than frame transforms, but collision workload should first be measured from a deterministic stable contact.
2. **Snapshot parsing CPU.** Regex compilation and matching are gone, and isolated parsing improved strongly. The full client still has parser frames in 522 of 560 AWT samples. Direct character scanning, `DataNode`/map creation, and snapshot decoding remain the largest client-side sampled work. The JFR did not establish a practical end-to-end CPU gain for this path.
3. **Convex geometry and pair search.** `ConvexContact.find` is 5.75% of allocation pressure; `RigidCollisionWork.trajectoryCheck` is 5.57%. The optimized warning sample averaged 1,830 trajectory checks versus 360 before, so these figures describe a heavier and unstable contact workload rather than a like-for-like detector comparison.
4. **Contact solving and overlap correction.** The in-profile slow-warning sample had 13 warnings (rate-limited, so not every tick): physics duration median 5.737 ms, mean 13.237 ms, maximum 77.6 ms against a 4.167 ms budget. It averaged 349 constraint iterations and 245 overlap corrections, with 3,732 checks and 562 corrections at the maximum. Twelve warnings had corrections; none reported convergence failures or search-limit hits. Earlier in the same launch, corrections began after an initial interval with zero corrections. The previous recording's 16 in-window warnings averaged 662 iterations and had zero corrections. Different randomized surface poses and the minimized render window prevent attribution or direct timing comparison.
5. **Reference-frame transform allocations.** The targeted transform and iterator churn has been substantially reduced. Required output vectors and a small residual of frame conversion remain, but no further frame-path rewrite is justified by this profile alone.
6. **Snapshot text generation.** `SerializationBuffer` nests serialized text with `String.indent(4)`, which accounts for `StringLatin1.LinesSpliterator` allocation samples (5.57% at `next`, 4.29% at line-separator lookup). This is serialization output work, not the parser's removed regex splitting; optimize it only if an encoding-focused profile confirms material CPU or allocation cost.
7. **GC.** Pause time and frequency both fell. GC is not the leading remaining latency source; the longest observed pause was 2.29 ms, well below the 77.6 ms slow physics warning.
8. **Rendering and snapshot publication.** The optimized JFR has very few Java samples in planet texture rendering, snapshot generation, or encoding. The minimized window weakens the rendering comparison. No graphics/GPU timing or direct client latency measurement was collected.

## Resting-contact stability observation

The previous five-minute game log had zero overlap corrections in its sampled slow ticks. In this launch, player 12 and spacecraft 10 were assigned at 19:11:51; the first subsequent slow ticks had no corrections, then the first logged correction occurred at 19:12:27. During the JFR interval, 12 of 13 slow warnings had nonzero corrections, with a median of 256. There were no impacts, convergence failures, or search-limit hits.

This is not enough to assign a cause. The earlier spawn angle and starting coordinates were not recorded, and the starter surface spawn is randomized. The current sample window therefore cannot separate a changed starting contact from small floating-point differences in the in-place/fused transform formulas. The live transformation equations retain the same translation, rotation, angular-velocity, Coriolis, Euler, and centripetal terms, and the focused frame semantics/concurrency tests pass; nevertheless, the repeated correction pattern is a concrete potential numerical regression signal and should be checked with a fixed surface pose before claiming stability is unchanged. No solver math or tolerance was altered in this pass.

## Changes and compatibility

- `SerializationParser` now scans CR, LF, and CRLF-delimited ranges in the original input instead of splitting lines with regex and calling `String.matches` for every field. It preserves the existing format, ASCII field-name rule, U+0020-and-below trimming behavior, malformed-input diagnostics, packet payloads, and save format.
- `ReferenceFrame` traverses its private cached hierarchy array by index, composes into destination transforms, and uses per-thread private scratch transforms for relative/universe transforms. Reusable scratch is not exposed. The transform formulas still include the existing rotating-frame terms; callers continue receiving independent `Vec2` results.
- No collision geometry, solver mathematics, thresholds, or iteration budgets changed.

## Verification and known failures

- Focused parser and frame tests passed: `SerializationParserTest` and `ReferenceFrameTest`.
- Both isolated performance tasks completed successfully after the changes.
- Full `gradlew test`: **419 tests, 31 failures, 4 skips**. The pre-change full suite was **415 tests, 31 failures, 4 skips**; the added four tests pass, and no new failing suite appeared. Existing failures remain in `StarterCollisionTest`, `StarterProjectileLauncherTest`, `RespawnIntegrationTest`, `ServerLoopTest`, `CollisionFailureTransactionTest`, `CollisionVerificationTest`, `CompliantCollisionTest`, `MoonShipImpactRegressionTest`, `RestingSurfaceTest`, `RotationalContactTest`, `ContactOverlayTest`, and `SurfaceRenderingTest`. These continue to cover collision/material-failure behavior that has not been reimplemented and existing rendering/network regressions; their tests were retained unchanged.
- Four tests were skipped: two desktop-only UI tests, the native TCP windows integration test, and the symbolic-link storage test.
- The baseline slow-physics measurements were sparse over-budget-only warnings, not a per-tick latency histogram. The same limitation applies to this capture. No user-visible latency measurement was available, and the minimized window prevented a visual responsiveness check.

## Source locations

- Parser scanner and field validation: [SerializationParser.java](C:/Users/antho/Desktop/devenv/Angellight/SpaceFlight/src/main/java/com/angellight/spacegame/serialization/SerializationParser.java), lines 34–150.
- Cached frame arrays, relative transform scratch, and destination composition: [ReferenceFrame.java](C:/Users/antho/Desktop/devenv/Angellight/SpaceFlight/src/main/java/com/angellight/spacegame/physics/ReferenceFrame.java), lines 351–534.
- Compatibility/concurrency tests: [SerializationParserTest.java](C:/Users/antho/Desktop/devenv/Angellight/SpaceFlight/src/test/java/com/angellight/spacegame/serialization/SerializationParserTest.java) and [ReferenceFrameTest.java](C:/Users/antho/Desktop/devenv/Angellight/SpaceFlight/src/test/java/com/angellight/spacegame/physics/ReferenceFrameTest.java).
- Repeatable local measurement harnesses: [SerializationParserBenchmark.java](C:/Users/antho/Desktop/devenv/Angellight/SpaceFlight/src/benchmark/java/com/angellight/spacegame/serialization/SerializationParserBenchmark.java) and [ReferenceFrameBenchmark.java](C:/Users/antho/Desktop/devenv/Angellight/SpaceFlight/src/benchmark/java/com/angellight/spacegame/physics/ReferenceFrameBenchmark.java).

## Follow-up decision

The measured allocation reduction justifies retaining this narrow optimization pass. Further broad optimization should wait. The next useful work is a deterministic resting-contact replay that records contact geometry, pose, force, and correction counts; if that stabilizes, profile trajectory-state construction and the remaining client parse/map cost separately. The current data do not justify changes to collision tolerances or iteration limits.
