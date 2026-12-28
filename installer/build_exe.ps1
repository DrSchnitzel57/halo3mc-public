<#
.SYNOPSIS
    Builds a standalone Windows GUI executable (dist/halo3mc-setup.exe) via PyInstaller.
    Requires the repo .venv with PyInstaller installed (pip install pyinstaller).
#>
param(
    [string]$MainJar = ''
)

$ErrorActionPreference = 'Stop'
$RepoRoot = Split-Path -Parent $PSScriptRoot
$Python = Join-Path $RepoRoot '.venv\Scripts\python.exe'
if (-not (Test-Path -LiteralPath $Python)) { $Python = 'python' }

$argsList = @(
    '-m', 'PyInstaller',
    '--noconfirm',
    '--onefile',
    '--windowed',
    '--name', 'halo3mc-setup',
    '--paths', $RepoRoot,
    '--add-data', "$RepoRoot\converter\h3ek\heavy.txt;converter\h3ek",
    '--add-data', "$RepoRoot\converter\h3ek\*.json;converter\h3ek",
    '--collect-submodules', 'converter.h3ek'
)

if ($MainJar -and (Test-Path -LiteralPath $MainJar)) {
    $argsList += @('--add-data', "${MainJar};.")
}

$argsList += (Join-Path $RepoRoot 'installer\setup_gui.py')

Push-Location $RepoRoot
try {
    & $Python @argsList
    if ($LASTEXITCODE -ne 0) { throw "PyInstaller failed with exit code $LASTEXITCODE" }
    Write-Host "Built: $(Join-Path $RepoRoot 'dist\halo3mc-setup.exe')"
} finally {
    Pop-Location
}
