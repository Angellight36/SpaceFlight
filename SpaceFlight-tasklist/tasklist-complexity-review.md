# SpaceFlight tasklist complexity and validity review

**Status update (2026-12-08):** This is a read-only snapshot from 2026-12-07.
R8 has since removed the compliant collision implementation. See `R8` and `R8.1`
in `spaceflight-progress.json` and the R8 regression migration note for current
status; older recommendations below are historical findings.

**Review date:** 2026-12-07 | **Branch:** experimental/rigid-physics | **HEAD:** b7ef8b3, Route celestial snapshots through textured rendering
**Scope:** Read-only investigation of all 215 entries in the current tasklist; this report is the only file created by this review.

## Executive assessment

The tasklist contains 215 entries: 91 marked done and 124 open. It is useful as a history and idea inventory, but it is not yet a reliable execution queue. Several task descriptions appear in multiple sections, some “done” items describe behavior that the rigid branch has intentionally disabled, and two current implementation results are still marked open. The main actionable work remains rigid solver stability and gameplay reproduction. Several performance and architecture entries are conditional investigations rather than justified implementation work.

The most important status reconciliation findings are:

- **R6.4, B22:** active rigid work counters are exposed by GameSimulation and printed in ServerLoop slow-physics warnings; the counters include trajectory checks, sweep iterations, impacts, constraint/friction iterations, overlap corrections, convergence failures, search limits and integration segments. R6.4 appears implemented in the current working tree and should be verified against a live warning before its flag is changed. B22 duplicates it.
- **R6.5:** the celestial dispatch fix is in HEAD b7ef8b3. SnapshotPresentation now chooses BodyRenderable for celestial snapshots even when a VisualSnapshot is present; the end-to-end Frame test verifies visible bands and heading rotation. Its tasklist flag is stale.
- **R6.3 remains a real risk:** the rigid advancer refuses to step past known candidates and throws on event-budget exhaustion, which is safer than unchecked advancement. A difficult contact can still surface as an exception and stop authoritative advancement. This is not equivalent to stable recovery.
- **R8.1's recorded suite result is stale:** the most recent full suite run in this workspace completed 415 tests with 31 failures and 4 skips. The failures spanned rigid/legacy physics, networking, combat and two rendering tests. That run preceded this read-only review; tests were not rerun here.
- **Reference-frame work is overrepresented:** RF1–RF8 overlap substantially with A, B, C and F entries. ReferenceFrame already supports common-ancestor transforms; further frame work should name the missing behavior or measured error before changing architecture.
- **Keep legacy collision entries as historical records:** the compliant solver remains available as reference but is not the active GameSimulation advancement path. Do not count old compliant tests as requirements for restoring that solver.

The worktree was already dirty during the review, including the tasklist JSON and many Java files. Findings describe the visible working tree plus the committed HEAD noted above; they do not claim that all observations are reproducible from a clean checkout. No source code, tests, tasklist flags or scripts were edited.

## Rating scale and evidence

Complexity is a rough single-experienced-engineer estimate for the listed scope, including focused tests but not prolonged manual playtesting. For done items it estimates the original scope; for open items it estimates remaining scope. It is not a schedule commitment.

| Level | Approximate effort | Typical shape |
|---|---:|---|
| XS | under 0.5 day | Naming, one small documentation correction |
| S | 0.5–2 days | Narrow cleanup or focused test-backed change |
| M | 2–5 days | Several classes, integration or moderate investigation |
| L | 1–2 weeks | Cross-cutting change with regression coverage |
| XL | 2–6 weeks | Solver, major feature or broad compatibility work |
| XXL | over 6 weeks | Multi-epic design/build/verification effort |

Validity labels mean:

- **Complete / historical:** the listed milestone is recorded done and matches the architecture at the time; this does not certify current branch health.
- **Valid / open:** the unresolved need is supported by current code, tests, stated limitations or an explicit gameplay goal.
- **Conditional:** useful only if profiling, product direction or another prerequisite justifies it.
- **Partial / stale flag:** current code covers all or a material part of the item, but the tasklist still marks it open or its wording no longer matches the code.
- **Duplicate / consolidate:** the concern is real, but substantially repeated elsewhere.
- **Historical / superseded:** retain for traceability; do not execute as current work.
- **Too broad:** valid direction, but lacks exit criteria and should be split before scheduling.

Evidence reviewed includes the active simulation and collision classes, the reference-frame implementation, renderer dispatch, tasklist progress and root TODO. Useful entry points are [GameSimulation.java](C:\Users\antho\Desktop\devenv\Angellight\SpaceFlight\src\main\java\com\angellight\spacegame\GameSimulation.java), [RigidCollisionAdvancer.java](C:\Users\antho\Desktop\devenv\Angellight\SpaceFlight\src\main\java\com\angellight\spacegame\physics\RigidCollisionAdvancer.java), [RigidContactSolver.java](C:\Users\antho\Desktop\devenv\Angellight\SpaceFlight\src\main\java\com\angellight\spacegame\physics\RigidContactSolver.java), [ReferenceFrame.java](C:\Users\antho\Desktop\devenv\Angellight\SpaceFlight\src\main\java\com\angellight\spacegame\physics\ReferenceFrame.java), [SnapshotPresentation.java](C:\Users\antho\Desktop\devenv\Angellight\SpaceFlight\src\main\java\com\angellight\spacegame\render\SnapshotPresentation.java), [ServerLoop.java](C:\Users\antho\Desktop\devenv\Angellight\SpaceFlight\src\main\java\com\angellight\spacegame\network\ServerLoop.java), [GameState.java](C:\Users\antho\Desktop\devenv\Angellight\SpaceFlight\src\main\java\com\angellight\spacegame\GameState.java), [TODO.md](C:\Users\antho\Desktop\devenv\Angellight\SpaceFlight\TODO.md) and [spaceflight-progress.json](C:\Users\antho\Desktop\devenv\Angellight\SpaceFlight\SpaceFlight-tasklist\spaceflight-progress.json).

