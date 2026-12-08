param([switch]$Online)

$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent (Split-Path -Parent $PSScriptRoot)
$evidenceRoot = $PSScriptRoot
$buildRoot = Join-Path $projectRoot 'build/investigations/r7-structural-damage-review'
$probeClasses = Join-Path $buildRoot 'classes'
$classpathInit = Join-Path $buildRoot 'test-runtime-classpath.init.gradle'
$diagnostics = Join-Path $buildRoot 'diagnostics'
$java = Get-Command java.exe -CommandType Application -ErrorAction SilentlyContinue | Select-Object -First 1
$javac = Get-Command javac.exe -CommandType Application -ErrorAction SilentlyContinue | Select-Object -First 1
if (-not $java -or -not $javac) { throw 'A JDK is required to replay the review probes.' }

$null = [IO.Directory]::CreateDirectory($buildRoot)
$null = [IO.Directory]::CreateDirectory($probeClasses)
$null = [IO.Directory]::CreateDirectory($diagnostics)
$initText = @'
gradle.projectsEvaluated {
    def currentProject = gradle.rootProject
    currentProject.tasks.register('printR7ReviewTestRuntimeClasspath') {
        doLast { println currentProject.sourceSets.test.runtimeClasspath.asPath }
    }
}
'@
[IO.File]::WriteAllText($classpathInit, $initText, [Text.UTF8Encoding]::new($false))

Push-Location -LiteralPath $projectRoot
try {
    $buildScript = Join-Path $projectRoot 'build.ps1'
    if ($Online) { & $buildScript } else { & $buildScript -Offline }
    if ($LASTEXITCODE -ne 0) { throw "Project build failed (exit $LASTEXITCODE)." }

    $compileArguments = @('--console=plain', 'compileTestJava')
    $classpathArguments = @('--quiet', '-I', $classpathInit, 'printR7ReviewTestRuntimeClasspath')
    if (-not $Online) {
        $compileArguments += '--offline'
        $classpathArguments += '--offline'
    }
    & (Join-Path $projectRoot 'gradlew.bat') @compileArguments
    if ($LASTEXITCODE -ne 0) { throw "Test helper compilation failed (exit $LASTEXITCODE)." }

    $classpathOutput = @(& (Join-Path $projectRoot 'gradlew.bat') @classpathArguments)
    if ($LASTEXITCODE -ne 0) { throw "Test runtime classpath query failed (exit $LASTEXITCODE)." }
    $testClasspath = $classpathOutput -join ''
    if ([string]::IsNullOrWhiteSpace($testClasspath)) { throw 'Gradle returned an empty test runtime classpath.' }

    $probeSources = @((Join-Path $evidenceRoot 'R7Probe.java'), (Join-Path $evidenceRoot 'R7LoadProbe.java'), (Join-Path $evidenceRoot 'R7CompatibilityProbe.java'), (Join-Path $evidenceRoot 'ProjectileRegressionProbe.java'))
    & $javac.Source '-cp' $testClasspath '-d' $probeClasses @probeSources
    if ($LASTEXITCODE -ne 0) { throw "Probe compilation failed (exit $LASTEXITCODE)." }
    $probeClasspath = "$probeClasses;$testClasspath"
    $errorFile = Join-Path $diagnostics 'hs_err_pid%p.log'

    function Invoke-R7ReviewProbe {
        param([string]$MainClass, [string[]]$Arguments = @())
        Write-Host "> $MainClass $($Arguments -join ' ')"
        & $java.Source "-XX:ErrorFile=$errorFile" '-cp' $probeClasspath $MainClass @Arguments
        if ($LASTEXITCODE -ne 0) { throw "$MainClass failed (exit $LASTEXITCODE)." }
    }

    Invoke-R7ReviewProbe 'com.angellight.spacegame.physics.R7Probe'
    Invoke-R7ReviewProbe 'com.angellight.spacegame.physics.R7LoadProbe'
    Invoke-R7ReviewProbe 'com.angellight.spacegame.network.ProjectileRegressionProbe'
    Invoke-R7ReviewProbe 'com.angellight.spacegame.physics.R7CompatibilityProbe' @('readSnapshot', (Join-Path $evidenceRoot 'baselineSnapshot.txt'))
    Invoke-R7ReviewProbe 'com.angellight.spacegame.physics.R7CompatibilityProbe' @('readSnapshot', (Join-Path $evidenceRoot 'r7Snapshot.txt'))
    Invoke-R7ReviewProbe 'com.angellight.spacegame.physics.R7CompatibilityProbe' @('readLegacySave', (Join-Path $evidenceRoot 'legacyWreckSave.txt'))
    Invoke-R7ReviewProbe 'com.angellight.spacegame.physics.R7CompatibilityProbe' @('readSolarSave', (Join-Path $evidenceRoot 'legacySolarSave.txt'))
} finally {
    Pop-Location
}
