# Jolt construction physics measurements

The initial custom-solver comparison below remains available for historical
reference. The immediate Jolt baseline comparison, allocation and phase
measurements, frequency results and limitations are in
[Jolt 2D refinement](C:\Users\antho\Desktop\devenv\Angellight\SpaceFlight\docs\JOLT_2D_REFINEMENT.md).

## Comparison method

The same Java benchmark fixtures were run against baseline commit `8e4aa84` and
this Jolt implementation. Each result is the median per-step duration from three
repeats after ten warm-up steps, with thirty measured steps per repeat. The
baseline custom solver is single-threaded. Jolt results are shown with one worker
for direct comparison and four workers to show the configured parallel path.

The fixtures run at 240 physics steps per simulated second and omit celestial
gravity and rendering. Both versions include SpaceFlight body/connection setup
and report per-step component work. The baseline calls connection solving,
custom motion integration, impulse handling, collision response and position
correction. Jolt calls SpaceFlight-to-native synchronization, native constraints,
contact response and export. Jolt includes native boundary overhead that the
baseline has no equivalent for. This is a mechanics comparison, not a full game
tick benchmark.

Timing is machine- and JVM-specific. The short measurements are useful for
relative workload characterization, not a server-capacity guarantee.

The runs were performed on Windows 11 x64 with an Intel Core i7-11370H
(4 physical cores, 8 logical processors), 15.7 GiB of memory, GraalVM JDK
21.0.10+8.1 and Gradle 9.2.0. The configured Jolt native artifact was `ReleaseDp`.

## One-worker comparison

Times are milliseconds per substep. Speedup is baseline time divided by Jolt
time, so values below 1 indicate a Jolt slowdown for that fixture.

| Workload | Components | Custom baseline | Jolt, 1 worker | Speedup | Jolt connection error | Jolt contacts |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| Sparse | 10 | 0.126 | 0.269 | 0.47x | 0 m | 0 |
| Sparse | 100 | 0.430 | 0.871 | 0.49x | 0 m | 0 |
| Sparse | 500 | 0.736 | 2.896 | 0.25x | 0 m | 0 |
| Sparse | 1,000 | 1.064 | 3.801 | 0.28x | 0 m | 0 |
| Sparse | 5,000 | 8.903 | 15.787 | 0.56x | 0 m | 0 |
| Chain | 10 | 1.930 | 0.164 | 11.80x | 0 m | 0 |
| Chain | 100 | 702.940 | 0.567 | 1,239x | 0 m | 0 |
| Branch | 10 | 0.184 | 0.091 | 2.01x | 0 m | 0 |
| Branch | 100 | 194.192 | 0.402 | 483x | 0 m | 0 |
| Touching boxes | 10 | 0.500 | 0.254 | 1.97x | 0 m | 9 |
| Touching boxes | 100 | 14.052 | 0.737 | 19.07x | 0 m | 99 |
| Touching boxes | 500 | 61.297 | 6.161 | 9.95x | 0 m | 499 |
| Free sustained thrust | 10 | 0.098 | 0.165 | 0.60x | 0 m | 0 |
| Free sustained thrust | 100 | 0.340 | 0.649 | 0.52x | 0 m | 0 |
| Free sustained thrust | 500 | 1.006 | 2.543 | 0.40x | 0 m | 0 |
| Free sustained thrust | 1,000 | 2.102 | 3.857 | 0.55x | 0 m | 0 |
| Free sustained thrust | 5,000 | 19.947 | 20.383 | 0.98x | 0 m | 0 |
| Connected thrust and contact | 10 | 2.797 | 0.261 | 10.73x | 1.31e-8 m | 6 |
| Connected thrust and contact | 100 | 21.446 | 1.131 | 18.96x | 2.97e-8 m | 66 |

The old solver's chain and branch cost grows sharply with connected component
count. The custom 100-body chain took about 703 ms per substep in this fixture.
Jolt's one-worker result was about 0.567 ms. The touching-box test favored Jolt
by about 10–19 times at 100–500 components. Sparse and independent-thrust
fixtures were slower in Jolt with one worker, which reflects native
synchronization and interop costs where the baseline's simple integration was
already cheap.

## Four-worker Jolt results

| Workload | Components | Jolt, 1 worker | Jolt, 4 workers | Observation |
| --- | ---: | ---: | ---: | --- |
| Sparse | 5,000 | 15.787 ms | 14.233 ms | 1.11x faster with four workers, still slower than the custom baseline |
| Chain | 500 | 2.782 ms | 3.786 ms | Four-worker overhead hurt this connected workload |
| Touching boxes | 500 | 6.161 ms | 4.841 ms | 1.27x faster with four workers, contact callbacks 499 in both runs |
| Free sustained thrust | 5,000 | 20.383 ms | 17.695 ms | 1.15x faster and 1.13x faster than the custom baseline |
| Connected thrust and contact | 500 | 4.385 ms | 4.153 ms | 1.06x faster with four workers; maximum attachment error 9.58e-6 m |

More workers are not universally faster. Small scenes and independent bodies can
cost more when a worker pool is used. The normal game default is capped at four
workers and leaves at least one core unclaimed when possible. The best count for
a real host should be measured with its actual player and contact load.

## Recommendation for SpaceFlight

The measured result supports using Jolt for SpaceFlight's connected construction
and contact mechanics. Those workloads exposed severe scaling in the custom
solver, while the representative 100-body chain and branch fixtures became
sub-millisecond steps. Sparse and independent-body scenes pay measurable native
synchronization overhead. The largest one-worker slowdown in this sample was
3.94 times for 500 sparse bodies. At 10 sparse bodies, the measured increase was
0.143 ms per substep. The starter construction has three components, so its
specific performance cost was not directly measured by this benchmark.

The data shows a strong solver-cost reduction for the heavier connected cases.
It does not show a performance win for a small sparse scene. Keep the migration
experimental until desktop gameplay, long-running high-warp behavior and real
server loads are measured on target hosts. The current native artifact is Windows
x64 only. Native velocity and force APIs are float-based, and this benchmark does
not include rendering or network tick costs.

## Reproduction

On this branch:

```powershell
.\gradlew.bat benchmarkJoltPhysics --no-daemon --max-workers=2 -PbenchmarkRepeats=3 -PbenchmarkWarmupSteps=10 -PbenchmarkMeasuredSteps=30 -Pheadless=true --console=plain
```

The baseline run used the same parameters at `8e4aa84` with a temporary runner
that directly stepped `ConnectionSolver`, `PhysicsSolver` and
`RigidBodyResponseSolver`. That runner was removed after the comparison and is
not part of SpaceFlight source. The archived measurements above retain its
parameters and output summaries. Reproducing the baseline requires checking out
`8e4aa84` and restoring an equivalent direct-solver harness.