## Detailed review

### Development roadmap

| ID | Item | Complexity | Validity | Pros | Cons / caveats |
|---|---|---:|---|---|---|
| 1 | Core simulation architecture | M | Complete / historical | Separated authoritative advancement from UI and scheduling | More boundaries mean state ownership must stay explicit |
| 2 | Serialization | L | Complete / historical | Enables persistence and stable entity identities | Codec compatibility and reference ordering remain long-term costs |
| 3 | Execution cleanup | S | Complete / historical | Removes incidental loop layers | Future wrappers should be justified by real scheduling needs |
| 4 | Backend dependency cleanup | M | Complete / historical | Restored stable Engine-facing APIs | Does not remove all game-side rendering/backend coupling |
| 5 | Custom UI architecture | L | Complete / historical | Gives UI reusable world/screen passes and input routing | Adds bespoke widget and registry maintenance |
| 6 | Desktop save/load | L | Complete / historical | Safe game replacement and local persistence | Cross-version migrations and transient bindings remain costly |
| 7 | Headless simulation runner | M | Complete / historical | Reproducible automated physics scenarios | Headless runs cannot establish real gameplay feel or rendering |
| 8 | Basic multiplayer | XL | Complete / historical; current regressions exist | Validated authoritative server/client direction | Network lifecycle, latency and ownership multiply debugging cost |
| 9 | Force-based collisions (historical) | XL | Historical / superseded by rigid path | Preserves prior behavior and evidence | Must not be mistaken for the active solver contract |
| 10 | Rotational physics | XL | Partial / valid | Major rotational behavior is implemented | Final remote, high-warp verification remains open |
| 15 | Experimental rigid-body physics | XXL | Valid / active; not stable yet | Removes deformation-dependent motion and enables rigid contacts | Coupled impact, support, friction and failure behavior is a large numerical project |
| 16 | Reference-frame redesign | XXL | Valid but deliberately separate | Can improve precision and frame-relative control | Risks destabilizing active collision work; several details already exist |
| 17 | Server and entity architecture cleanup | XL | Too broad / valid direction | Could reduce lifecycle and packet coupling | “Cleanup” has no acceptance criteria and overlaps C01–C15 |
| 11 | Joints and flexible bodies | XXL | Conditional future feature | Enables landing gear and articulated craft | Requires constraint mechanics, break policy and construction model first |
| 12 | Ship construction | XXL | Conditional future feature | Strong player-authored gameplay | Depends on stable mass, collision manifolds, joints and save schema |
| 13 | Internal physics | XXL | Conditional future feature | Opens propulsion and habitat simulation | Fluids, heat, pressure and combustion are multiple independent systems |
| 14 | Expanded gameplay | XXL | Too broad / valid product direction | Ties mechanics to exploration and economy | Split into player goals; mining and manufacturing are not one implementation task |

### 5. UI refactor

| ID | Item | Complexity | Validity | Pros | Cons / caveats |
|---|---|---:|---|---|---|
| 5.1 | Investigate direct Swing dependencies | S | Complete / historical | Identified framework coupling before migration | Discovery result is only useful if retained in docs |
| 5.2 | Restore Main to use the Engine facade | S | Complete / historical | Keeps app startup behind the supported API | Facade changes still need compatibility checks |
| 5.3 | Remove SwingWorldHost.Step from GameLoop | M | Complete / historical | Avoids UI toolkit ownership in simulation stepping | Scheduling bugs can move to Engine callback boundaries |
| 5.4 | Disconnect native InspectionView | S | Complete / historical | Removes a second inspection path | Regressions can hide in desktop-only presentation |
| 5.5 | Verify game launches and existing tests pass | M | Complete at milestone; not current suite health | Captures a useful integration gate | “Existing tests pass” ages quickly; link to a dated run |
| 5.6 | Review world/screen coordinate transformations | M | Complete / historical | Prevents coordinate-space mixing | Camera rotation and overlays keep this area delicate |
| 5.7 | Create UIComponent interface | S | Complete / historical | Gives components a consistent drawing boundary | Interfaces can constrain widgets if over-generalized |
| 5.8 | Create InteractiveUIComponent interface | S | Complete / historical | Separates input from display-only UI | Event consumption order must remain documented |
| 5.9 | Support separate world and screen drawing passes | M | Complete / historical | Keeps HUD scale independent of zoom | More draw passes can complicate layering |
| 5.10 | Create and update UIRegistry | M | Complete / historical | Centralizes UI membership | Registry lifecycle must follow loaded state |
| 5.11 | Integrate UIRegistry into Main, GameLoop and Frame | M | Complete / historical | Completes the custom UI route | Cross-component wiring is a regression surface |
| 5.12 | Migrate PhysicsHud | M | Complete / historical | Moves diagnostics into the new UI path | HUD snapshots can become stale or expensive |
| 5.13 | Migrate OrbitOverlay | M | Complete / historical | Unifies orbit rendering with custom UI | Large-scale coordinate precision remains important |
| 5.14 | Establish UI input consumption and routing | L | Complete / historical | Prevents camera/ship/UI controls competing | Ordering and key capture need ongoing regression tests |
| 5.15 | Implement basic interactive components | L | Complete / historical | Enables native-feeling controls without Swing widgets | Custom controls create accessibility and focus work |
| 5.16 | Rebuild the inspection panel | L | Complete / historical | Connects diagnostics to current state | Diagnostics are not authoritative physics behavior |
| 5.17 | Remove obsolete Swing InspectionView | S | Complete / historical | Removes duplicate UI ownership | Ensure no desktop-only tests or entry points still depend on it |
| 5.18 | Test and verify the replacement system | M | Complete at milestone | Protects the full UI migration | A dated suite and manual boundary should be recorded |

