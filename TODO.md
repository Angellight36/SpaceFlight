# SpaceFlight TODOs

- TODO [MODULARIZATION] Add Java module descriptors after Angellight Engine
  publishes a stable module name; see `docs/MODULARIZATION.md`.
- TODO [DAMAGE-REWORK] Review which Jolt contact observations should feed
  structural damage. The migration currently does not export persistent contact
  loads or detailed impact events to the damage system.
- Measure full-tick desktop and two-client server cost with representative player
  counts. The direct benchmark in `docs/PHYSICS_PERFORMANCE.md` excludes gravity,
  rendering and networking.
- Verify long-duration, high-warp construction motion and construction travel
  across multiple celestial scales. Jolt currently has one fixed-origin physics
  world per `GameState`, with no region partition or cross-space transfer.
- Validate Jolt's native float-based velocity, force and shape APIs at the game's
  largest intended orbital and construction scales. World positions and constraint
  pivots use the Dp `RVec3` API.
- Add construction persistence when a durable component and connection format is
  defined. Worlds containing constructions currently reject saving.
- Replace the manually configured starter system in `UniverseGenerator.generate`
  with procedural generation when ready. Hierarchical orbital initialization is
  implemented.
- Add automatic reference-frame selection using body scale and gravitational
  influence. Current parent frames are assigned explicitly during generation.
- Replace the basic celestial circles with richer visuals when needed.
- Choose final body preset values and construction-derived ship mass. Units are SI.
- Investigate potential projectile energy and momentum accounting in a separate
  combat-physics pass.
- Investigate heading PID recovery at high angular velocities in a separate
  flight-controller pass.
