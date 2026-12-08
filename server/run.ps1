param(
    [ValidateRange(1, 65535)]
    [int]$Port,
    [ValidateSet('solar-system', 'single-planet', 'empty-space')]
    [string]$Environment,
    [ValidateRange(1, 2147483647)]
    [int]$SnapshotHz,
    [ValidateRange(1, 2147483647)]
    [int]$PhysicsSubsteps,
    [switch]$Check
)

$ErrorActionPreference = 'Stop'

$releasePointer = Join-Path $PSScriptRoot 'current-release.txt'
if (-not (Test-Path -LiteralPath $releasePointer -PathType Leaf)) {
    throw 'No deployed release found. Run deploy-server.ps1 from the SpaceFlight project first.'
}
$release = [IO.File]::ReadAllText($releasePointer).Trim()
if ($release -notmatch '^[0-9]{8}T[0-9]{6}Z-[0-9a-f]{32}$') {
    throw 'The current release name is invalid. Redeploy SpaceFlight.'
}
$lib = Join-Path $PSScriptRoot "releases/$release/lib"
if (-not (Test-Path -LiteralPath (Join-Path $lib 'SpaceFlight.jar') -PathType Leaf)) {
    throw "SpaceFlight runtime is missing from $lib. Redeploy SpaceFlight."
}

$config = @{}
$configPath = Join-Path $PSScriptRoot 'server.psd1'
if (Test-Path -LiteralPath $configPath -PathType Leaf) {
    $config = Import-PowerShellDataFile -LiteralPath $configPath
}
if (-not $PSBoundParameters.ContainsKey('Port')) {
    $Port = 25565
    if ($config.ContainsKey('Port')) {
        if (-not [int]::TryParse([string]$config.Port, [ref]$Port) -or $Port -lt 1 -or $Port -gt 65535) {
            throw 'Set Port in server.psd1 to an integer from 1 to 65535.'
        }
    }
}
if (-not $PSBoundParameters.ContainsKey('Environment')) {
    $Environment = 'solar-system'
    if ($config.ContainsKey('Environment')) { $Environment = [string]$config.Environment }
}
if ($Environment -cnotin @('solar-system', 'single-planet', 'empty-space')) {
    throw 'Set Environment to solar-system, single-planet, or empty-space.'
}
if (-not $PSBoundParameters.ContainsKey('SnapshotHz')) {
    $SnapshotHz = 30
    if ($config.ContainsKey('SnapshotHz')) {
        if (-not [int]::TryParse([string]$config.SnapshotHz, [ref]$SnapshotHz) -or $SnapshotHz -lt 1) {
            throw 'Set SnapshotHz in server.psd1 to a positive integer.'
        }
    }
}

$java = Get-Command java.exe -CommandType Application -ErrorAction SilentlyContinue | Select-Object -First 1
$serverRoot = $PSScriptRoot
$diagnostics = Join-Path $serverRoot 'build/diagnostics'
$null = [IO.Directory]::CreateDirectory($diagnostics)
$errorFile = Join-Path $diagnostics 'hs_err_pid%p.log'
if (-not $PSBoundParameters.ContainsKey('PhysicsSubsteps') -and $config.ContainsKey('PhysicsSubsteps')) {
    if (-not [int]::TryParse([string]$config.PhysicsSubsteps, [ref]$PhysicsSubsteps) -or $PhysicsSubsteps -lt 1) {
        throw 'Set PhysicsSubsteps in server.psd1 to a positive integer.'
    }
}
$physicsOptions = @()
if ($PhysicsSubsteps -gt 0) { $physicsOptions += "-Dspaceflight.physicsSubsteps=$PhysicsSubsteps" }
if (-not $java) { throw 'Java 17 or newer is required. Put java.exe on the remote PATH.' }
$entryPoint = 'com.angellight.spacegame.network.ServerMain'
$classpath = Join-Path $lib '*'
if ($Check) {
    & $java.Source "-XX:ErrorFile=$errorFile" '-Djava.awt.headless=true' '-cp' $classpath $entryPoint '--help'
    if ($LASTEXITCODE -ne 0) { throw "SpaceFlight runtime check failed (Java exit $LASTEXITCODE)." }
    [Console]::WriteLine("Release $release is configured for 127.0.0.1:${Port} ($Environment), snapshots at $SnapshotHz Hz.")
    if ($PhysicsSubsteps -gt 0) { [Console]::WriteLine("Physics subdivision override: $PhysicsSubsteps per tick.") }
    else { [Console]::WriteLine('Physics subdivisions: shared gameplay default (reported at startup).') }
    return
}

$listeners = [Net.NetworkInformation.IPGlobalProperties]::GetIPGlobalProperties().GetActiveTcpListeners()
foreach ($listener in $listeners) {
    if ($listener.Port -eq $Port) {
        throw "TCP port $Port is already occupied by a listener at $listener. Stop the service using it or select another port."
    }
}

Push-Location -LiteralPath $PSScriptRoot
try {
    & $java.Source "-XX:ErrorFile=$errorFile" '-Djava.awt.headless=true' "-Dspaceflight.snapshotHz=$SnapshotHz" @physicsOptions '-cp' $classpath $entryPoint $Port "--environment=$Environment"
    if ($LASTEXITCODE -ne 0) { throw "SpaceFlight server exited with code $LASTEXITCODE." }
} finally {
    Pop-Location
}