### 6. Desktop save/load

| ID | Item | Complexity | Validity | Pros | Cons / caveats |
|---|---|---:|---|---|---|
| 6.1 | Review save/load integration points | M | Complete / historical | Identified state ownership and rebinding needs | Must be revisited when entity lifecycle changes |
| 6.2 | Define desktop save storage | S | Complete / historical | Makes storage policy concrete | File naming and migration policy can age |
| 6.3 | Implement file saving | M | Complete / historical | Safe writes protect valid saves | Atomicity differs across filesystem providers |
| 6.4 | Implement file loading | L | Complete / historical | Candidate-state loading avoids corrupting live state | Deserialization order remains a deep dependency graph |
| 6.5 | Support active game state replacement | XL | Complete / historical | Enables a real load instead of partial mutation | Rebinding every runtime owner is a high-risk boundary |
| 6.6 | Refresh presentation and controls | L | Complete / historical | Prevents stale camera/player/input references | New transient systems must be added to replacement cleanup |
| 6.7 | Add Save action button | S | Complete / historical | Exposes persistence in gameplay | UI feedback must remain understandable on failure |
| 6.8 | Add Load action button | M | Complete / historical | Makes saved state usable | Replacing a live session has destructive user-facing consequences |
| 6.9 | Handle save/load feedback and failures | M | Complete / historical | Preserves the running game and communicates failure | Failure types can be broader than the current messages |
| 6.10 | Test and verify desktop save/load | L | Complete at milestone | Round-trip and replacement tests target real risks | Manual button checks are not implied by headless tests |

### 8. Basic multiplayer

| ID | Item | Complexity | Validity | Pros | Cons / caveats |
|---|---|---:|---|---|---|
| 8.1 | Define and serialize application packets | L | Complete / historical | Establishes a transport-neutral protocol | Schema/version changes affect all clients |
| 8.2 | Implement TCP and in-process transport | XL | Complete / historical | Supports dedicated and local gameplay paths | Two transports can diverge in lifecycle behavior |
| 8.3 | Run authoritative world and assign joining players | XL | Complete / historical | Keeps physics authoritative | Connection and entity lifetimes are tightly coupled |
| 8.4 | Handle incoming gameplay packets | L | Complete / historical | Centralizes server-side commands | Validation and ordering remain security-sensitive |
| 8.5 | Broadcast world snapshots | L | Complete / historical | Enables clients to observe authority | Snapshot volume and staleness need measurement |
| 8.6 | Receive assignment and authoritative snapshots | M | Complete / historical | Establishes client session state | Reconnect and resynchronization remain separate work |
| 8.7 | Present remote world and follow assigned ship | L | Complete / historical | Gives a useful multiplayer view | No interpolation means lower publication rates may look rough |
| 8.8 | Connect multiplayer input and inspection UI | L | Complete / historical | Completes the gameplay path | UI and network timing can race |
| 8.9 | Run single-player through in-process client/server | XL | Complete / historical | Reuses the multiplayer authority path | Local persistence and process separation have different semantics |
| 8.10 | Verify multiplayer and in-process integration | XL | Historically complete; current regressions/skips | Covers end-to-end ownership and shutdown | The last observed suite has three network-related failures and a skipped TCP-window test |
| 8.11 | Require application handshake before assignment | L | Complete / historical | Rejects unvalidated peers before gameplay | Timeout, replay and version negotiation remain protocol concerns |

### 9. Force-based collisions (historical / superseded)

| ID | Item | Complexity | Validity | Pros | Cons / caveats |
|---|---|---:|---|---|---|
| 9.1 | Add circular contact-plane geometry and material properties | M | Historical / superseded | Preserves original material and geometry decisions | Contact-plane state is not the rigid geometry contract |
| 9.2 | Integrate compliant restoring forces and contact friction | XL | Historical / superseded | Records behavior that informed the rigid redesign | Reusing it risks restoring deformation-dependent motion |
| 9.3 | Resolve hard limits, swept impacts and material failure | XL | Historical / superseded | Captures the previous hybrid milestone | Current rigid branch deliberately has no active failure estimate |
| 9.4 | Verify material persistence and hybrid contact behavior | L | Historical / superseded | Keeps regression history for legacy behavior | Tests must not force legacy behavior back into active simulation |
| 9.5 | Tune starter materials and evaluate contact across warp rates | L | Historical / partly stale | Records prior gameplay tuning | Values need retuning only after rigid solver stabilizes |
| 9.6 | Stress-test dense contacts and complete milestone verification | XL | Historical / superseded | Provides prior dense-contact evidence | Dense compliant results do not establish rigid solver stability |
| 9.7 | Publish and inspect authoritative collision diagnostics | L | Historical / partly reused | Diagnostics are useful for gameplay debugging | Old compression/stress fields can mislead on rigid contacts |
| 9.8 | Verify controlled contact behavior and timestep limits | XL | Historical / superseded | Defines the right quantities to measure | Must be repeated under the replacement solver |
| 9.9 | Sweep compliant contact entry, deformation limits and exit | XL | Historical / superseded | Preserves a prior numerical approach | Adaptive compliant integration is specifically not the new solver |
| 9.10 | Benchmark continuous contact against prior solver | L | Historical / superseded | Keeps a performance baseline | Compare only after matching physical outcomes and workloads |
| 9.11 | Add starter material failure and authoritative respawning | XL | Legacy-complete only; unavailable in rigid path | Wreck and respawn behavior matters to gameplay | GameSimulation currently drains no rigid material failures; rigid stress is deferred |
| 9.12 | Verify wrecks, respawning and starter contact behavior | XL | Historical / current branch regressions | Provides scenario coverage | Current StarterCollision and respawn tests fail in the last observed suite |

