param([switch]$Clean, [switch]$Offline, [string[]]$GradleArguments = @())

$ErrorActionPreference = 'Stop'
$arguments = @('--console=plain', '-p', $PSScriptRoot)
if ($Offline) { $arguments += '--offline' }
if ($Clean) { $arguments += 'clean' }
$arguments += @('assemble', 'installDist', 'writeRuntimeClasspath')
& (Join-Path $PSScriptRoot 'gradlew.bat') @arguments @GradleArguments
if ($LASTEXITCODE -ne 0) { throw "Application build failed (Gradle exit $LASTEXITCODE)." }
