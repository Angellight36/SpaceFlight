# R7 structural damage review evidence

This directory was created before R7.4 implementation edits to preserve the independent review and its reproductions.

The complete report is in [review.md](C:/Users/antho/Desktop/devenv/Angellight/SpaceFlight/investigations/r7-structural-damage-correctness-2026-12-08/review.md). It came from the independent, read-only Codex review titled “Review R7 structural damage” (thread 01a256f4-4d7a-79d3-9e3f-b480cdcf141d). The review examined commits 91bc56f, 0ea3e8c, and cc519e2, comparing the pre-R7 b555f7f snapshot.

This folder preserves the probe sources, exact captured output, snapshot fixtures, and legacy-save fixtures. The sources are [R7Probe.java](C:/Users/antho/Desktop/devenv/Angellight/SpaceFlight/investigations/r7-structural-damage-correctness-2026-12-08/R7Probe.java), [R7LoadProbe.java](C:/Users/antho/Desktop/devenv/Angellight/SpaceFlight/investigations/r7-structural-damage-correctness-2026-12-08/R7LoadProbe.java), [R7CompatibilityProbe.java](C:/Users/antho/Desktop/devenv/Angellight/SpaceFlight/investigations/r7-structural-damage-correctness-2026-12-08/R7CompatibilityProbe.java), and [ProjectileRegressionProbe.java](C:/Users/antho/Desktop/devenv/Angellight/SpaceFlight/investigations/r7-structural-damage-correctness-2026-12-08/ProjectileRegressionProbe.java). [r7-probe-results.txt](C:/Users/antho/Desktop/devenv/Angellight/SpaceFlight/investigations/r7-structural-damage-correctness-2026-12-08/r7-probe-results.txt) contains the exact review run output. [SHA256SUMS.txt](C:/Users/antho/Desktop/devenv/Angellight/SpaceFlight/investigations/r7-structural-damage-correctness-2026-12-08/SHA256SUMS.txt) records the copied evidence hashes.

The corrected high-speed planet reproduction and its quantitative result are in [planetary-impact.md](C:/Users/antho/Desktop/devenv/Angellight/SpaceFlight/investigations/r7-structural-damage-correctness-2026-12-08/planetary-impact.md).

The full R7.4 finding map, tolerances, final test results, and unresolved failures are in [r7.4-completion.md](C:/Users/antho/Desktop/devenv/Angellight/SpaceFlight/investigations/r7-structural-damage-correctness-2026-12-08/r7.4-completion.md).

## Re-running the probes

Run [replay-probes.ps1](C:/Users/antho/Desktop/devenv/Angellight/SpaceFlight/investigations/r7-structural-damage-correctness-2026-12-08/replay-probes.ps1). It builds the main and test classpaths, compiles the probe sources, then runs the mechanics, fatigue, projectile, snapshot, and legacy-save probes. Temporary classes, Gradle helper files, and JVM diagnostics go under build/investigations/r7-structural-damage-review/. Add the Online switch if the local Gradle cache lacks the pinned dependencies.

The pre-fix source snapshots can be recreated from Git commits cc519e2 and b555f7f. This folder retains probe sources and fixtures without copying compiled classes or full source archives.