### 10. Rotational physics

| ID | Item | Complexity | Validity | Pros | Cons / caveats |
|---|---|---:|---|---|---|
| 10.1 | General collider API | L | Complete / historical | Separates geometry, body state and contact properties | Proxy geometry can still diverge from exact shape |
| 10.2 | Immutable local geometry | L | Complete / historical | Stable shapes simplify queries and serialization | Compound collider support remains proxied by a box |
| 10.3 | Continuous rotational contacts | XL | Complete as a milestone; current solver must be retested | Covers rotation-aware sweep and impulses | Conservative sweeps are costly and have finite search limits |
| 10.4 | Geometry-based mass properties | L | Complete / historical | Derives center of mass and inertia from shape | Uniform density is a simplifying assumption |
| 10.5 | Geometry-based remote rendering | L | Complete / historical | Publishes visuals without simulating client entities | Server/client appearance ownership still has edge cases |
| 10.6 | Mounted thrusters and oriented mouse controls | L | Complete / historical | Gives physical torque and intuitive control | High-spin controller recovery is a separate open investigation |
| 10.7 | Hierarchical translating and rotating reference frames | XXL | Complete base; redesign remains open | Preserves nested frame motion and serialization | Precision and local integration are not settled by base transforms |
| 10.8 | Planetary rotation and procedural surface detail | L | Partial/stale flag: dispatch fix committed in b7ef8b3 | Makes small surface-relative motion visible | Interactive remote playtest remains useful; original task flag was not updated |
| 10.9 | Final integration, timestep and performance verification | L | Valid / open | Closes desktop, remote and high-warp evidence gaps | Depends on a stable rigid solver and repeatable server scenario |

### 10.10 Navigation, flight usability and initial combat

| ID | Item | Complexity | Validity | Pros | Cons / caveats |
|---|---|---:|---|---|---|
| 10.10.1 | Confirm high-speed collision reliability prerequisite | L | Legacy milestone; invalid as a current pass criterion | Reproduced a consequential Moon/ship scenario | The compliant material-failure completion criterion no longer describes the rigid path |
| 10.10.2 | Add independent navigation velocity representations | L | Complete / historical | Separates universe and target-relative readings | More axes can overload the HUD without prioritization |
| 10.10.3 | Add approach, closest-approach and braking instrumentation | L | Complete / historical | Turns flight planning into measurable cues | Estimates assume simplified future motion |
| 10.10.4 | Implement reusable interception and rendezvous calculations | L | Complete / historical | Gives actionable advisory delta-v | Users may mistake advisory values for guaranteed trajectories |
| 10.10.5 | Improve camera orientation offset and controls | M | Complete / historical | Avoids jumps when changing orientation locks | More camera modes increase input-state complexity |
| 10.10.6 | Keep camera gestures separate from flight input | M | Complete / historical | Prevents camera movement from changing thrust | Requires clear capture/release rules |
| 10.10.7 | Add authoritative physical projectile combat | XL | Legacy-complete; rigid material-failure portion deferred | Establishes physical projectile entities and recoil | Material-failure wording is stale on this branch; energy accounting remains separate |
| 10.10.8 | Add combat test environment and performance cap | M | Complete / historical | Enables deterministic combat tests and population bound | Starter launcher limit is not a generalized projectile policy |
| 10.10.9 | Run automated regression, benchmarks and update documentation | L | Complete at legacy milestone | Records broad verification | New rigid physics changes invalidate some old pass claims |
| 10.10.10 | Complete manual remote gameplay verification | L | Valid / open | Finds control, contact and network issues automated tests miss | Needs scenario, version and server build recorded for reproducibility |

### 15. Experimental rigid-body physics

