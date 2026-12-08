param([switch]$Clean, [switch]$Offline, [string[]]$GradleArguments = @())

$ErrorActionPreference = 'Stop'
$diagnostics = Join-Path $PSScriptRoot 'build/diagnostics'
$null = [IO.Directory]::CreateDirectory($diagnostics)
$arguments = @('--console=plain', '-p', $PSScriptRoot)
if ($Offline) { $arguments += '--offline' }
if ($Clean) { $arguments += 'clean' }
$arguments += @('build', 'installDist', 'writeRuntimeClasspath')
Push-Location -LiteralPath $PSScriptRoot
try {
    & (Join-Path $PSScriptRoot 'gradlew.bat') @arguments @GradleArguments
    if ($LASTEXITCODE -ne 0) { throw "Application verification failed (Gradle exit $LASTEXITCODE)." }
} finally {
    Pop-Location
}
