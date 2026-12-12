param([string[]]$GameArguments = @())

$ErrorActionPreference = 'Stop'
$classPathFile = Join-Path $PSScriptRoot 'build/runtime-classpath.txt'
if (-not (Test-Path -LiteralPath $classPathFile)) { throw 'Run build.ps1 before run.ps1.' }
$classPath = [IO.File]::ReadAllText($classPathFile).Trim()
$java = Get-Command java.exe -CommandType Application -ErrorAction SilentlyContinue | Select-Object -First 1
if (-not $java) { throw 'Java 17 or newer is required. Put java.exe on your PATH.' }
$diagnostics = Join-Path $PSScriptRoot 'build/diagnostics'
$null = [IO.Directory]::CreateDirectory($diagnostics)
$errorFile = Join-Path $diagnostics 'hs_err_pid%p.log'
Push-Location -LiteralPath $PSScriptRoot
try {
    & $java.Source "-XX:ErrorFile=$errorFile" '-cp' $classPath 'com.angellight.spacegame.app.Main' @GameArguments
    if ($LASTEXITCODE -ne 0) { throw "Application exited with code $LASTEXITCODE." }
} finally { Pop-Location }
