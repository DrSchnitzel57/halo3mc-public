<#
.SYNOPSIS
    Builds dist/halo3mc-setup.exe: one file, with the mod's own jar in it when -MainJar names it.
    Needs PyInstaller: pip install -r requirements.txt pyinstaller
#>
param(
    [string]$MainJar = ''
)

$ErrorActionPreference = 'Stop'
$RepoRoot = Split-Path -Parent $PSScriptRoot
$Python = Join-Path $RepoRoot '.venv\Scripts\python.exe'
if (-not (Test-Path -LiteralPath $Python)) { $Python = 'python' }

$Build = Join-Path $RepoRoot 'build'
New-Item -ItemType Directory -Force -Path $Build | Out-Null
$Named = Join-Path $Build 'build-name.txt'
Set-Content -LiteralPath $Named -Value (git -C $RepoRoot rev-parse HEAD) -Encoding ascii

$argsList = @(
    '-m', 'PyInstaller',
    '--noconfirm',
    '--onefile',
    '--windowed',
    '--name', 'halo3mc-setup',
    '--specpath', $Build,
    '--paths', $RepoRoot,
    '--add-data', "$RepoRoot\converter\h3ek\heavy.txt;converter\h3ek",
    '--add-data', "$RepoRoot\installer\versions.json;installer",
    '--add-data', "$Named;.",
    '--collect-submodules', 'converter.h3ek',
    '--collect-submodules', 'installer'
)

if ($MainJar) {
    $Jar = Join-Path $Build 'halo3mc.jar'
    Copy-Item -LiteralPath $MainJar -Destination $Jar -Force
    $argsList += @('--add-data', "${Jar};.")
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
