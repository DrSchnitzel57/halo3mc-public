<#
.SYNOPSIS
    Launches CouchCraft 2-player multi-process split-screen (Campaign & Custom Games).
    Player 1 runs as Master Chief (top/left window, Controller 0 or KB+M).
    Player 2 runs as Arbiter (bottom/right window, Controller 1, isolated run dir).

.EXAMPLE
    .\tools\splitscreen.ps1 -Layout horizontal
    .\tools\splitscreen.ps1 -Layout vertical -P1Gamepad 0 -P2Gamepad 1
#>
param(
    [ValidateSet('horizontal', 'vertical')]
    [string]$Layout = 'horizontal',
    [int]$P1Gamepad = 0,
    [int]$P2Gamepad = 1
)

$ErrorActionPreference = 'Stop'
$RepoRoot = Split-Path -Parent $PSScriptRoot
$FabricDir = Join-Path $RepoRoot 'fabric'

$LocalJson = Join-Path $RepoRoot 'private\local.json'
$JavaHome = $env:JAVA_HOME
if ((Test-Path -LiteralPath $LocalJson) -and -not $JavaHome) {
    $cfg = Get-Content -Raw -LiteralPath $LocalJson | ConvertFrom-Json
    if ($cfg.javaHome) { $JavaHome = $cfg.javaHome }
}
if ($JavaHome) { $env:JAVA_HOME = $JavaHome }

$p1Slot = if ($Layout -eq 'horizontal') { 'top' } else { 'left' }
$p2Slot = if ($Layout -eq 'horizontal') { 'bottom' } else { 'right' }

Write-Host "Starting CouchCraft 2-Player Split-Screen ($Layout)..." -ForegroundColor Cyan
Write-Host "  P1 (Master Chief): -Dhalo3mc.split=$p1Slot -Dhalo3mc.gamepad=$P1Gamepad"
Write-Host "  P2 (Arbiter):      -Dhalo3mc.split=$p2Slot -Dhalo3mc.gamepad=$P2Gamepad"
Write-Host "Host your Survival Campaign or Custom Games lobby in P1, Open to LAN, and join in P2!" -ForegroundColor Yellow

$gradle = Join-Path $FabricDir 'gradlew.bat'
Start-Process -FilePath $gradle -WorkingDirectory $FabricDir -ArgumentList @(
    'runClient',
    "-Dhalo3mc.split=$p1Slot",
    "-Dhalo3mc.gamepad=$P1Gamepad"
)
Start-Sleep -Seconds 4
Start-Process -FilePath $gradle -WorkingDirectory $FabricDir -ArgumentList @(
    'runClient',
    "-Dhalo3mc.split=$p2Slot",
    "-Dhalo3mc.gamepad=$P2Gamepad",
    '--args=--username Arbiter_P2'
)
