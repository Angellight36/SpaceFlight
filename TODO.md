# SpaceFlight TODOs

- Add rotational collision impulses, contact torque and surface friction from
  rotation. Rotational integration, screen-space mouse thrust and rotating local
  force application points are implemented; current contact response remains translation-only.
- Add swept collision detection for fast bodies; current circle contact is
  discrete. Consider broad-phase filtering when physical body counts grow.
- Define further ship setup and removal across GameState entity/player membership,
  physical registration and client visual bindings.
- Replace the manually configured starter system in `UniverseGenerator.generate`
  with procedural generation when ready; hierarchical orbital initialization is implemented.
- Replace the ship's starter square with its intended visual.
- Replace the basic celestial circles with richer visuals when needed.
- Choose final body preset values and construction-derived ship mass; units are SI.
