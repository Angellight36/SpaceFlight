param([string[]]$GameArguments = @())

$ErrorActionPreference = 'Stop'
$classPathFile = Join-Path $PSScriptRoot 'build/runtime-classpath.txt'
if (-not (Test-Path -LiteralPath $classPathFile)) { throw 'Run build.ps1 before run.ps1.' }
$classPath = [IO.File]::ReadAllText($classPathFile).Trim()
Push-Location -LiteralPath $PSScriptRoot
try {
    & java -cp $classPath com.angellight.spacegame.Main @GameArguments
    if ($LASTEXITCODE -ne 0) { throw "Application exited with code $LASTEXITCODE." }
} finally { Pop-Location }