| ID | Item | Complexity | Validity | Pros | Cons / caveats |
|---|---|---:|---|---|---|
| R1 | Isolate legacy compliant solver | XL | Complete / matches active code path | Keeps old implementation for comparison without calling it | Old APIs/tests still create maintenance and expectation noise |
| R2 | Shared motion integration and trajectories | XL | Complete / matches current code | One trajectory model reduces prediction/commit disagreement | Constant prepared loads limit accuracy when forces change inside a segment |
| R3 | Independent continuous collision detection | XL | Complete with stated limits | Read-only swept search and earliest-time selection are sound boundaries | Pair scans remain quadratic; compound proxies and finite search budgets remain |
| R4 | Rigid impact response and advancement | XL | Complete / historical commit | Accounts for rotational effective mass and interrupted integration | Only instantaneous impacts; does not provide resting support |
| R5 | Persistent normal contacts | XL | Complete milestone; stability still open | Supports sustained loads and multiple normal constraints | One contact point per pair and convergence faults remain limitations |
| R6 | Static and kinetic friction implementation | XL | Complete milestone; stabilization open | Coulomb friction transfers tangent impulse and dissipates slip energy | Static/kinetic mode and simultaneous constraints are numerically coupled |
| R6.1 | Investigate stuck spacecraft | M | Valid / open | Separates actuator limits from solver locking | Requires measured torque/contact cases, not just controller inspection |
| R6.2 | Fix projectile-triggered overlap exception | L | Valid / open | Reproduces the crash and identifies collider ownership | Spawn location may be a symptom of conflicting multi-contact geometry |
| R6.3 | Stabilize overlap correction and event progression | XL | Valid / high priority | Prevents skipped collisions and ordinary contacts halting simulation | Robust convergence across stacks is difficult; larger limits alone are not a fix |
| R6.4 | Connect active rigid-solver telemetry | M | Partial/stale flag: counters and warning path exist | Makes slow collision workloads diagnosable | Verify actual warning output and failure counts; current task flag is open despite code/tests |
| R6.5 | Fix live planet rendering dispatch | M | Partial/stale flag: fixed and committed in b7ef8b3 | Makes existing body-locked texture visible in gameplay | Tasklist still open; headless pipeline test does not replace a real client check |
| R6.6 | Verify stabilized gameplay | L | Valid / open | Tests real land/slide/impact/recoil sequences | Should follow convergence fixes; otherwise reruns only document known faults |
| R7 | Independent material stress and structural failure | XXL | Valid future scope; do not start before solver stability | Enables damage without compliant geometry | Stress inferred from 2D point contacts is model-dependent and potentially misleading |
| R7.1 | Define impact duration and effective contact area | L | Valid prerequisite, assumption-heavy | Makes impulse-to-stress conversion explicit | 2D area/thickness and peak-vs-average load require documented conventions |
| R7.2 | Implement material capacity and failure | XL | Valid future work | Adds a clear failure policy atop rigid dynamics | Must not feed guessed stress back as momentum or alter rigid collision geometry |
| R7.3 | Restore wrecks, respawn and stress diagnostics | L | Valid future work | Restores gameplay lifecycle after failure estimation | Depends on R7.1/R7.2 and current network respawn regressions |
| R8 | Remove legacy compliant solver | XL | Valid but premature | Reduces duplicate algorithms and misleading diagnostics | Removing before replacing tests/codecs destroys valuable comparison evidence |
| R8.1 | Restore passing full suite | L | Valid / open; recorded result stale | Gives a clear quality gate | Must classify obsolete compliant expectations instead of weakening valid tests |
| R9 | Optimize and scale rigid physics | XL | Conditional / too broad | Targets real simulation scale limits | Optimize only after solver behavior and workload are measured |
| R9.1 | Evaluate contact manifolds | XL | Valid / open investigation | Multiple points reduce rocking and improve support geometry | Contact generation and coupled solve costs increase sharply |
| R9.2 | Validate and merge experiment | XL | Valid gate, not a feature | Prevents premature promotion of unstable physics | Merge remains an explicit authorization decision |

### A. Correctness and numerical stability

| ID | Item | Complexity | Validity | Pros | Cons / caveats |
|---|---|---:|---|---|---|
| A01 | Audit collision exceptions | M | Valid / overlaps R6.3 | Distinguishes numerical faults from budget exits | Duplicates solver stabilization unless it produces an exception taxonomy |
| A02 | Review convergence and tolerances | XL | Valid / overlaps R6.3 | Makes failure criteria physically and numerically explicit | Risk of tuning tolerances to green tests rather than convergence evidence |
| A03 | Isolate diagnostics from solver failures | M | Valid, partly addressed | Protects authoritative advancement from observers | Need prove diagnostics cannot mutate or throw in live snapshot paths |
| A04 | Prevent permanent simulation interruption | L | Valid / overlaps R6.3 | Keeps ordinary contact from becoming a permanent pause | Must distinguish recoverable contact from corrupted state that needs fail-stop behavior |
| A05 | Verify timestep accuracy and conservation | L | Valid / overlaps 10.9 and R8.1 | Quantifies expected error and energy behavior | Requires a curated set of meaningful scenarios and tolerances |
| A06 | Realistic regression coverage | L | Valid / umbrella, too broad | Protects manual reproductions as code changes | Duplicate case lists should live under R6 and 10.10 rather than a second suite |
| A07 | Verify wreck conversion and respawn | M | Valid / duplicate of R7.3 and 9.12 | Preserves gameplay after failure | Currently blocked on reintroducing rigid material failure |
| A08 | Projectile spawn overlap and contact | M | Valid / duplicate of R6.2 | Guards the reported nose-first firing case | Keep separate projectile accounting investigation out of this fix |
| A09 | Constant-acceleration motion integration | M | Complete / current code | Shared closed-form equations are testable | Constant-load model is only locally valid |
| A10 | Prediction/integration consistency | M | Complete / current code | One MotionTrajectory definition avoids drift | Must recapture after every impulse or force change |
| A11 | Projectile energy and momentum accounting | L | Valid / separate investigation | Detects launch/recoil bookkeeping errors | Not a collision solver task; avoid scope leakage into R6 |
| A12 | High-spin heading PID recovery | L | Valid / separate investigation | Distinguishes controller saturation from frame/angle errors | Do not retune before collecting requested/applied torque evidence |
| A13 | Legitimate resistance versus locking | M | Duplicate of R6.1 | Keeps a measurable physical question | Consolidate to one authoritative investigation/result |
| A14 | Contact manifold evaluation | XL | Duplicate of R9.1 | Captures known one-point support limitation | Avoid parallel tasks with different acceptance criteria |

### B. Performance and optimization

