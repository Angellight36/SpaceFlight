# Import existing engine archives. This script never invokes an engine build.
[CmdletBinding()]
param(
    [string]$EngineProjectRoot,
    [string]$BinaryJar,
    [string]$SourcesJar,
    [string]$JavadocJar,
    [switch]$Offline
)

$ErrorActionPreference = 'Stop'
$projectRoot = [IO.Path]::GetFullPath($PSScriptRoot)
$propertiesPath = Join-Path $projectRoot 'gradle.properties'
if (-not (Test-Path -LiteralPath $propertiesPath -PathType Leaf)) {
    throw 'Expected gradle.properties beside update-engine.ps1.'
}
if ($BinaryJar -or $SourcesJar) {
    if (-not $BinaryJar -or -not $SourcesJar) { throw 'Supply both BinaryJar and SourcesJar from the same engine build.' }
} else {
    if (-not $EngineProjectRoot) { $EngineProjectRoot = Join-Path $projectRoot '../Engine' }
    $BinaryJar = Join-Path $EngineProjectRoot 'dist/angellight-engine.jar'
    $SourcesJar = Join-Path $EngineProjectRoot 'dist/angellight-engine-sources.jar'
    $candidateDocs = Join-Path $EngineProjectRoot 'dist/angellight-engine-javadoc.jar'
    if (Test-Path -LiteralPath $candidateDocs -PathType Leaf) { $JavadocJar = $candidateDocs }
}

Add-Type -AssemblyName System.IO.Compression.FileSystem
function Assert-ArchiveEntry {
    param([string]$Path, [string]$Entry)
    if (-not (Test-Path -LiteralPath $Path -PathType Leaf)) {
        throw "Built artifact missing: $Path. Build the engine explicitly before importing it."
    }
    $archive = [IO.Compression.ZipFile]::OpenRead([IO.Path]::GetFullPath($Path))
    try {
        if ($null -eq $archive.GetEntry($Entry)) { throw "Expected $Entry in $Path." }
    } finally { $archive.Dispose() }
}
Assert-ArchiveEntry $BinaryJar 'com/angellight/engine/geometry/Position.class'
Assert-ArchiveEntry $SourcesJar 'com/angellight/engine/geometry/Position.java'
if ($JavadocJar) { Assert-ArchiveEntry $JavadocJar 'index.html' }

$binaryHash = (Get-FileHash -LiteralPath $BinaryJar -Algorithm SHA256).Hash.ToLowerInvariant()
$sourcesHash = (Get-FileHash -LiteralPath $SourcesJar -Algorithm SHA256).Hash.ToLowerInvariant()
# Documentation-only changes must refresh IDE caches too.
$version = 'engine-' + $binaryHash.Substring(0, 12) + '-' + $sourcesHash.Substring(0, 8)
$properties = [IO.File]::ReadAllText($propertiesPath)
if ([regex]::Matches($properties, '(?m)^engineVersion=[^\r\n]*').Count -ne 1) {
    throw 'Expected exactly one engineVersion property.'
}

function Set-ImportedFile {
    param([string]$Destination, [string]$Source, [string]$Text)
    $resolved = [IO.Path]::GetFullPath($Destination)
    if (-not $resolved.StartsWith($projectRoot + [IO.Path]::DirectorySeparatorChar, [StringComparison]::OrdinalIgnoreCase)) {
        throw "Import destination is outside the project: $resolved"
    }
    $ancestor = Split-Path -Parent $resolved
    while ($ancestor -and $ancestor -ne $projectRoot) {
        if ((Test-Path -LiteralPath $ancestor) -and
                ((Get-Item -LiteralPath $ancestor -Force).Attributes -band [IO.FileAttributes]::ReparsePoint)) {
            throw "Import destination contains a link: $ancestor"
        }
        $ancestor = Split-Path -Parent $ancestor
    }
    if (Test-Path -LiteralPath $resolved) {
        if ($Source -and (Get-FileHash -LiteralPath $Source).Hash -eq (Get-FileHash -LiteralPath $resolved).Hash) { return }
        if (-not $Source -and [IO.File]::ReadAllText($resolved) -eq $Text) { return }
    }
    New-Item -ItemType Directory -Path (Split-Path -Parent $resolved) -Force | Out-Null
    $temporary = $resolved + '.import-' + [guid]::NewGuid().ToString('N')
    try {
        if ($Source) { Copy-Item -LiteralPath $Source -Destination $temporary }
        else { [IO.File]::WriteAllText($temporary, $Text, (New-Object Text.UTF8Encoding($false))) }
        if (Test-Path -LiteralPath $resolved) {
            $backup = $temporary + '.previous'
            [IO.File]::Replace($temporary, $resolved, $backup)
            Remove-Item -LiteralPath $backup -Force
        } else { [IO.File]::Move($temporary, $resolved) }
    } finally {
        if (Test-Path -LiteralPath $temporary) { Remove-Item -LiteralPath $temporary -Force }
    }
}

