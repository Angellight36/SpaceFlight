# Jolt refinement measurements

The report is in [Jolt 2D refinement](C:\Users\antho\Desktop\devenv\Angellight\SpaceFlight\docs\JOLT_2D_REFINEMENT.md).
The matrix and phase files contain the full measured columns. Baseline 1 uses
the original collision step count. Baseline 2 changes that count to two.
The matched JFR summaries include setup and JVM activity. The separate refined
JFR summary covers sustained thrust with 5,000 components. Memory files report
Windows process private bytes, including JVM commitment.

Run from the repository root with Python, JDK 21 and the project Gradle wrapper.
The baseline preparation requires the `a575384` Git object. It writes isolated
trees under `build/investigations` and refuses to overwrite an existing tree.
Run these commands in PowerShell.

```powershell
python investigations/jolt-refinement-2026-12-20/count_sources.py a575384
python investigations/jolt-refinement-2026-12-20/prepare_baseline.py 1
python investigations/jolt-refinement-2026-12-20/prepare_baseline.py 2
```

In each prepared tree, build and run the benchmark. Copy the resulting text
into the dated investigation directory when retaining a new measurement.

```powershell
Set-Location build/investigations/jolt-baseline-1
.\gradlew.bat :shared:jar benchmarkClasses writeRuntimeClasspath
$classpath = "build/classes/java/benchmark;$(Get-Content -Raw build/runtime-classpath.txt)".Trim()
$main = 'com.angellight.spacegame.physics.JoltRefinementBenchmark'
java -Xms512m -Xmx512m '-Dspaceflight.benchmark.label=baseline1' -cp $classpath $main matrix 3 60 120 1
java -Xms512m -Xmx512m '-Dspaceflight.benchmark.label=baseline1' '-Dspaceflight.jolt.profile=true' -cp $classpath $main matrix 3 60 120 1
java -Xms512m -Xmx512m '-Dspaceflight.benchmark.label=baseline1' -cp $classpath $main frequency 3
java -Xms512m -Xmx512m '-Dspaceflight.benchmark.label=baseline1' -cp $classpath $main memory SPARSE 1000
```

Use the second tree with label `baseline2` for the two-step control. For the
refined checkout, build `benchmarkClasses writeRuntimeClasspath` and run the
same commands with the default label. The `memory` mode launches PowerShell
to query the Java process. The frequency mode measures a separate stability
run and samples connection error and penetration every 50 ms.

The JFR summaries were generated with `-XX:StartFlightRecording` using
`settings=profile,dumponexit=true`, followed by `jfr summary` and
`jfr view allocation-by-site`, `hot-methods` and `native-methods`.
The matched recordings use `JoltPhysicsBenchmark 3 10 30`. The sustained-thrust
recording uses `JoltRefinementBenchmark single 3 60 180 1 SUSTAINED_THRUST 5000 240`.
Raw recordings and temporary builds remain under `build/` and can be regenerated.
