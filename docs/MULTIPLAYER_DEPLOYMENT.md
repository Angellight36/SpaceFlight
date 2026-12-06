# Deploying SpaceFlight multiplayer on Windows

## Update the server

From the SpaceFlight project folder, right-click `deploy-server.ps1` and choose
**Run with PowerShell**, or run:

```powershell
.\deploy-server.ps1
```

The script runs the existing build, checks that `friend-server` has Java 17 or
later on its PATH, and copies the installed SpaceFlight and Engine JARs over
SSH. It verifies the uploaded archive and loads the server entry point in
help mode before activating the release. Use `-NoPause` for automation and
`-Offline` when the Gradle dependencies are already cached locally.

The installation uses `C:\SpaceFlight\run.ps1`, `current-release.txt`, and one
folder per deployment under `releases`. The active pointer changes only after
the candidate runtime check passes. Previous releases stay on disk and keep
running processes independent of the update. Restart SpaceFlight when ready to
use the new release. Existing saves and `server.psd1` are outside the deployed
runtime and are left in place. Deployment leaves the existing SSH tunnel and
Minecraft processes alone and does not start the SpaceFlight server.

## Start or stop the server

From a local terminal, open a PSMUX session on the Windows server:

```powershell
ssh -t friend-server "psmux new-session -s spaceflight"
```

Inside that session, use PowerShell to launch SpaceFlight in the foreground:

```powershell
& C:\SpaceFlight\run.ps1
```

The default bind address is `127.0.0.1:25565`. Stop Minecraft through its
own console before starting SpaceFlight on that port. The launcher reports an
occupied port before starting Java. Use `-Check` to verify the active release
and configured address without listening, or `-Port 25566` to choose a different
local port. The existing tunnel forwards to port 25565, so a different local
port is useful for local tests and is outside that forwarding route.

To set durable defaults, optionally create `C:\SpaceFlight\server.psd1`:

```powershell
@{
    Port = 25565
    Environment = 'solar-system'
    SnapshotHz = 30
    # Optional explicit override; omit to use the shared gameplay default of 10.
    PhysicsSubsteps = 10
}
```

`-Port`, `-Environment`, `-SnapshotHz`, and `-PhysicsSubsteps` override the corresponding file values for that
launch. The available environments are `solar-system`, `single-planet`, and
`empty-space`. Snapshot frequency controls network publication cadence
independently of the server's scheduler and physics. `-SnapshotHz 60` is one
way to compare rates.

The startup console and F3 network diagnostics report physics subdivisions per
tick explicitly. Desktop single-player and the dedicated server share the
10-subdivision default. Direct Java launches can override it with
`-Dspaceflight.physicsSubsteps=N` before the class name. The standalone headless
runner keeps its independent 100-step default and `--substeps=N` option.
Earlier dedicated builds hardcoded 1,000 in `ServerMain`; rebuilding/deploying
and restarting the running JVM is required to pick up this correction.
An explicit value in `server.psd1` remains an override across deployments.

Detach with PSMUX's usual `Ctrl+B`, then `D`. To see the console again, run
`ssh -t friend-server "psmux attach -t spaceflight"`. Press `Ctrl+C` in the
server console to stop SpaceFlight and release the port. Then start Minecraft
separately when you want to reuse it.

If Windows Application Control blocks PSMUX, use an attached SSH console:

```powershell
ssh -t friend-server "powershell.exe -NoProfile -File C:\SpaceFlight\run.ps1"
```

Keep that SSH session open while SpaceFlight is running.

## Connect from the desktop

Right-click `connect.ps1` and choose **Run with PowerShell**, or run:

```powershell
.\connect.ps1
.\connect.ps1 -ServerHost localhost -Port 25566
.\connect.ps1 -Build -NoPause
```

The default endpoint is `angellight.ddns.net:25565` through the existing
reverse tunnel. The script builds if the installed client is missing. Use
`-Build` to refresh an existing build, especially after updating the server.
Client and server should use matching versions. The project-root `run.ps1`
continues to launch in-process single-player.

The dedicated server starts a fresh universe each time. The current TCP
protocol permits connections from anyone who can reach the tunnel and has no
account authentication. Desktop Save/Load remains an in-process feature.
