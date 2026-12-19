# SpaceFlight TODOs

- TODO [MODULARIZATION] Add Java module descriptors after Angellight Engine
  publishes a stable module name; see `docs/MODULARIZATION.md`.
- TODO [DAMAGE-REWORK] Rework the damage system and review what collision
  results should feed it. Search Java sources for the same marker to find
  the calculation, event, persistence, diagnostic, and regression code.
- Deferred: resolve rotating planet contact drift across migrating face and vertex
  contacts. See the rotating contact kinematics investigation for the deterministic
  probe and the support correction that produced re-impacts.
- Investigate rigid impact impulse variation across one versus 100 physics
  subdivisions in `PlanetShipImpactRegressionTest` (about 1.44e-4 relative error
  against its existing 1e-4 bound).
- Fix the approximately 7.73 mm penetration after five seconds of static support
  on an accelerating surface in `SurfaceContactTest` without relaxing its 1e-7 m
  separation assertion.
- Measure the periodic slow-physics warnings seen in the 2026-12-08 desktop smoke:
  4.4-30.1 ms ticks against a 4.167 ms budget with four bodies and 648-686
  constraint iterations. Confirm whether this repeats outside the short GUI run.
- Add independent compound contact parts and full contact manifolds when
  spacecraft construction needs them.
- Investigate potential projectile energy and momentum accounting in a separate
  combat-physics pass; this rigid-contact work leaves projectile behavior unchanged.
- Investigate heading PID recovery at high angular velocities in a separate
  flight-controller pass; this rigid-contact work leaves controller behavior unchanged.
- Tune the experimental starter materials in play and verify longer
  high-acceleration and larger dense-contact runs.
- Validate the 10-substep desktop default in longer high-warp and dense-contact
  gameplay sessions; automated tests and short benchmarks do not cover every load.
- Recheck residual microradian-per-second rocking and adaptive angular-error
  tolerances before making one global interval the ordinary gameplay default.
- Recheck live 240 Hz server TPS across remote ship/contact counts after tuning;
  automated local measurements do not replace a longer multiplayer test.
- Verify camera Ctrl-drag, navigation readability and projectile impacts in a
  real two-client TCP session, including sustained combat during contact-heavy play.
- Extend structural failure consequences with persistent deformation, fracture,
  and mass- and momentum-conserving fragmentation.
- Add construction persistence when a durable component and connection format is
  defined. Worlds containing constructions currently reject saving.
- Replace the manually configured starter system in `UniverseGenerator.generate`
  with procedural generation when ready; hierarchical orbital initialization is implemented.
- Add automatic reference-frame selection using body scale and gravitational
  influence; current parent frames are assigned explicitly during generation.
- Replace the basic celestial circles with richer visuals when needed.
- Choose final body preset values and construction-derived ship mass; units are SI.
