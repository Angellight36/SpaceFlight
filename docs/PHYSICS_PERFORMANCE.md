# Rigid physics performance measurements

Performance results from the former compliant contact implementation are not
measurements of the current runtime. The old `ContactBenchmark` and its force
evaluation counters were removed with that implementation.

## Current benchmark entry points

The benchmark source set can be checked with:

```powershell
.\gradlew.bat compileBenchmarkJava --offline --no-daemon --max-workers=2 -Pheadless=false --console=plain
```

Current benchmark entry points exercise the production rigid simulation:

- `SimulationScaleBenchmark` measures sparse and resting scenes across body
  counts and physics subdivisions.
- `RestingContactBenchmark` measures stationary, moving, rotating, frictional,
  and wreck surface scenes.
- `MoonShipImpactBenchmark` measures the production Moon and starter spacecraft
  impact at several interval sizes.

These tools report local simulation time and `RigidCollisionAdvancer.Work`
counters. `GameSimulation.rigidCollisionWork()` exposes the latest update's
trajectory checks, sweep iterations, impact events, constraint and friction
iterations, overlap corrections, convergence failures, search-limit hits, and
integrated segments. A completed measurement is evidence for that fixture and
machine only; it does not establish server capacity or replace a live gameplay
check.

## Verification boundaries

The R8 test suite covers impact response, persistent support, damage, projectiles,
serialization, respawning, and networking. `TODO.md` tracks longer high-warp,
dense-contact, rotating-surface, and remote multiplayer checks that need separate
gameplay verification.