| ID | Item | Complexity | Validity | Pros | Cons / caveats |
|---|---|---:|---|---|---|
| B01 | Reduce server update rate | M | Conditional | Could reduce fixed scheduler and per-tick costs | Adds latency and may worsen control/contact accuracy; benchmark first |
| B02 | Reduce mandatory subdivisions | L | Conditional / accuracy-sensitive | Could remove large repeated integration overhead | Fewer substeps increase force linearization and collision workload per step |
| B03 | Reuse incoming message list | S | Conditional | Small allocation reduction in server loop | Likely negligible until allocation profile says otherwise |
| B04 | Reduce simulation map allocations | M | Conditional | Could reduce GC pauses on hot paths | Copying may currently enforce useful snapshot and ownership boundaries |
| B05 | Cache gravity interactions | XL | Conditional | Could avoid all-pairs recomputation at scale | Moving masses make invalidation and equal-opposite correctness difficult |
| B06 | Capture prepared forces only when needed | M | Valid question, wording needs verification | Could decouple diagnostics from every-tick work | Simulation still needs force data for integration; target the diagnostic copy only |
| B07 | Reduce unnecessary collision diagnostics | M | Conditional | Limits publication and geometry costs | Live debugging must remain available and read-only |
| B08 | Remove repeated failure-surface registration | S | Valid with R7/R8 cleanup | Avoids repeated legacy registration work | Currently tied to inactive legacy failure policy; defer until ownership redesign |
| B09 | Review Engine catch-up scheduler | M | Conditional | Can prevent unbounded debt after real overload | Scheduler changes can hide slow physics rather than fix it |
| B10 | Optimize player lookup | S | Conditional | Better lookup at large player counts | Current game scale may not justify an index or map |
| B11 | Lazy projectile age and expiry | M | Conditional | Reduces work for large projectile populations | Existing starter cap is 64; likely low impact today |
| B12 | Review universe force traversal | S | Complete / reasonable | Confirms placeholder force traversal can remain | Revisit only when celestial force ownership changes |
| B13 | Avoid server-only visual creation | M | Valid conditional architecture cleanup | Saves objects in headless/server worlds | Affects entity construction and renderer binding; limited gain at current scale |
| B14 | Reduce motion integration allocations | M | Conditional | Could improve high-substep GC behavior | Allocation changes make trajectory snapshots harder to reason about |
| B15 | Reduce frame-depth sorting | M | Conditional / overlaps RF7 | Could remove repeated hierarchy ordering cost | Need profile registry sizes and sort cost first |
| B16 | Lazy coordinate frame creation | M | Conditional / overlaps RF7 | Saves per-body frame allocations | Null/lazy frame semantics add branching and invalidation complexity |
| B17 | Specialized coordinate transforms | L | Conditional / overlaps RF3 | Could avoid composing full transforms for simple queries | Easy to create inconsistent coordinate conventions |
| B18 | Reuse rotation components | M | Conditional / overlaps RF7 | Avoids repeated trigonometry | Cache invalidation must follow heading and hierarchy changes |
| B19 | Localized frame cache invalidation | L | Conditional / overlaps RF7 | Avoids global topology cache invalidation | Concurrency and reparenting make local cache invalidation subtle |
| B20 | Optimize common-ancestor search | M | Conditional / overlaps RF3/RF7 | Reduces deep hierarchy transform work | Current common-ancestor implementation may be adequate; profile first |
| B21 | Swept-trajectory spatial partitioning | XXL | Valid future optimization, explicitly deferred | Can reduce quadratic pair checks in sparse worlds | Moving trajectories require conservative swept bounds and frequent membership updates |
| B22 | Rigid collision performance telemetry | M | Partial/stale flag: implementation appears present under R6.4 | Separates active solver cost from legacy counters | Duplicates R6.4; verify logs, then consolidate/close |
| B23 | Profile physics timing spikes | M | Valid / open | Separates algorithm, allocation and scheduler costs | Needs reproducible capture workload, not one aggregate warning |

### C. Architecture and separation of responsibilities

| ID | Item | Complexity | Validity | Pros | Cons / caveats |
|---|---|---:|---|---|---|
| C01 | Engine render callback for snapshots | M | Conditional | Could reduce snapshot work on idle frames | Must preserve immutable publication and thread ownership |
| C02 | Explicit packet processing phases | L | Valid / open | Makes validation and ordering auditable | Refactor risks changing current ordering semantics |
| C03 | Separate player and spacecraft intentions | M | Valid question | Clarifies which object owns active intent | Could add another state layer without new behavior |
| C04 | Consolidate related server state maps | M | Valid cleanup | Reduces parallel-map consistency hazards | A wrapper type only helps if lifecycles actually align |
| C05 | Move failure-surface policy to physical ownership | M | Valid with R7/R8 | Removes solver-owned collider lifecycle assumptions | Premature while rigid failure policy is intentionally absent |
| C06 | Separate collision and integration responsibilities | XL | Complete / matches current structure | Detector, response, support solver and advancer are distinct | Keep separation while stabilizing shared state lifecycle |
| C07 | Retain actual force-resolution results | M | Partial / valid | Avoids recomputing diagnostics from mutable bodies | Needs exact data-flow audit and immutable result boundary |
| C08 | Accuracy-driven multiplayer time acceleration | XL | Conditional / valid | Could replace arbitrary fixed substeps with error-based work | Shared server schedule and deterministic clients complicate policy |
| C09 | Consistent entity registration and despawning | L | Valid / overlaps D07 | Reduces save/load/network ghost entities | Broad across GameState, registries and ownership |
| C10 | Separate projectile lifecycle policy | M | Partial / overlaps E04/F09 | Prevents starter launcher from owning general entity lifecycle | Current GameState already owns registration/expiry; specify remaining policy |
| C11 | Review control key versus persistent ID | M | Valid investigation | Avoids confusing session identity and entity identity | Distinct concepts may be necessary; do not collapse by naming alone |
| C12 | Rigid collision and independent material stress | XXL | Duplicate of roadmap 15 and R1–R9 | Captures the full redesign as a milestone | Too broad to use alongside its detailed task breakdown |
| C13 | Separate celestial entity rendering | M | Valid but distinct from R6.5 | Reduces server-side visual ownership | Current R6.5 fixes dispatch; it does not remove authoritative visual members |
| C14 | Standardize registry ownership/access | L | Valid / broad | Makes lifecycle and iteration behavior consistent | Several registry types have different semantics; avoid cosmetic uniformity |
| C15 | Separate physical registration from integration | M | Valid investigation | Clarifies PhysicsRegistry membership semantics | Changing membership can affect gravity, collision and persistence simultaneously |
| C16 | Compare local versus global integration | L | Duplicate of RF2 | Could quantify precision tradeoff | Keep one comparison task with shared benchmarks |
| C17 | Rigid attachments versus independently simulated bodies | XL | Duplicate of RF4 | Clarifies future assembly semantics | Depends on joints and gameplay requirements |
| C18 | Hierarchical local physics environments | XXL | Duplicate/precursor to RF4 | Could support interiors and contained matter | Large new physics model; not needed for current rigid contacts |
| C19 | Use nearest common ancestor in solvers | M | Partial/stale scope | Current ReferenceFrame already composes transforms through a common ancestor | Solver work should name precision or performance gap; inertial world coordinates already work |
| C20 | Define force and impulse coordinate conventions | M | Valid / duplicate of RF1 | Prevents frame-axis errors across load and impulse APIs | Current implementations already convert many vectors; document existing contract first |
| C21 | Frame-relative free camera | L | Duplicate of RF5 | Useful for long orbital travel and local operations | Camera behavior can be delivered independently of physics redesign |
| C22 | Backend-neutral rendering APIs | XL | Conditional future architecture | Supports multiple render backends | Current desktop is AWT; no immediate target justifies abstraction cost |

