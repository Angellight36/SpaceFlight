# Dot-source this file to register commands in the current PowerShell session.
$global:SpaceFlightTaskListScript = Join-Path $PSScriptRoot 'tasklist.ps1'
function global:tasklist { & $global:SpaceFlightTaskListScript @args }
function global:tasklist.show { & $global:SpaceFlightTaskListScript show @args }
function global:tasklist.complete { & $global:SpaceFlightTaskListScript complete @args }
function global:tasklist.undo { & $global:SpaceFlightTaskListScript undo @args }
function global:tasklist.next { & $global:SpaceFlightTaskListScript next @args }
function global:tasklist.help { & $global:SpaceFlightTaskListScript help @args }
