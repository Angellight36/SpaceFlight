# SpaceFlight and Angellight Engine

## Architecture and developer onboarding

SpaceFlight is a 3D orbital construction sandbox. A server owns the world and accepts edits. A desktop client interprets keyboard and mouse input, draws a replica of the world, and sends requests to the server. This is true even in the single-player launcher. Angellight supplies the two ways of hosting a loop and the Swing surface. SpaceFlight implements its own construction rules, 3D camera, rasterizer, widgets, protocol, and persistence.

The book assumes fluency with Java and basic familiarity with SpaceFlight physics. Start with the server's vocabulary of operations before reading the keyboard shortcuts. That order makes it possible to distinguish a change in what the game permits from a change in how the player asks for it.

## Reading order

| Chapter | Parts | What you will learn |
| --- | --- | --- |
| [1. Projects, entry points, and lifecycle](01-application.md) | I | What ships, where each module starts, when a local world is interactive, and who closes its resources |
| [2. The gameplay backend](02-gameplay.md) | II | What a player is, every active operation, validation, permission, and headless access |
| [3. World state and physics integration](03-world.md) | III | Java state ownership, reference-frame and joint lifecycles, native stepping, and export |
| [4. Input devices and player intent](04-input.md) | IV–V | AWT acquisition, sampled state, pointer routing, contexts, and controller boundaries |
| [5. Camera mathematics and interaction](05-camera.md) | VI | How the camera holds a pivot, moves in camera axes, and follows or loses a body |
| [6. From geometry to a displayed frame](06-rendering.md) | VII–VIII | Coordinate math, CPU rasterization, lighting, real measurements, and the GPU boundary |
| [7. Picking, construction interaction, and UI](07-interaction.md) | IX–X | Pixel selection, preview and attachment operations, widget lifecycle, and feedback |
| [8. Audio](08-audio.md) | XI | Existing capabilities, playback concepts, and possible event and spatial boundaries |
| [9. Networking and snapshots](09-networking.md) | XII | From local queues or TCP frames to authoritative requests and complete client publications |
| [10. Time, scheduling, and ownership](10-time.md) | XIII | Rate and thread matrix, timing scenarios, catch-up, warp, focus, and shutdown |
| [11. Persistence](11-persistence.md) | XIV | Save payload, validation and replacement, native reconstruction, and transient state |
| [12. Nine end-to-end walkthroughs](12-walkthroughs.md) | XVI | Follow startup, camera, selection, construction, joints, flight, rotation, saves, and disconnect in source order |
| [13. Responsibilities, coupling, and decisions](13-boundaries.md) | XV, XVII–XIX | Engine/game matrix, replaceability, interaction findings, and owner decisions |
| [14. Reference manual](14-reference.md) | A–H | Diagrams, class directory, ownership and thread matrices, controls, glossary, and guided source lessons |

Jump directly to [current controls](14-reference.md#e-current-controls), [backend operation catalog](02-gameplay.md#operation-catalog), [render math](06-rendering.md#from-a-local-vertex-to-a-pixel), [thread ownership](10-time.md#thread-ownership), and [open questions](14-reference.md#h-open-questions).

## Investigation baseline

Investigation date **2026-12-26**. Canonical checkout `C:\Users\antho\Desktop\devenv\Angellight\SpaceFlight`. At entry it was clean on `experiment/construction3d` at `548fc9e8028a0d76b178517c2e244f0933033a6e`, tracking `origin/experiment/construction3d`.

| Evidence | Identity and how to read it |
| --- | --- |
| SpaceFlight | Relative links lead to the current repository and work from the IDE or GitHub. Compare against the baseline commit above when code changes. |
| Engine actually loaded | From [gradle.properties](../../gradle.properties) and the [checked-in Maven artifact directory](../../lib/repository/com/angellight/angellight-engine/engine-20b69838a00e-6e7c379e/), `com.angellight:angellight-engine:engine-20b69838a00e-6e7c379e`. Binary SHA-256 `20b69838a00e2ba6c6c15c392f26293445bf81492b69bf4bb20a9136dd194b7f`. Source SHA-256 `6e7c379e6cf1f17df96da2f536d34f1831ff226d89a2bae25cda1b7b23069c3f`. |
| Current Angellight Engine source | Separate local repository `..\Engine` on `master`, commit `6c88fb3d9b00d4231c99c218f6f171cd683661fb`. All 85 Java source entries in the pinned archive matched the 85 files under its `src/main/java` after newline normalization. Engine paths in this book are relative to that repository, and the corresponding entries in the pinned source JAR omit `src/main/java/`. The sibling checkout had an unrelated untracked file. |

[update-engine.ps1](../../update-engine.ps1) derives the artifact version from content hashes. The pin identifies the artifact pair, and its manifests supply no originating Git revision. The file comparison establishes source equivalence for this investigation. It does not establish which checkout originally produced the binary.

Production call paths and data structures determine claims about current behavior. Tests describe exercised contracts. Benchmark figures are historical measurements with their fixtures and limits. Explanatory mathematics and future options are labeled where they depart from the current implementation. The review makes no claim about how the controls feel in a human play session.

The matching production code was verified with `gradlew.bat test benchmarkClasses -Pheadless=true --console=plain`. The run passed 153 tests and skipped four. The skips were three display-dependent workflows and the filesystem symbolic-link check. Benchmark classes compiled. No new performance figures or manual play observations were collected.
