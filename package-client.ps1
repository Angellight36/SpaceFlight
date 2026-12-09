[CmdletBinding()]
param([switch]$Offline)

$ErrorActionPreference = 'Stop'
$projectRoot = [IO.Path]::GetFullPath($PSScriptRoot)
$archiveDirectory = Join-Path $projectRoot 'build/distributions'
$archive = Join-Path $archiveDirectory 'SpaceFlight-Client.zip'
$publishTemp = Join-Path $archiveDirectory 'SpaceFlight-Client.publish.zip'
$publishBackup = Join-Path $archiveDirectory 'SpaceFlight-Client.previous.zip'
$destination = Join-Path $projectRoot 'dist/SpaceFlight-Client.zip'
$gradle = Join-Path $projectRoot 'gradlew.bat'
$failed = $false
$pushedLocation = $false

try {
    $null = [IO.Directory]::CreateDirectory($archiveDirectory)
    $null = [IO.Directory]::CreateDirectory((Split-Path -Parent $destination))
    $null = [IO.Directory]::CreateDirectory((Join-Path $projectRoot 'build/diagnostics'))
    foreach ($generatedFile in @($archive, $publishTemp, $publishBackup)) {
        if ([IO.File]::Exists($generatedFile)) { [IO.File]::Delete($generatedFile) }
    }

    Push-Location -LiteralPath $projectRoot
    $pushedLocation = $true
    $arguments = @('--console=plain', '-p', $projectRoot)
    if ($Offline) { $arguments += '--offline' }
    $arguments += @('assemble', 'distZip')
    & $gradle @arguments
    if ($LASTEXITCODE -ne 0) { throw "Gradle client build failed (exit $LASTEXITCODE)." }
    if (-not [IO.File]::Exists($archive)) { throw 'Gradle completed without creating the client archive.' }

    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $zip = [IO.Compression.ZipFile]::OpenRead($archive)
    try {
        $entryNames = @($zip.Entries | ForEach-Object { $_.FullName })
        foreach ($requiredEntry in @('SpaceFlight-Client/connect-client.ps1', 'SpaceFlight-Client/README.md', 'SpaceFlight-Client/lib/SpaceFlight.jar', 'SpaceFlight-Client/bin/SpaceFlight.bat')) {
            if ($entryNames -notcontains $requiredEntry) { throw "The client archive is missing $requiredEntry." }
        }
        $engineEntries = @($zip.Entries | Where-Object { $_.FullName -match '^SpaceFlight-Client/lib/angellight-engine-.+\.jar$' })
        if ($engineEntries.Count -eq 0) { throw 'The client archive has no engine runtime dependency.' }
        $forbiddenEntries = @($zip.Entries | Where-Object { $_.FullName -match '(^|/)(server/|\.gradle/)|\.java$|\.jfr$|\.csv\.gz$|hs_err_pid.*\.log$|\.save$' })
        if ($forbiddenEntries.Count -gt 0) { throw "The client archive includes an unexpected development or server file: $($forbiddenEntries[0].FullName)." }
    } finally {
        $zip.Dispose()
    }

    [IO.File]::Copy($archive, $publishTemp)
    $archiveHash = (Get-FileHash -LiteralPath $archive -Algorithm SHA256).Hash
    $publishHash = (Get-FileHash -LiteralPath $publishTemp -Algorithm SHA256).Hash
    if ($archiveHash -ne $publishHash) { throw 'The client archive changed while it was being published.' }
    if ([IO.File]::Exists($destination)) {
        [IO.File]::Replace($publishTemp, $destination, $publishBackup)
        [IO.File]::Delete($publishBackup)
    } else {
        [IO.File]::Move($publishTemp, $destination)
    }
    Write-Host "Created $destination"
    Write-Host "SHA-256: $archiveHash"
} catch {
    [Console]::Error.WriteLine("Client packaging failed: $($_.Exception.Message)")
    $failed = $true
} finally {
    if ($pushedLocation) { Pop-Location }
    if ([IO.File]::Exists($publishTemp)) { [IO.File]::Delete($publishTemp) }
    if ([IO.File]::Exists($publishBackup)) { [IO.File]::Delete($publishBackup) }
}

if ($failed) { exit 1 }