$artifactRoot = Join-Path $projectRoot "lib/repository/com/angellight/angellight-engine/$version"
$artifactBase = Join-Path $artifactRoot "angellight-engine-$version"
Set-ImportedFile -Destination ($artifactBase + '.jar') -Source $BinaryJar
Set-ImportedFile -Destination ($artifactBase + '-sources.jar') -Source $SourcesJar
if ($JavadocJar) { Set-ImportedFile -Destination ($artifactBase + '-javadoc.jar') -Source $JavadocJar }
$pom = '<project xmlns="http://maven.apache.org/POM/4.0.0"><modelVersion>4.0.0</modelVersion>' +
    "<groupId>com.angellight</groupId><artifactId>angellight-engine</artifactId><version>$version</version></project>"
Set-ImportedFile -Destination ($artifactBase + '.pom') -Text $pom
foreach ($artifact in @(Get-ChildItem -LiteralPath $artifactRoot -File | Where-Object { $_.Extension -in @('.jar', '.pom') })) {
    $checksum = (Get-FileHash -LiteralPath $artifact.FullName -Algorithm SHA256).Hash.ToLowerInvariant()
    Set-ImportedFile -Destination ($artifact.FullName + '.sha256') -Text $checksum
}
if ((Get-FileHash -LiteralPath ($artifactBase + '.jar')).Hash.ToLowerInvariant() -ne $binaryHash -or
        (Get-FileHash -LiteralPath ($artifactBase + '-sources.jar')).Hash.ToLowerInvariant() -ne $sourcesHash) {
    throw 'The engine artifacts changed during import. The active version was not replaced.'
}
$updatedProperties = [regex]::Replace($properties, '(?m)^engineVersion=[^\r\n]*', "engineVersion=$version")
Set-ImportedFile -Destination $propertiesPath -Text $updatedProperties

$versionRoot = [IO.Path]::GetFullPath((Join-Path $projectRoot 'lib/repository/com/angellight/angellight-engine'))
$versionPrefix = $versionRoot + [IO.Path]::DirectorySeparatorChar
if (Test-Path -LiteralPath $versionRoot -PathType Container) {
    if (((Get-Item -LiteralPath $versionRoot -Force).Attributes -band [IO.FileAttributes]::ReparsePoint) -ne 0) {
        throw "Engine repository version root is a link: $versionRoot"
    }
    $removedVersions = 0
    foreach ($oldVersion in Get-ChildItem -LiteralPath $versionRoot -Directory) {
        if ($oldVersion.Name -eq $version -or $oldVersion.Name -notmatch '^engine-[0-9a-f]{12}-[0-9a-f]{8}$') { continue }
        $oldVersionPath = [IO.Path]::GetFullPath($oldVersion.FullName)
        if (-not $oldVersionPath.StartsWith($versionPrefix, [StringComparison]::OrdinalIgnoreCase)) {
            throw "Engine version directory is outside the repository: $oldVersionPath"
        }
        if (((Get-Item -LiteralPath $oldVersionPath -Force).Attributes -band [IO.FileAttributes]::ReparsePoint) -ne 0) {
            throw "Engine version directory is a link: $oldVersionPath"
        }
        Remove-Item -LiteralPath $oldVersionPath -Recurse -Force
        $removedVersions++
    }
    Write-Host "Removed $removedVersions superseded engine versions from lib/repository."
}
Write-Host "Imported com.angellight:angellight-engine:$version"
Write-Host 'Binary and sources are paired in lib/repository. No build or network access was used.'
