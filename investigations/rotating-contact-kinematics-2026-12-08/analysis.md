# Rotating surface contact kinematics

The normal acceleration row has a confirmed geometric error. Correcting the instantaneous derivative fixed the isolated cases but destabilized the full resting ship. A second candidate that kept polygon edge directions in local coordinates also failed to reduce work in the default scenario. Both experiments were reverted. The solver change is deferred in [TODO.md](C:/Users/antho/Desktop/devenv/Angellight/SpaceFlight/TODO.md).

## Prepared motion and geometric separation

The probe prepares real solver loads, freezes the two `MotionTrajectory` values, and samples the signed `ConvexContact` gap at `0`, `h` and `2h`. The second difference `(g(2h) - 2g(h) + g(0)) / h²` cancels the linear term and estimates gap acceleration. At the default `1/2400 s` segment length, `g(h)` is the gap at the prepared endpoint. Sampling `2h` extends that same frozen motion for the derivative estimate. Each fixture also uses `h/2` to see whether the estimate persists as the interval shrinks. The probe reports the endpoint predicted by the material-point normal model and both endpoint contact locations in B's local axes. [ContactKinematicsProbe.java](C:/Users/antho/Desktop/devenv/Angellight/SpaceFlight/src/test/java/com/angellight/spacegame/physics/ContactKinematicsProbe.java)

| Prepared fixture | Projected material acceleration (m/s²) | Measured gap acceleration (m/s²) | Gap change over `1/2400 s` |
| --- | ---: | ---: | ---: |
| Nonspinning circles, frictionless, inward load | ≈ 0 | 0 | 0 |
| Spinning circle, stationary initial object, frictionless, inward load | +6.9 | −1.1 | −95.49 nm |
| Spinning circle, same setup with a stationary box face | +6.9 | −1.1 | −95.49 nm |
| Rotating box face against an initially stationary circle, frictionless | ≈ 0 | −0.160 | −13.89 nm |
| Box corner moving tangentially past a circle, frictionless | ≈ 0 | +0.04489 | +3.90 nm |

The spinning support has a radius of 2 m and spins at 2 rad/s. Its surface material has 8 m/s² of inward centripetal acceleration while its geometric boundary is unchanged by spin. The existing row sees +6.9 m/s² of opening under the chosen load and supplies no normal reaction. The two centers actually close at 1.1 m/s². The box face fixture shows the same defect without circle–circle geometry. The rotating-face and corner controls produce opposite signs without switching features, and the half-step estimates agree with the full-step measurements to the shown precision for the first four rows. The corner estimate approaches 0.045 m/s² as the sample length shrinks. [Baseline output](C:/Users/antho/Desktop/devenv/Angellight/SpaceFlight/investigations/rotating-contact-kinematics-2026-12-08/baseline.txt)

The production point acceleration equation is correct for a rigid body's material point. Its projection in `accelerationRows()` is missing the motion of the geometric witnesses and the axis. For an edge, write `g = n·r − R` where `r` runs from an edge material point to the circle center and the radius is `R`. Differentiating gives `g″ = n·r″ + 2n′·r′ + n″·r`. For circle–vertex or circle–circle geometry, `g = |r| − Rsum` and the extra term is `|r′_tangent|² / |r|`. Circle centers are the geometric witnesses, so the spin of a centered circle contributes no normal centripetal term at its boundary. Witness shifts along the normal preserve the normal force lever arms. [RigidContactSolver.java](C:/Users/antho/Desktop/devenv/Angellight/SpaceFlight/src/main/java/com/angellight/spacegame/physics/RigidContactSolver.java:569), [ConvexContact.java](C:/Users/antho/Desktop/devenv/Angellight/SpaceFlight/src/main/java/com/angellight/spacegame/physics/ConvexContact.java:24)

The same measurement on the retained ship configuration shows a gap error before the sampled feature reaches the edge endpoint. At tick 70 (0.292 s), the contact travels from local Y = 0.221 m to 0.162 m along a face whose half-span is 0.300 m. The prepared material row predicts essentially zero gap change, while the geometry closes by 3.49 nm over one default subdivision. The forward second difference is −0.0577 m/s² at the default interval and −0.0402 m/s² at half that interval. This supports a missing geometric term and also shows that the local curvature varies over prepared motion. At ticks 240 and 11,400 the sampled contact stays near an endpoint and changes are much smaller. At the earliest poses the sampled gap differences are near the roughly 0.058 nm resolution of subtracting support distances around 500 km, so those samples cannot establish what starts the drift.

## Sixty-second baseline and controls

The fixed-step probe uses seed `20261207`, 240 TPS, zero thrust, no tracing, and the retained starting pose. Signed gaps are sampled once per tick. Center drift is the distance from the starting center position in the rotating planet frame. Timings are time inside simulation advance, excluding diagnostic gap and drift reads. The default row reports the median of three run means after warmup. [Baseline output](C:/Users/antho/Desktop/devenv/Angellight/SpaceFlight/investigations/rotating-contact-kinematics-2026-12-08/baseline.txt)

