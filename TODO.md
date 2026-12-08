# SpaceFlight TODOs

- Deferred: resolve rotating planet contact drift across migrating face and vertex
  contacts. See the rotating contact kinematics investigation for the deterministic
  probe and the support correction that produced re-impacts.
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
- Replace temporary unbreakable wrecks with material-dependent permanent
  deformation, fracture and mass- and momentum-conserving fragmentation.
- Define further ship setup and removal across GameState entity/player membership,
  physical registration and client visual bindings.
- Replace the manually configured starter system in `UniverseGenerator.generate`
  with procedural generation when ready; hierarchical orbital initialization is implemented.
- Add automatic reference-frame selection using body scale and gravitational
  influence; current parent frames are assigned explicitly during generation.
- Replace the basic celestial circles with richer visuals when needed.
- Choose final body preset values and construction-derived ship mass; units are SI.
