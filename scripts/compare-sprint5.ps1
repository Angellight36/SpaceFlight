param(
    [Parameter(Mandatory = $true)]
    [string] $Baseline,
    [int] $Maximum = 1000,
    [int] $Samples = 24
)

$ErrorActionPreference = 'Stop'
$root = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$base = (Resolve-Path $Baseline).Path
$revision = (& git -C $base rev-parse HEAD).Trim()
if ($LASTEXITCODE -ne 0 -or $revision -ne '63ecf747fb587f324052aea8a7a76d59413c898d') {
    throw 'Use a separate checkout at the starting 3D commit 63ecf74.'
}
$results = Join-Path $root 'build/reports/sprint5'
New-Item -ItemType Directory -Force $results | Out-Null
$init = Join-Path $results 'classpath.gradle'
@'
allprojects {
    afterEvaluate {
        if (rootProject == project) {
            tasks.register('writeSprintClasspath') {
                dependsOn tasks.named('benchmarkClasses')
                doLast {
                    file(project.property('sprintClasspathFile')).text = sourceSets.benchmark.runtimeClasspath.files.findAll { it.exists() }.collect { it.absolutePath }.join(File.pathSeparator)
                }
            }
        }
    }
}
'@ | Set-Content -Encoding utf8 $init

function Write-SprintClasspath([string] $Checkout, [string] $Destination) {
    Push-Location $Checkout
    try {
        & .\gradlew.bat -I $init "-PsprintClasspathFile=$Destination" writeSprintClasspath --console=plain
        if ($LASTEXITCODE -ne 0) { throw 'Gradle classpath generation failed.' }
    } finally {
        Pop-Location
    }
}

$baselineFile = Join-Path $results 'baseline-classpath.txt'
$currentFile = Join-Path $results 'sprint-classpath.txt'
Write-SprintClasspath $base $baselineFile
Write-SprintClasspath $root $currentFile
$baselineClasspath = Get-Content -Raw $baselineFile
$currentClasspath = Get-Content -Raw $currentFile
$harness = Join-Path $results 'baseline-harness'
New-Item -ItemType Directory -Force $harness | Out-Null
$source = Join-Path $root 'src/benchmark/java/com/angellight/spacegame/physics/SprintConstructionPhysicsBenchmark.java'
& javac -cp $baselineClasspath -d $harness $source
if ($LASTEXITCODE -ne 0) { throw 'Baseline harness compilation failed.' }

foreach ($branch in @('baseline', 'sprint')) {
    $classpath = if ($branch -eq 'baseline') { "$harness;$baselineClasspath" } else { $currentClasspath }
    & java '-Xmx1g' '-Djava.awt.headless=true' '-Dspaceflight.jolt.profile=true' -cp $classpath com.angellight.spacegame.physics.SprintConstructionPhysicsBenchmark $Maximum $Samples | Set-Content -Encoding utf8 (Join-Path $results "$branch-physics.txt")
    if ($LASTEXITCODE -ne 0) { throw "Physics benchmark failed for $branch." }
    & java '-Xmx1g' '-Djava.awt.headless=true' -cp $classpath com.angellight.spacegame.physics.ReferenceFrameBenchmark | Set-Content -Encoding utf8 (Join-Path $results "$branch-frames.txt")
    if ($LASTEXITCODE -ne 0) { throw "Frame benchmark failed for $branch." }
    & java '-Xmx1g' '-Djava.awt.headless=true' -cp $classpath com.angellight.spacegame.client.render.SceneRenderBenchmark | Set-Content -Encoding utf8 (Join-Path $results "$branch-render.txt")
    if ($LASTEXITCODE -ne 0) { throw "Rendering benchmark failed for $branch." }
}
Write-Output "Results are in $results"