| Scenario | Final gap (mm) | Center drift (mm) | Corrections and onset | Constraint iterations | Trajectory checks | Segments | Mean ms/tick |
| --- | ---: | ---: | --- | ---: | ---: | ---: | ---: |
| Rotating, 5 subdivisions | −0.500 | 0.500 | 12,178 at 22.78 s | 4,787,118 | 444,178 | 72,000 | 0.095 |
| Rotating, 10 subdivisions | −0.500 | 0.500 | 31,406 at 47.60 s | 9,433,704 | 895,406 | 144,000 | 0.127 |
| Rotating, 20 subdivisions | −0.318 | 0.318 | 0 in 60 s | 18,667,385 | 1,728,000 | 288,000 | 0.345 |
| Rotating at 0.37 rad, 10 subdivisions | −0.500 | 0.500 | 7,930 at 47.58 s | 9,432,568 | 871,930 | 144,000 | 0.125 |
| Rotating in universe frame, 10 subdivisions | −0.500 | 0.500 | 8,539 at 47.70 s | 9,437,597 | 872,539 | 144,000 | 0.096 |
| Rotating, frictionless, moving with surface initially, 10 subdivisions | −0.500 | 0.500 | 61,641 at 21.67 s | 67,177,144 | 925,641 | 144,000 | 0.174 |
| Zero spin, 10 subdivisions | 0 | 0 | 0 | 4,176,000 | 864,000 | 144,000 | 0.118 |

Every baseline and control completed without an impact, convergence failure or sweep cap. The default had 9,432,910 friction iterations, a minimum sampled gap of −0.500037 mm, a final surface-relative center speed of 0.0259 mm/s, and about 2,530 corrections per simulated second after onset. The 31,406 corrections add exactly 31,406 trajectory checks above the regular 864,000 checks in these runs. They add no integration segments. The counts reproduce the [retained frame-refactor baseline](C:/Users/antho/Desktop/devenv/Angellight/SpaceFlight/investigations/reference-frame-rotation-coefficients-2026-12-07/deterministic-final/rest-angle-0/summary.csv). Faster subdivision delays tolerance crossing but still leaves inward drift and roughly doubles the iterations and segments. This sensitivity is consistent with finite-step accumulation of a geometry error and does not justify changing the gameplay subdivision count.

## Candidate results and deferral

The first candidate passed the active circle/edge or radial feature to the support row. It added the analytic gap acceleration correction from the current velocities and the chosen feature. The two spinning fixtures and the rotating-face fixture measured zero gap acceleration to the reported precision after the change. The corner estimate fell from +0.04489 to −0.000107 m/s² and halved when the sample length halved. These checks establish the local derivative for those fixtures. They do not establish that carrying its associated load through a whole segment is stable. [Candidate output](C:/Users/antho/Desktop/devenv/Angellight/SpaceFlight/investigations/rotating-contact-kinematics-2026-12-08/normal-curvature.txt)

| Default case, 10 subdivisions | Corrections | Max opening (mm) | Center drift (mm) | Impact events | Constraint iterations | Trajectory checks | Segments | Mean ms/tick |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| Baseline, same probe ordering | 31,406 | 0 | 0.500 | 0 | 9,433,704 | 895,406 | 144,000 | 0.240 |
| Analytic circle contact acceleration | 0 | 9.558 | 0.546 | 1,061 | 7,516,262 | 870,288 | 145,046 | 0.200 |
| Polygon axes from rotated local offsets | 45,521 | 0 | 0.500 | 0 | 9,412,373 | 909,521 | 144,000 | 0.226 |

Neither candidate logged convergence failures or search caps. In the first candidate the final surface-relative speed rose from 0.0259 to 8.16 mm/s. At 5 subdivisions and at the alternate surface angle the maximum openings exceeded half a meter. Removing overlap work at the expense of separation and repeated impacts fails the stability criterion. The cause of those launches remains open. A plausible mechanism is that the face correction depends on local curvature at the start of a segment and can become wrong as the witness moves or crosses onto a vertex while loads are held fixed. The rotating face term scales with the circle-to-face distance, which is large in the gameplay case. The experiment did not establish the exact launch sequence.

The second candidate avoided subtracting translated vertices to compute edge directions, preserving short edges at large offsets. It slightly delayed first correction to tick 11,512 but increased total corrections in the standard scenario. This narrows the evidence against translated edge precision as a sufficient explanation or remedy. Timing is approximate. The final baseline run used additional prepared-segment probes before those timed runs, giving more JVM warmup and a lower baseline mean. The same-order numbers are useful for context and show no acceptable stability and workload improvement together. [Same-order baseline](C:/Users/antho/Desktop/devenv/Angellight/SpaceFlight/investigations/rotating-contact-kinematics-2026-12-08/before.txt), [local geometry output](C:/Users/antho/Desktop/devenv/Angellight/SpaceFlight/investigations/rotating-contact-kinematics-2026-12-08/local-features.txt)

The remaining backlog question is how to keep support consistent with changing geometric features over a prepared segment while preserving unilateral reaction and friction on the material points. Any future candidate should use the spinning-circle controls and the existing 60-second scene to demonstrate fewer corrections without creating separation or impact churn.

## Reproduction and regression checks

Run `.\gradlew.bat --console=plain measureContactKinematics` for the retained probe. The candidate transcripts record temporary implementations. The retained code runs the baseline mechanics.

Focused verification completed 70 tests across geometry, rigid detection, rigid impact response, rigid advancement, contact incidents, deterministic and resting surfaces, trajectories, and reference frames. There were 69 passes and one existing failure in `RestingSurfaceTest.rotatingSurfaceRemainsBoundedAndStationaryRelativeToTheSurfaceForTenSeconds()`. The measured center speed was `1.2381854e-4 m/s` against `1e-4 m/s`; this matches the prior pass on `3f810db`. [Regression output](C:/Users/antho/Desktop/devenv/Angellight/SpaceFlight/investigations/rotating-contact-kinematics-2026-12-08/regression-tests.txt)
