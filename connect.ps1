param(
    [ValidateNotNullOrEmpty()]
    [string]$ServerHost = 'angellight.ddns.net',
    [ValidateRange(1, 65535)]
    [int]$Port = 25565,
    [switch]$Build,
    [switch]$NoPause
)

$ErrorActionPreference = 'Stop'
$failed = $false
Push-Location -LiteralPath $PSScriptRoot
try {
    $lib = Join-Path $PSScriptRoot 'build/install/SpaceFlight/lib'
    $gameJar = Join-Path $lib 'SpaceFlight.jar'
    $engineJars = @(Get-ChildItem -LiteralPath $lib -Filter 'angellight-engine-*.jar' -File -ErrorAction SilentlyContinue)
    if ($Build -or -not (Test-Path -LiteralPath $gameJar -PathType Leaf) -or $engineJars.Count -eq 0) {
        & (Join-Path $PSScriptRoot 'build.ps1')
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
    Write-Host "Connecting to ${ServerHost}:$Port"
    & $java.Source "-XX:ErrorFile=$errorFile" '-cp' (Join-Path $lib '*') 'com.angellight.spacegame.network.ClientMain' $ServerHost $Port
    if ($LASTEXITCODE -ne 0) { throw "SpaceFlight client exited with code $LASTEXITCODE. Check the server address and whether it is running." }
} catch {
    [Console]::Error.WriteLine($_.Exception.Message)
    $failed = $true
} finally {
    Pop-Location
    if ($failed -and -not $NoPause -and -not [Console]::IsInputRedirected) {
        $null = Read-Host 'Press Enter to close'
    }
}
if ($failed) { exit 1 }
