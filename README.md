# SpaceFlight

SpaceFlight is an experimental 3D orbital construction game. SpaceFlight owns authoritative identities, reference frames and celestial motion. Jolt JNI 8.0.0 simulates individual construction components, contacts and connections. The native artifact currently targets Windows x64.

The [3D migration report](C:\Users\antho\.codex\worktrees\jolt3d\SpaceFlight\docs\JOLT_3D_MIGRATION.md) contains decisions, verification results and measured comparisons. Historical 2D reports remain in the documentation directory.

## Modules

| Module | Responsibility |
| --- | --- |
| Root | Desktop application and local save UI |
| `client` | Camera, CPU rendering, inspection and input |
| `server` | Authoritative loop, connections and headless runner |
| `shared` | World state, physics, snapshots, serialization and networking |

## Run

```powershell
.\gradlew.bat run
.\gradlew.bat runHeadless --args="--unrestricted --duration=2"
```

The default solar system gives each connected player an independent starter construction. A world without a planet has no starter spawn.

## Controls

Use **D/A**, **W/S** and **E/Q** for local translation. Use **I/K**, **J/L** and **U/O** for rotation. Arrow keys and Page Up/Page Down move the camera. Control + left drag rotates it, the wheel changes distance, and Space toggles following. Tab and Backspace cycle targets. Click a component to inspect it. F4 toggles debug visualization and F3 shows network diagnostics.

## Persistence

Celestial-only saves are supported. Saving a world containing construction components is explicitly rejected until construction persistence is defined. Experimental 2D saves and packets are unsupported.

## Verification

```powershell
.\gradlew.bat test benchmarkClasses -Pheadless=true --console=plain
.\gradlew.bat test -Pheadless=false --console=plain
```

The second command exercises desktop tests when a graphical session is available. The migration comparison script requires a separate checkout at `2ad4017`. See the migration report for details.