### D. Readability and code quality

| ID | Item | Complexity | Validity | Pros | Cons / caveats |
|---|---|---:|---|---|---|
| D01 | Section comments in complicated classes | M | Complete / ongoing maintenance | Helps readers navigate solver-heavy files | Comments can drift when code structure changes |
| D02 | Descriptive private methods and cross-class documentation | L | Complete / ongoing maintenance | Improves discoverability and contract clarity | Avoids turning Javadocs into duplicated implementation text |
| D03 | Clarify local command return value | XS | Complete | Prevents ambiguity at state replacement boundary | Tiny isolated change with limited standalone value |
| D04 | Clarify projectile advancement naming | XS | Possibly stale; method already named advanceProjectiles | Clear lifecycle terms reduce misuse | Current naming may already satisfy the ask; verify the actual ambiguous caller before editing |
| D05 | Shared server defaults | S | Valid / open | Prevents desktop/server configuration drift | Central configuration must not erase intentional launcher differences |
| D06 | Accurate completed-work telemetry | M | Valid / distinct from R6.4 | Reports committed work rather than attempted work | Failure and partial-tick semantics need a precise definition |
| D07 | Clarify spawn/register/restore responsibilities | M | Valid / overlaps C09 | Makes object lifecycle safer | Broad naming audit can expand without a concrete caller bug |
| D08 | Review getFirstPlayer callers | XS | Valid small audit | May remove accidental primary-player assumptions | Low value if callers are legitimate in single-player UI |
| D09 | Review completePhysicsStep naming | XS | Valid small audit | Makes clock commit semantics clearer | Rename alone does not fix split-tick ownership |
| D10 | Review legacy GameInitializer.create overloads | S | Valid audit | Can remove obsolete constructor paths | Compatibility callers/tests must be checked first |
| D11 | Avoid unnecessary random-direction trig | XS | Conditional micro-optimization | Removes avoidable arithmetic in hot creation paths | No meaningful gain without profiling or high spawn volume |
| D12 | Standardize local/universe accessor names | M | Duplicate of RF1 | Reduces coordinate-space ambiguity | Rename churn can mask behavior differences |
| D13 | Remove redundant frame wrappers | M | Duplicate of RF1/RF3 | Simplifies transform APIs | Wrappers may encode distinct semantic contracts despite similar signatures |
| D14 | Complete production JavaDocs | L | Valid / ongoing quality goal | Documents public and numerical contracts | “Complete” needs a scoped API list; exhaustive docs can become noise |
| D15 | Zero-warning workspace | M | Valid but toolchain-dependent | Keeps real diagnostics visible | Define compiler/linter and suppressions; zero warnings is not a behavior goal |

### E. Investigation and architectural questions

| ID | Item | Complexity | Validity | Pros | Cons / caveats |
|---|---|---:|---|---|---|
| E01 | Review Universe.updateForces behavior | S | Complete / current placeholder remains | Avoids unnecessary traversal changes | Revisit when celestial forces are implemented |
| E02 | Review collision beginUpdate state | M | Valid / needed before legacy removal | Identifies reset versus persistent data | Depends on distinguishing legacy solver state from rigid contact state |
| E03 | Review material failure callbacks | M | Valid / duplicate of R7.3 | Prevents dropped or replayed failure events | No active rigid failure events exist yet |
| E04 | Review projectile lifecycle | M | Partial: registration, expiry and a 64-projectile starter cap exist | Protects cleanup and limits | Narrow remaining work to owner, save/load and non-starter policy questions |
| E05 | Compare integration under changing forces | L | Valid limitation | Establishes when constant-load trajectories are adequate | Requires force-varying scenarios and an error budget |
| E06 | Client interpolation at lower TPS | M | Conditional | Can smooth snapshots if server rate drops | Adds prediction/reconciliation complexity and may hide authoritative stalls |
| E07 | Review ID generator ownership | M | Valid / open | Protects uniqueness across loaded and registered objects | Existing guarantees may already be strong; test cross-state edge cases first |
| E08 | Serialization dependency ordering | L | Valid / open | Prevents dangling frame/entity references | Needs graph-level round-trip tests as types are added |
| E09 | Clarify geometric versus collider radius | M | Valid / concrete | Avoids broad-phase, exact-shape and visual size confusion | Current APIs must preserve legitimate proxy-versus-geometry differences |

