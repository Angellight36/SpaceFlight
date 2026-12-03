# Edit spaceflight-progress.json to add or reorder lists and tasks.
[CmdletBinding()]
param([Parameter(Position=0)][string]$Action = 'show', [Parameter(Position=1)][string]$Objective)
$ErrorActionPreference = 'Stop'
$progressPath = Join-Path $PSScriptRoot 'spaceflight-progress.json'
$state = Get-Content -LiteralPath $progressPath -Raw -Encoding UTF8 | ConvertFrom-Json
$sections = @{}
$tasks = @{}
foreach ($section in $state.lists) {
    if (!$section.key -or !$section.title -or $section.tasks -isnot [array] -or $sections.ContainsKey($section.key)) {
        throw 'Each list needs a unique key, title and tasks array.'
    }
    $sections[$section.key] = $section
    foreach ($task in $section.tasks) {
        if ($task.id -isnot [string] -or !$task.id.Trim() -or !$task.name -or $task.done -isnot [bool] -or $tasks.ContainsKey($task.id)) {
            throw 'Each task needs a unique string ID, a name and a boolean done value.'
        }
        $tasks[$task.id] = @{ Task = $task; Section = $section }
    }
}

function Save-Progress {
    $temp = "$progressPath.tmp"
    [System.IO.File]::WriteAllText($temp, ($state | ConvertTo-Json -Depth 8), [System.Text.UTF8Encoding]::new($false))
    Move-Item -LiteralPath $temp -Destination $progressPath -Force
}

function Show-Section($Section) {
    $count = @($Section.tasks | Where-Object { $_.done }).Count
    $total = $Section.tasks.Count
    $pct = 0
    $filled = 0
    if ($total -gt 0) {
        $pct = [int][Math]::Round(100 * $count / $total)
        $filled = [int][Math]::Round(24 * $count / $total)
    }
    Write-Host ''
    Write-Host "## $($Section.title)  ($count/$total - $pct%)" -ForegroundColor Cyan
    Write-Host ('[' + ('#' * $filled) + ('.' * (24 - $filled)) + ']') -ForegroundColor Green
    $next = $Section.tasks | Where-Object { !$_.done } | Select-Object -First 1
    foreach ($task in $Section.tasks) {
        $mark = if ($task.done) { '[x]' } else { '[ ]' }
        $color = if ($task.done) { 'DarkGray' } elseif ($task -eq $next) { 'Yellow' } else { 'White' }
        $suffix = if ($task -eq $next) { '  <-- NEXT' } else { '' }
        Write-Host ("  {0,-5} {1} {2}{3}" -f $task.id, $mark, $task.name, $suffix) -ForegroundColor $color
        if ($task.description) { Write-Host ('            ' + $task.description) -ForegroundColor DarkGray }
    }
}

switch ($Action.ToLowerInvariant().TrimStart('.','-')) {
    { $_ -in @('complete','undo') } {
        if (!$Objective -or !$tasks.ContainsKey($Objective)) { throw "Unknown task ID '$Objective'." }
        $entry = $tasks[$Objective]
        $entry.Task.done = $_ -eq 'complete'
        Save-Progress
        Show-Section $entry.Section
        break
    }
    'show' {
        if ($Objective -and !$sections.ContainsKey($Objective)) {
            throw "Unknown list '$Objective'. Available lists: $($sections.Keys -join ', ')."
        }
        Write-Host "# $($state.title)" -ForegroundColor Cyan
        foreach ($section in $state.lists) {
            if (!$Objective -or $section.key -eq $Objective) { Show-Section $section }
        }
    }
    'next' {
        foreach ($section in $state.lists) {
            $next = $section.tasks | Where-Object { !$_.done } | Select-Object -First 1
            if ($null -eq $next) { Write-Host "$($section.key) - all complete"; continue }
            Write-Host "$($next.id) $($next.name)" -ForegroundColor Yellow
        }
    }
    'help' {
        Write-Host 'Edit spaceflight-progress.json to add tasks, add lists or change progress.'
        Write-Host 'Existing actions are show [list key], next, complete <id>, undo <id>, and help.'
    }
    default { throw "Unknown action: $Action. Try help." }
}
