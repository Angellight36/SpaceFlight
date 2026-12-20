param(
    [Parameter(Mandatory = $true)]
    [string] $Baseline
)

$ErrorActionPreference = 'Stop'
$root = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$baselineRoot = (Resolve-Path $Baseline).Path
$expected = '2ad40171aaba11780d5a00ca30429ee92c2ac771'
$actual = (& git -C $baselineRoot rev-parse HEAD).Trim()
if ($LASTEXITCODE -ne 0 -or $actual -ne $expected) {
    throw "The baseline checkout must be at $expected."
}
$results = Join-Path $root 'build/reports/jolt-migration'
New-Item -ItemType Directory -Force $results | Out-Null
$init = Join-Path $results 'classpath.gradle'
@'
allprojects {
    afterEvaluate {
        if (rootProject == project) {
            tasks.register('writeMigrationClasspath') {
                dependsOn tasks.named('benchmarkClasses')
                doLast {
                    file(project.property('migrationClasspathFile')).text = sourceSets.benchmark.runtimeClasspath.files.findAll { it.exists() }.collect { it.absolutePath }.join(File.pathSeparator)
                }
            }
        }
    }
}
'@ | Set-Content -Encoding utf8 $init

function Write-MigrationClasspath([string] $Checkout, [string] $Destination) {
    Push-Location $Checkout
    try {
        & .\gradlew.bat -I $init "-PmigrationClasspathFile=$Destination" writeMigrationClasspath --console=plain
        if ($LASTEXITCODE -ne 0) { throw 'Gradle classpath generation failed.' }
    } finally {
        Pop-Location
    }
}

$baselineClasspathFile = Join-Path $results 'baseline-classpath.txt'
$currentClasspathFile = Join-Path $results '3d-classpath.txt'
Write-MigrationClasspath $baselineRoot $baselineClasspathFile
Write-MigrationClasspath $root $currentClasspathFile
$baselineClasspath = Get-Content -Raw $baselineClasspathFile
$currentClasspath = Get-Content -Raw $currentClasspathFile
$harness = Join-Path $results 'baseline-harness'
New-Item -ItemType Directory -Force $harness | Out-Null
$source = Join-Path $root 'src/benchmark/java/com/angellight/spacegame/physics'
& javac -cp $baselineClasspath -d $harness (Join-Path $source 'MigrationPhysicsBenchmark.java') (Join-Path $source 'CelestialSimulationBenchmark.java')
if ($LASTEXITCODE -ne 0) { throw 'Baseline harness compilation failed.' }

foreach ($branch in @('baseline', '3d')) {
    $classpath = if ($branch -eq 'baseline') { "$harness;$baselineClasspath" } else { $currentClasspath }
    foreach ($mode in @('native', 'full')) {
        $destination = Join-Path $results "$branch-$mode.txt"
        & java '-Djava.awt.headless=true' '-Dspaceflight.jolt.profile=true' -cp $classpath com.angellight.spacegame.physics.MigrationPhysicsBenchmark 3 100 $mode | Set-Content -Encoding utf8 $destination
        if ($LASTEXITCODE -ne 0) { throw "Physics benchmark failed for $branch $mode." }
    }
    $destination = Join-Path $results "$branch-celestial.txt"
    & java '-Djava.awt.headless=true' -cp $classpath com.angellight.spacegame.physics.CelestialSimulationBenchmark | Set-Content -Encoding utf8 $destination
    if ($LASTEXITCODE -ne 0) { throw "Celestial benchmark failed for $branch." }
    $destination = Join-Path $results "$branch-frames.txt"
    & java '-Djava.awt.headless=true' -cp $classpath com.angellight.spacegame.physics.ReferenceFrameBenchmark | Set-Content -Encoding utf8 $destination
    if ($LASTEXITCODE -ne 0) { throw "Frame benchmark failed for $branch." }
}
$destination = Join-Path $results '3d-rendering.txt'
& java '-Djava.awt.headless=true' -cp $currentClasspath com.angellight.spacegame.client.render.SceneRenderBenchmark | Set-Content -Encoding utf8 $destination
if ($LASTEXITCODE -ne 0) { throw 'Rendering benchmark failed.' }
Write-Output "Results: $results"