### F. Future gameplay and simulation

| ID | Item | Complexity | Validity | Pros | Cons / caveats |
|---|---|---:|---|---|---|
| F01 | Persistent player authentication | XL | Conditional product/network work | Enables reconnecting identities | Requires security, account persistence and recovery policy |
| F02 | Server-controlled time acceleration | XL | Valid multiplayer feature, conditional priority | Keeps shared warp coordinated | Clock policy and fairness differ from local single-player warp |
| F03 | Generalized entity controls | XXL | Valid future architecture | Reuses control concepts for NPCs and automation | Needs command abstraction and authority model first |
| F04 | In-game computers | XXL | Conditional gameplay feature | Enables programmable missions and interaction | Vague without a concrete player-facing use case |
| F05 | Physical propulsion accounting | XL | Valid future physics feature | Adds fuel/exhaust and closed-system conservation | Requires vehicle mass changes and exhaust entities/policy |
| F06 | Independent players | XL | Valid / combine with F08 | Supports EVA and persistent identity beyond one ship | Player entity lifecycle can duplicate GameState assignment state |
| F07 | Control existing ships | L | Valid / depends on player/ship ownership | Makes ships reusable and supports boarding | Needs permissions, seat/control arbitration and respawn rules |
| F08 | Standalone Player entity | XL | Duplicate implementation mechanism for F06 | Clarifies player identity from spacecraft physics | Keep one design task with F06 rather than parallel ownership models |
| F09 | Scalable persistent projectiles | XL | Partial / conditional scale target | Supports long-lived and high-count combat | Current projectiles already persist to expiry; gravity and collision scale are the unresolved costs |
| F10 | Generalized NPC spawning | XL | Conditional / depends on F03 | Allows autonomous world population | Brain lifecycle and server load need concrete use cases |
| F11 | Metric planetary surface coordinates | L | Duplicate of RF6 | Makes local distance and altitude intuitive | Define seam, polar behavior and rotating-surface velocity together |
| F12 | Nonuniform mass distribution | XL | Valid future construction need | Improves asymmetric craft and damage realism | Requires recomputation as components move or fail |
| F13 | Player-built spacecraft | XXL | Valid but heavily dependent | Major creation and customization loop | Needs stable construction grid, joints, mass, save and failure models |
| F14 | Mechanical systems and landing gear | XXL | Valid product direction | Enables docking, articulated feet and impact mitigation | Requires joints/contact manifolds that are not stabilized yet |
| F15 | Internal fluids and energy | XXL | Conditional future simulation | Enables refueling and thermal systems | Multiple interacting subsystems need separate scopes and approximations |
| F16 | Planetary exploration and manufacturing | XXL | Too broad / valid product direction | Connects movement to a longer gameplay loop | Split terrain, extraction, logistics and fabrication into separate epics |

### 16. Reference-frame redesign

| ID | Item | Complexity | Validity | Pros | Cons / caveats |
|---|---|---:|---|---|---|
| RF1 | Reference-frame semantics | L | Valid / consolidate with C20 and D12–D13 | Documents frame conventions before feature work | Many semantics already exist; audit and specify the gaps instead of redesigning wholesale |
| RF2 | Local motion integration | XL | Conditional investigation | Could improve precision for deep hierarchies | Current inertial capture and parent-first commit are deliberate; change only against measured error |
| RF3 | Cross-frame interactions | XL | Partial / refine scope | Common-ancestor transforms already exist in ReferenceFrame | Detector and gravity currently use inertial world values; local solver conversion is a precision experiment, not an obvious correctness hole |
| RF4 | Independent local physics environments | XXL | Valid future architecture | Supports contained bodies and relative inertial effects | Large model with momentum transfer and attachment semantics; defer until gameplay requires it |
| RF5 | Frame-relative free camera | L | Duplicate of C21 | Useful navigation in moving systems | Independent camera work should not block physics stability |
| RF6 | Planetary surface coordinates | L | Duplicate of F11 | Natural altitude and arc-distance units | Surface coordinate seam and rotating frame semantics need a product decision |
| RF7 | Frame performance | L | Duplicate of B15–B20 | Collects frame optimizations coherently | Should become a profile-backed package, not six speculative rewrites |
| RF8 | Verify and integrate separate experiment | XL | Valid gate; branch detail stale | Protects mainline from unproven transform changes | Define measurable precision and save/network compatibility gates before branching |

## Recommended tasklist maintenance

These are review recommendations, not edits made here:

1. Reconcile R6.4, B22 and R6.5 against current tests/logging; the tasklist flags lag the visible code.
2. Keep R6.1–R6.3 and R6.6 as the active gameplay/stability sequence. Do not start R7 stress/failure work until contact convergence is trustworthy.
3. Replace R8.1's old test count with a dated report and distinguish obsolete compliant expectations from current regressions.
4. Collapse duplicate groups: A13/R6.1; A08/R6.2; A01/A02/A04/R6.3; B22/R6.4; C16/RF2; C17/C18/RF4; C19/RF3; C20/D12/D13/RF1; C21/RF5; A14/R9.1; F06/F08; F11/RF6; B15–B20/RF7.
5. Move speculative optimization entries behind profiling gates. B21 spatial partitioning, B01–B02 timestep changes and B05 gravity caching have real potential but meaningful correctness costs.
6. Keep legacy compliant milestones for history, label any behavior unavailable on the rigid branch, and avoid treating their tests as active implementation requirements.
7. Split roadmap entries 17, 14, F13–F16 and RF4 into deliverable milestones only when product direction requires them.
