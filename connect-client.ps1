[CmdletBinding()]
param(
    [ValidateNotNullOrEmpty()]
    [string]$ServerHost = 'angellight.ddns.net',
    [ValidateRange(1, 65535)]
    [int]$Port = 25565
)

$ErrorActionPreference = 'Stop'
$lib = Join-Path $PSScriptRoot 'lib'
$gameJar = Join-Path $lib 'SpaceFlight.jar'
$engineJars = @(Get-ChildItem -LiteralPath $lib -Filter 'angellight-engine-*.jar' -File -ErrorAction SilentlyContinue)
if (-not (Test-Path -LiteralPath $gameJar -PathType Leaf) -or $engineJars.Count -eq 0) {
    throw 'The client runtime is incomplete. Extract the complete SpaceFlight-Client ZIP before launching it.'
}

$java = Get-Command java.exe -CommandType Application -ErrorAction SilentlyContinue | Select-Object -First 1
if (-not $java) { throw 'Java 17 or newer is required. Put java.exe on your PATH.' }
$version = @(& $java.Source --version)
if ($LASTEXITCODE -ne 0 -or $version.Count -eq 0 -or $version[0] -notmatch '^(openjdk|java)\s+([0-9]+)([.\s+_-]|$)' -or [int]$Matches[2] -lt 17) {
    throw 'The client requires Java 17 or newer.'
}

$diagnostics = Join-Path $PSScriptRoot 'build/diagnostics'
$null = [IO.Directory]::CreateDirectory($diagnostics)
$errorFile = Join-Path $diagnostics 'hs_err_pid%p.log'
$classPath = Join-Path $lib '*'
Write-Host "Connecting to ${ServerHost}:$Port"
Push-Location -LiteralPath $PSScriptRoot
try {
    & $java.Source "-XX:ErrorFile=$errorFile" '-cp' $classPath 'com.angellight.spacegame.network.ClientMain' $ServerHost $Port
    if ($LASTEXITCODE -ne 0) { throw "SpaceFlight client exited with code $LASTEXITCODE." }
} finally {
    Pop-Location
}
