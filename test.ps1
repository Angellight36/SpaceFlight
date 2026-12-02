param([switch]$Clean, [switch]$Offline, [string[]]$GradleArguments = @())

$ErrorActionPreference = 'Stop'
$arguments = @('--console=plain', '-p', $PSScriptRoot)
if ($Offline) { $arguments += '--offline' }
if ($Clean) { $arguments += 'clean' }
$arguments += @('build', 'installDist', 'writeRuntimeClasspath')
& (Join-Path $PSScriptRoot 'gradlew.bat') @arguments @GradleArguments
if ($LASTEXITCODE -ne 0) { throw "Application verification failed (Gradle exit $LASTEXITCODE)." }
