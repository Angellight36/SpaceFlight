# Reference-frame rotation coefficient correction

Date: 2026-12-07
Branch: `experimental/rigid-physics`

## Finding and historical basis

The reconstruction was unnecessary. `Angle2D` already stored cosine and sine coefficients and exposed `rotate(Vec2)` and `inverseRotate(Vec2)` before the reference-frame implementation was introduced. The first `ReferenceFrame` implementation in commit `cf1dbdd` instead stored orientation as radians, extracted `Angle2D.getTheta()`, and passed the resulting scalar through a private `rotate(Vec2, double)` that called `Math.cos` and `Math.sin`. That private helper used `Math.fma` for the component sums.

The later allocation optimization in `a6194c8` replaced per-call transform records with thread-local mutable transforms, but retained radians as the transform orientation and continued to rebuild rotation coefficients in composition and conversion paths. The commit documents allocation work, not a numerical reason for the trig reconstruction. I found no comment, test, or commit rationale establishing that reconstruction was intentional.

**Reasoning that can be established:** fused multiply-add was used to evaluate the rotated vector components, and radians made additive orientation accumulation and existing scalar APIs convenient. Neither requires throwing away coefficients that are already available.

**Best guess, not proven:** the scalar-only `Transform` was chosen for implementation convenience, and the private helper preserved the FMA arithmetic while bypassing `Angle2D`'s existing rotation API. The code history does not establish the author's intent. FMA was not a reason to recalculate sine and cosine; it can be shared by the coefficient-based rotation methods.

The relevant history is visible in `cf1dbdd` and `a6194c8`; neither contains a rationale for keeping the coefficients out of `Transform`.

## Changes made

- `Angle2D` now copies and composes another `Angle2D` directly from its stored coefficients. Its component rotation and inverse-rotation methods use `Math.fma`, and the existing vector methods delegate to those shared operations.
- `ReferenceFrame.Transform` now stores its rotation as an `Angle2D` coefficient pair and composes those pairs directly through the cached frame path. It no longer stores a radian orientation or reconstructs trigonometric coefficients during transform composition.
- Scalar orientation APIs calculate radians only when requested. They sum the local wrapped `Angle2D` values along the cached frame path, preserving the existing unwrapped accumulated-radian behavior. Snapshot `State` still carries a scalar angle because that public snapshot representation is radian-based.
- `PhysicalBody.getHeading()` and `setHeading(Angle2D)` now transform through coefficients instead of extracting a heading angle and rebuilding coefficients.
- The production search found one other direct `Angle2D` to scalar conversion in `Geometry.transform(Angle2D)`. `CompoundGeometry.Part` stores a radian `double` used by its existing geometry and serialization APIs, so changing that boundary would alter the data model. Other reviewed trig sites consume scalar angles from snapshots, geometry records, controls, or future-motion trajectories; they do not have an `Angle2D` coefficient pair available to reuse.

The mutable coefficient pairs inside `Transform` remain confined to the existing `ThreadLocal<TransformScratch>`. No transform object or intermediate vector was added per call. A scratch instance now owns one `Angle2D` per transform destination, which is a one-time allocation per thread.

Implementation locations: [Angle2D.java](C:\Users\antho\Desktop\devenv\Angellight\SpaceFlight\src\main\java\com\angellight\spacegame\math\Angle2D.java:77), [PhysicalBody.java](C:\Users\antho\Desktop\devenv\Angellight\SpaceFlight\src\main\java\com\angellight\spacegame\physics\PhysicalBody.java:202), and [ReferenceFrame.java](C:\Users\antho\Desktop\devenv\Angellight\SpaceFlight\src\main\java\com\angellight\spacegame\physics\ReferenceFrame.java:341). The coefficient-only composition and scalar-angle boundary are in [ReferenceFrame.java](C:\Users\antho\Desktop\devenv\Angellight\SpaceFlight\src\main\java\com\angellight\spacegame\physics\ReferenceFrame.java:458) and [ReferenceFrame.java](C:\Users\antho\Desktop\devenv\Angellight\SpaceFlight\src\main\java\com\angellight\spacegame\physics\ReferenceFrame.java:495).

## Benchmark comparison

I ran the existing `benchmarkReferenceFrames` task before and after the change with its default 250,000 iterations and three measured trials per depth. Each row reports that task's median. The complete outputs are retained in [benchmark-before.txt](C:\Users\antho\Desktop\devenv\Angellight\SpaceFlight\investigations\reference-frame-rotation-coefficients-2026-12-07\benchmark-before.txt) and [benchmark-after.txt](C:\Users\antho\Desktop\devenv\Angellight\SpaceFlight\investigations\reference-frame-rotation-coefficients-2026-12-07\benchmark-after.txt).

