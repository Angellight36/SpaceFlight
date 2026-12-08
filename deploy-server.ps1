param(
    [switch]$Offline,
    [switch]$NoPause
)

$ErrorActionPreference = 'Stop'
$sshOptions = @('-o', 'BatchMode=yes', '-o', 'ConnectTimeout=10', '-o', 'ClearAllForwardings=yes')
$remoteHost = 'friend-server'

function Invoke-Remote([string]$Script) {
    $encoded = [Convert]::ToBase64String([Text.Encoding]::Unicode.GetBytes($Script))
    & ssh.exe @sshOptions -T $remoteHost powershell.exe -NoProfile -NonInteractive -EncodedCommand $encoded
    if ($LASTEXITCODE -ne 0) { throw "Remote command failed on $remoteHost (SSH exit $LASTEXITCODE)." }
}

$failed = $false
$archive = $null
try {
    Write-Host 'Building the SpaceFlight runtime.'
    & (Join-Path $PSScriptRoot 'build.ps1') -Offline:$Offline
    $lib = Join-Path $PSScriptRoot 'build/install/SpaceFlight/lib'
    if (-not (Test-Path -LiteralPath (Join-Path $lib 'SpaceFlight.jar') -PathType Leaf)) {
        throw 'The build did not produce the SpaceFlight runtime.'
    }

    Write-Host "Checking Java on $remoteHost."
    Invoke-Remote @'
$ErrorActionPreference = 'Stop'
$ProgressPreference = 'SilentlyContinue'
try {
    $java = Get-Command java.exe -CommandType Application -ErrorAction SilentlyContinue | Select-Object -First 1
    if (-not $java) { throw 'Java 17 or newer is required. Put java.exe on the remote PATH.' }
    $diagnostics = 'C:\SpaceFlight\build\diagnostics'
    $null = [IO.Directory]::CreateDirectory($diagnostics)
    $errorFile = Join-Path $diagnostics 'hs_err_pid%p.log'
    $version = @(& $java.Source "-XX:ErrorFile=$errorFile" --version)
    if ($LASTEXITCODE -ne 0 -or $version.Count -eq 0 -or $version[0] -notmatch '^(openjdk|java)\s+([0-9]+)([.\s+_-]|$)' -or [int]$Matches[2] -lt 17) {
        throw 'The remote java.exe must be Java 17 or newer.'
    }
    [Console]::WriteLine($version[0])
    $null = [IO.Directory]::CreateDirectory('C:\SpaceFlight\releases')
} catch {
    [Console]::Error.WriteLine($_.Exception.Message)
    exit 1
}
'@

    $release = [DateTime]::UtcNow.ToString("yyyyMMdd'T'HHmmss'Z'", [Globalization.CultureInfo]::InvariantCulture) + '-' + [guid]::NewGuid().ToString('N')
    $archive = Join-Path ([IO.Path]::GetTempPath()) "spaceflight-$release.zip"
    Compress-Archive -LiteralPath @($lib, (Join-Path $PSScriptRoot 'server/run.ps1')) -DestinationPath $archive
    $hash = (Get-FileHash -LiteralPath $archive -Algorithm SHA256).Hash
    Write-Host "Uploading SpaceFlight release $release."
    & scp.exe @sshOptions $archive "${remoteHost}:C:/SpaceFlight/.upload-$release.zip"
    if ($LASTEXITCODE -ne 0) { throw "Upload failed (SCP exit $LASTEXITCODE)." }

    # Only the release identifier and checksum are inserted into the remote script.
    $install = @'
$ErrorActionPreference = 'Stop'
$ProgressPreference = 'SilentlyContinue'
$root = 'C:\SpaceFlight'
$release = '__RELEASE__'
$expectedHash = '__SHA256__'
$archive = Join-Path $root ".upload-$release.zip"
$target = Join-Path $root "releases/$release"
$diagnostics = Join-Path $root 'build/diagnostics'
$launcherTemp = Join-Path $root ".run-$release.ps1"
$pointerTemp = Join-Path $root ".current-$release.txt"

function Publish-File([string]$Source, [string]$Destination) {
    if ([IO.File]::Exists($Destination)) {
        [IO.File]::Replace($Source, $Destination, [NullString]::Value)
    } else {
        [IO.File]::Move($Source, $Destination)
    }
}

try {
    if ((Get-FileHash -LiteralPath $archive -Algorithm SHA256).Hash -ne $expectedHash) {
        throw 'The uploaded archive failed SHA-256 verification.'
    }
    if (Test-Path -LiteralPath $target) { throw 'The candidate release directory already exists.' }
    Expand-Archive -LiteralPath $archive -DestinationPath $target
    $null = [IO.Directory]::CreateDirectory($diagnostics)
    $errorFile = Join-Path $diagnostics 'hs_err_pid%p.log'
    $candidateLauncher = Join-Path $target 'run.ps1'
    $classpath = Join-Path $target 'lib/*'
    & java.exe "-XX:ErrorFile=$errorFile" '-Djava.awt.headless=true' '-cp' $classpath 'com.angellight.spacegame.network.ServerMain' '--help'
    if ($LASTEXITCODE -ne 0) { throw "The uploaded server failed its Java startup check (exit $LASTEXITCODE)." }

    [IO.File]::Copy($candidateLauncher, $launcherTemp)
    [IO.File]::WriteAllText($pointerTemp, $release)
    Publish-File $launcherTemp (Join-Path $root 'run.ps1')
    Publish-File $pointerTemp (Join-Path $root 'current-release.txt')
    [Console]::WriteLine("Installed $release in $root. Start it separately with $root\run.ps1.")
} catch {
    [Console]::Error.WriteLine($_.Exception.Message)
    exit 1
} finally {
    foreach ($temporaryFile in @($archive, $launcherTemp, $pointerTemp)) {
        if ([IO.File]::Exists($temporaryFile)) { [IO.File]::Delete($temporaryFile) }
    }
}
'@
    Invoke-Remote ($install.Replace('__RELEASE__', $release).Replace('__SHA256__', $hash))
} catch {
    [Console]::Error.WriteLine($_.Exception.Message)
    $failed = $true
} finally {
    if ($archive -and [IO.File]::Exists($archive)) { [IO.File]::Delete($archive) }
    if (-not $NoPause -and -not [Console]::IsInputRedirected) {
        $null = Read-Host 'Press Enter to close'
    }
}
if ($failed) { exit 1 }
