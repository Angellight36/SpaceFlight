# SpaceFlight

SpaceFlight is an experimental 3D orbital construction sandbox. The desktop app runs a local authoritative server. Jolt JNI 8.0.0 handles independently simulated components and their contacts and constraints. The bundled native artifact targets Windows x64.

## Run

```powershell
.\gradlew.bat run
```

The default solar system opens without a preassembled craft. Press **F2** to open construction at your starting orbit, then **Enter** to place the beam preview. After placement, press **F** with a selected component to use its frame. Select additional parts with **1–6**. Use **T** to mark a connection endpoint, select a second part, then press **P**, **H**, or **R** for a point, hinge, or rigid connection.

Use **C** on a selected thruster in construction mode to cycle its input channel. Return to flight with **F2**. **D/A**, **W/S**, **E/Q**, **I/K**, **J/L**, and **U/O** are the six signed inputs. Their effects depend on the thruster directions and mounting positions. **F6/F7** operate a single selected thruster.

Arrow keys and Page Up/Page Down move the camera. Control + left drag rotates it and the wheel changes distance. Space toggles following. Tab and Backspace cycle targets. Left click inspects a visible component. F4 toggles debug visualization and F3 shows networking diagnostics.

The Save games panel creates and loads local worlds, including construction geometry, connections, motion, and thruster bindings. The desktop client and dedicated server use protocol 6. See the [construction controls](C:\Users\antho\.codex\worktrees\construction3d\SpaceFlight\docs\FLIGHT_CONTROLS.md) and [Sprint 5 report](C:\Users\antho\.codex\worktrees\construction3d\SpaceFlight\docs\SPRINT_5_INTERACTIVE_CONSTRUCTION.md).

## Project modules

| Module | Responsibility |
| --- | --- |
| Root | Desktop launcher and local save UI |
| `client` | Camera, CPU rendering, inspection and construction controls |
| `server` | Authoritative simulation scheduling, construction permissions and transport |
| `shared` | Reference frames, components, Jolt integration, snapshots, protocol and save codecs |

## Verification

```powershell
.\gradlew.bat test benchmarkClasses -Pheadless=false --console=plain
.\gradlew.bat runHeadless --args="--unrestricted --duration=2"
.\gradlew.bat benchmarkConstructionLifecycle
```

Desktop tests require a graphical session. Use `-Pheadless=true` for headless verification.