| Depth | Wall time before → after (ns/set) | CPU time before → after (ns/set) | Allocated bytes before → after (bytes/set) |
| ---: | ---: | ---: | ---: |
| 0 | 273.04 → 240.87 | 187.50 → 250.00 | 96.01 → 96.01 |
| 1 | 418.19 → 236.71 | 375.00 → 250.00 | 96.01 → 3.16 |
| 2 | 418.30 → 298.07 | 437.50 → 312.50 | 96.01 → 3.16 |
| 3 | 428.51 → 299.09 | 437.50 → 312.50 | 3.16 → 3.16 |
| 4 | 474.95 → 300.53 | 500.00 → 312.50 | 0.01 → 0.01 |
| 5 | 548.64 → 344.41 | 562.50 → 375.00 | 0.01 → 0.01 |
| 6 | 1,080.67 → 375.79 | 1,000.00 → 375.00 | 0.01 → 0.01 |
| 7 | 688.50 → 374.30 | 687.50 → 375.00 | 0.01 → 0.01 |
| 8 | 852.18 → 428.83 | 812.50 → 375.00 | 0.01 → 0.01 |

At depths 1–8, measured wall time fell by about 29–65% and CPU time by about 29–63% in this run. Depth 0 is too small to interpret confidently: wall time fell, while the CPU timer moved by one 62.5 ns measurement step. The recorded allocations at depths 1–2 also fell from about 96 bytes per set to about 3 bytes; deeper paths were already near zero in the baseline. The allocation figures are thread-allocation estimates from a short microbenchmark and should be treated as approximate. These measurements indicate that the direct-coefficient path is beneficial, but they are not a general JFR profile and do not isolate the contribution of FMA from removal of trigonometric reconstruction.

## Mathematical and contact verification

The following focused test groups passed after the final change:

- `Angle2DTest`
- `ReferenceFrameTest`
- `MotionTrajectoryTest`
- `RestingContactDeterminismTest`

That run passed 29 tests. The new math tests cover coefficient copying/composition and forward/inverse component rotations. Reference-frame tests cover nested heading conversion and confirm that scalar orientation APIs retain accumulated radians beyond one revolution.

I also ran 60 simulated seconds at 240 ticks/s, 10 subdivisions, 1x time, seed `20261207`, with no input or thrust. The rest-at-zero-angle scenario was repeated twice; both runs produced identical final values. Outputs are retained in `deterministic-final/`.

| Scenario | First overlap-correction tick | Trajectory checks | Overlap corrections | Result |
| --- | ---: | ---: | ---: | --- |
| Rest angle 0, parented frame | 11,424 | 895,406 | 31,406 | Two runs identical |
| Rest angle 0, universe frame | 11,448 | 872,539 | 8,539 | Continued through 60 s |
| Zero-spin rest | None | 864,000 | 0 | Continued through 60 s |

The prior deterministic baseline in [run-01/summary.csv](C:\Users\antho\Desktop\devenv\Angellight\SpaceFlight\investigations\resting-contact-reproduction-2026-12-07\run-01\summary.csv) began correcting the parented zero-angle contact at the same tick, 11,424, with 30,940 corrections. The current run has 466 more corrections (about 1.5%) over 60 seconds, while the final detector gap differs by about `4.0e-10 m`. The final position differs by about `1.4e-6 m`; final linear velocity differs by about `2.4e-4 m/s` in vector magnitude. This is not bitwise trajectory preservation: changing the operation order and using FMA changes low-order arithmetic, which accumulates in the contact simulation. The onset, bounded gap, lack of impacts, and lack of convergence failures remain consistent. The universe-frame correction counts match the retained baseline exactly, and zero-spin remains correction-free.

`RestingSurfaceTest` ran separately: seven of eight tests passed. Its rotating-surface test still misses the existing `1e-4 m/s` threshold. I checked the committed pre-refactor code (`243ba07`) in a detached worktree; it also fails that assertion, with center speed `2.3914e-4 m/s` and angular delta `-4.1027e-4 rad/s`. The current code reports `1.2382e-4 m/s` and `2.1243e-4 rad/s`, closer to the assertion but still above its threshold. I left the test and physics settings unchanged; this remains a contact-solver limitation rather than a regression from the coefficient refactor.

## Remaining boundaries

- `Angle2D.setAngle(double)` and `addAngle(double)` still call sine and cosine because their inputs provide only radians.
- `ReferenceFrame.State`, serialized geometry parts, collision snapshots, and motion trajectories still expose scalar radians. Their trig operations remain at those scalar interfaces; replacing those representations would be a separate API or serialization change.
- Direct coefficient composition normalizes using the existing `Angle2D` squared-length threshold of `1e-12`. The regression tests and deterministic contact runs found no invalid coefficients or loss of simulation progression.
- No full test suite or broad performance profile was run; verification stayed within the mathematical, frame, trajectory, contact, and existing benchmark scope requested here.
