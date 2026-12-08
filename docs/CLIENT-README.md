# SpaceFlight Client

Extract the complete ZIP into a writable folder. The client runs from that
folder without the source repository or Gradle.

The connection launcher requires Java 17 or newer with `java.exe` on `PATH`,
and Windows PowerShell 5.1 or PowerShell 7. From the extracted
`SpaceFlight-Client` folder, run:

```powershell
.\connect-client.ps1 -ServerHost angellight.ddns.net -Port 25565
```

The host and port default to `angellight.ddns.net` and `25565`. For a local
server, use `-ServerHost 127.0.0.1 -Port 25565`. The launcher checks the Java
version and starts the snapshot viewer. Close the viewer normally to disconnect.

The distribution also includes `bin/SpaceFlight.bat` for the desktop
single-player application. It uses the same Java runtime requirement.
