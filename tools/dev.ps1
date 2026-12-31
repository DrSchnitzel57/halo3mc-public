<#
.SYNOPSIS
    Windows dev workflow helper for halo3mc (PowerShell 5.1+).

.DESCRIPTION
    Reads optional gitignored private/local.json ({ "javaHome": "...", "instanceDir": "..." })
    when -JavaHome or -InstanceDir are not provided.

.EXAMPLE
    .\tools\dev.ps1 test-all
    .\tools\dev.ps1 build -AllInOne -Classifier remaster22
    .\tools\dev.ps1 install -AllInOne -Classifier remaster22
    .\tools\dev.ps1 logs
#>
[CmdletBinding()]
param(
    [Parameter(Position = 0)]
    [ValidateSet('check', 'test-converter', 'test', 'gametest', 'test-all', 'client', 'rigClient', 'live', 'build-core-assets', 'build', 'install', 'logs')]
    [string]$Action = 'check',

    [string]$Classifier = 'all-in-one',
    [string]$JavaHome = '',
    [string]$InstanceDir = '',
    [switch]$AllInOne,
    [switch]$SkipBuild,
    [switch]$Force
)

$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.IO.Compression.FileSystem

$RepoRoot = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$FabricDir = Join-Path $RepoRoot 'fabric'
$LocalConfigPath = Join-Path $RepoRoot 'private\local.json'

if (Test-Path -LiteralPath $LocalConfigPath) {
    $localCfg = Get-Content -LiteralPath $LocalConfigPath -Raw | ConvertFrom-Json
    if (-not $JavaHome -and $localCfg.PSObject.Properties['javaHome'] -and $localCfg.javaHome) {
        $JavaHome = [string]$localCfg.javaHome
    }
    if (-not $InstanceDir -and $localCfg.PSObject.Properties['instanceDir'] -and $localCfg.instanceDir) {
        $InstanceDir = [string]$localCfg.instanceDir
    }
}

if (-not $JavaHome -and $env:JAVA_HOME) {
    $JavaHome = $env:JAVA_HOME
}

function Get-PythonExe {
    $venvPy = Join-Path $RepoRoot '.venv\Scripts\python.exe'
    if (Test-Path -LiteralPath $venvPy) {
        return $venvPy
    }
    return 'python'
}

function Invoke-Gradle {
    param([string[]]$GradleArgs)
    if ($JavaHome) {
        if (-not (Test-Path -LiteralPath $JavaHome)) {
            throw "JavaHome not found: $JavaHome"
        }
        $env:JAVA_HOME = $JavaHome
    }
    Push-Location $FabricDir
    try {
        & .\gradlew.bat @GradleArgs --no-daemon | Out-Host
        if ($LASTEXITCODE -ne 0) {
            throw "gradlew failed with exit code $LASTEXITCODE"
        }
    }
    finally {
        Pop-Location
    }
}

function Get-JarInfo {
    param([string]$JarPath)
    $zip = [System.IO.Compression.ZipFile]::OpenRead($JarPath)
    try {
        $entries = $zip.Entries.Count
        $modId = ''
        $hasObjects = $false
        $hasModJson = $false
        $modEntry = $zip.GetEntry('fabric.mod.json')
        if ($null -ne $modEntry) {
            $hasModJson = $true
            $reader = New-Object System.IO.StreamReader($modEntry.Open())
            try {
                $meta = $reader.ReadToEnd() | ConvertFrom-Json
                if ($meta.PSObject.Properties['id']) {
                    $modId = [string]$meta.id
                }
            }
            finally {
                $reader.Dispose()
            }
        }
        if ($null -ne $zip.GetEntry('assets/halo3mc/halo/objects.json')) {
            $hasObjects = $true
        }
        $sizeMb = [math]::Round((Get-Item -LiteralPath $JarPath).Length / 1MB, 1)
        return [PSCustomObject]@{
            Path       = $JarPath
            Name       = (Split-Path -Leaf $JarPath)
            Entries    = $entries
            SizeMB     = $sizeMb
            ModId      = $modId
            HasModJson = $hasModJson
            HasObjects = $hasObjects
        }
    }
    finally {
        $zip.Dispose()
    }
}

function Invoke-Check {
    $py = Get-PythonExe
    & $py (Join-Path $RepoRoot 'tools\check.py') --all
    if ($LASTEXITCODE -ne 0) {
        throw "tools/check.py --all failed with exit code $LASTEXITCODE"
    }
    & git -C $RepoRoot status -sb
    if ($LASTEXITCODE -ne 0) {
        throw "git status failed with exit code $LASTEXITCODE"
    }
    & git -C $RepoRoot remote -v
    if ($LASTEXITCODE -ne 0) {
        throw "git remote failed with exit code $LASTEXITCODE"
    }
}

function Invoke-TestConverter {
    $py = Get-PythonExe
    Push-Location $RepoRoot
    try {
        & $py -m unittest discover -s converter/tests
        if ($LASTEXITCODE -ne 0) {
            throw "converter tests failed with exit code $LASTEXITCODE"
        }
    }
    finally {
        Pop-Location
    }
}

function Get-MainJarPath {
    if ($AllInOne) {
        return Join-Path $FabricDir "build\libs\halo3mc-0.1.0-alpha-$Classifier.jar"
    }
    return Join-Path $FabricDir 'build\libs\halo3mc.jar'
}

function Invoke-BuildJar {
    if ($AllInOne) {
        Invoke-Gradle @('localAllInOneJar', "-Phalo3mcClassifier=$Classifier")
    }
    else {
        Invoke-Gradle @('jar')
    }
    $jarPath = Get-MainJarPath
    $info = Get-JarInfo -JarPath $jarPath
    Write-Host ("Built: {0} ({1} MB, {2} entries, objects.json={3})" -f $info.Name, $info.SizeMB, $info.Entries, $info.HasObjects)
    return $info
}

function Invoke-Install {
    if (-not $InstanceDir) {
        throw "InstanceDir not set. Pass -InstanceDir or configure private/local.json."
    }
    if (-not (Test-Path -LiteralPath $InstanceDir)) {
        throw "InstanceDir not found: $InstanceDir"
    }
    $procs = Get-Process java*, javaw* -ErrorAction SilentlyContinue
    if ($procs) {
        throw "Minecraft/Java is currently running. Close the game before installing a jar."
    }
    $latestLog = Join-Path $InstanceDir 'logs\latest.log'
    if (Test-Path -LiteralPath $latestLog) {
        $tail = Get-Content -LiteralPath $latestLog -Tail 1
        if ($tail -notmatch 'Stopping!') {
            throw "logs\latest.log does not end with 'Stopping!' (found: $tail). Ensure Minecraft exited cleanly before installing."
        }
    }

    $jarInfo = $null
    if ($SkipBuild) {
        $jarInfo = Get-JarInfo -JarPath (Get-MainJarPath)
    }
    else {
        $jarInfo = Invoke-BuildJar
    }

    if ($jarInfo.ModId -ne 'halo3mc' -or $jarInfo.HasObjects -ne $AllInOne.IsPresent) {
        throw "Jar sanity check failed for $($jarInfo.Name): HasModJson=$($jarInfo.HasModJson), HasObjects=$($jarInfo.HasObjects)"
    }

    $modsDir = Join-Path $InstanceDir 'mods'
    if (-not (Test-Path -LiteralPath $modsDir)) {
        throw "Mods directory not found: $modsDir"
    }

    $activeMain = @()
    $core = @()
    foreach ($existing in (Get-ChildItem -LiteralPath $modsDir -Filter '*.jar' -File)) {
        $exInfo = Get-JarInfo -JarPath $existing.FullName
        if ($exInfo.ModId -eq 'halo3mc') {
            $activeMain += $exInfo
        }
        elseif ($exInfo.ModId -eq 'halo3mc_core_assets' -and $exInfo.HasObjects) {
            $core += $exInfo
        }
    }

    $toDisable = $activeMain
    if ($AllInOne) {
        $toDisable += $core
    }
    elseif (!$core.Count -and
            !(Test-Path -LiteralPath (Join-Path $InstanceDir 'halo3mc\assets\objects.json') -PathType Leaf) -and
            !(Test-Path -LiteralPath (Join-Path $InstanceDir 'resourcepacks\Halo3-Converted\assets\halo3mc\halo\objects.json') -PathType Leaf)) {
        throw "Copy halo3mc-core-assets.jar into mods first or use -AllInOne."
    }

    $sameKind = $activeMain | Where-Object { $_.HasObjects -eq $jarInfo.HasObjects }
    if ($sameKind -and -not $Force) {
        $refCount = ($sameKind | Measure-Object -Property Entries -Maximum).Maximum
        if ($jarInfo.Entries -lt [math]::Floor($refCount * 0.8)) {
            throw "New jar has less than 80% of the existing jar's entries. Use -Force to override."
        }
    }

    $destPath = Join-Path $modsDir $jarInfo.Name
    if ((Test-Path -LiteralPath $destPath) -and $destPath -notin $activeMain.Path) {
        throw "Unrelated jar already exists at $destPath"
    }
    $backups = @{}
    $stage = Join-Path $modsDir "$([guid]::NewGuid()).tmp"
    try {
        [IO.File]::Copy($jarInfo.Path, $stage)
        foreach ($old in $toDisable) {
            $backup = "$($old.Path).disabled"
            if (Test-Path -LiteralPath $backup) {
                $backup = "$($old.Path).$([guid]::NewGuid()).jar.disabled"
            }
            Move-Item -LiteralPath $old.Path -Destination $backup
            $backups[$backup] = $old.Path
            Write-Host "Previous jar saved as $backup"
        }
        [IO.File]::Move($stage, $destPath)
    }
    catch {
        foreach ($backup in $backups.Keys) {
            Move-Item -LiteralPath $backup -Destination $backups[$backup]
        }
        throw
    }
    finally {
        if (Test-Path -LiteralPath $stage) {
            Remove-Item -LiteralPath $stage
        }
    }
    Write-Output ("Installed: {0} ({1} MB, {2} entries) -> {3}" -f $jarInfo.Name, $jarInfo.SizeMB, $jarInfo.Entries, $modsDir)
}

# Plays by itself in fabric/run/rig, a folder of its own: matches with bots, then cutscenes. Nothing of the installed game is touched.
# What came of it is in fabric/run/rig/live: the logs, a line for every part, and the pictures.
function Invoke-Live {
    if (Get-Process java*, javaw* -ErrorAction SilentlyContinue | Where-Object { $_.MainWindowTitle }) {
        throw "A game is open. Close it first, so that both do not share the graphics card."
    }
    $rigDir = Join-Path $FabricDir 'run\rig'
    $live = Join-Path $rigDir 'live'
    New-Item -ItemType Directory -Force -Path $live | Out-Null
    $summary = Join-Path $live 'summary.txt'
    Set-Content -LiteralPath $summary -Value ("live test of {0} on {1}" -f (& git -C $RepoRoot rev-parse --short HEAD), (Get-Date))
    $parts = [ordered]@{
        'bots'      = @('-Drig.bots=guardian,wilds/savanna', '-Drig.shots=live/bots')
        'cutscenes' = @('-Drig.cutscene=opening,spire_meeting', '-Drig.shots=live/cutscenes')
        'maps'      = @('-Drig.walk=true', '-Drig.shots=live/maps')
    }
    foreach ($part in $parts.Keys) {
        Write-Host "--- $part"
        $went = 'fine'
        try {
            Invoke-Gradle (@('rigClient', '-PrigMaps') + $parts[$part])
        }
        catch {
            $went = "stopped: $($_.Exception.Message)"
        }
        Add-Content -LiteralPath $summary -Value "$part $went"
        $log = Join-Path $rigDir 'logs\latest.log'
        if (Test-Path -LiteralPath $log) {
            Copy-Item -LiteralPath $log -Destination (Join-Path $live "$part.log") -Force
            Get-Content -LiteralPath $log | Where-Object { $_ -match '\[rig\]' } | ForEach-Object { Add-Content -LiteralPath $summary -Value $_ }
        }
    }
    Get-Content -LiteralPath $summary
    Write-Host "Done. Everything is in $live"
}

function Invoke-Logs {
    if (-not $InstanceDir) {
        throw "InstanceDir not set. Pass -InstanceDir or configure private/local.json."
    }
    $latestLog = Join-Path $InstanceDir 'logs\latest.log'
    if (-not (Test-Path -LiteralPath $latestLog)) {
        throw "latest.log not found: $latestLog"
    }
    Write-Output '--- latest.log summary ---'
    $lines = Get-Content -LiteralPath $latestLog
    $interesting = $lines | Where-Object { $_ -match 'Loading Minecraft|Using graphics backend|Using graphics device:|halo3mc ' } | Select-Object -First 15
    foreach ($l in $interesting) {
        Write-Output $l
    }
    $warnCount = ($lines | Where-Object { $_ -match '/WARN\]:' }).Count
    $errCount = ($lines | Where-Object { $_ -match '/ERROR\]:' }).Count
    $tail = if ($lines.Count -gt 0) { $lines[$lines.Count - 1] } else { '' }
    Write-Output ("WARN lines: {0} | ERROR lines: {1}" -f $warnCount, $errCount)
    Write-Output ("Last line: {0}" -f $tail)

    $framesLog = Join-Path $InstanceDir 'logs\halo3mc-frames.log'
    if (Test-Path -LiteralPath $framesLog) {
        Write-Output '--- halo3mc-frames.log (last 10 summaries) ---'
        Get-Content -LiteralPath $framesLog | Where-Object { $_ -notmatch 'held up drawing' -and $_ -match 'a second' } | Select-Object -Last 10 | ForEach-Object { Write-Output $_ }
    }
    else {
        Write-Output 'halo3mc-frames.log not found.'
    }
}

switch ($Action) {
    'check'          { Invoke-Check }
    'test-converter' { Invoke-TestConverter }
    'test'           { Invoke-Gradle @('test') }
    'gametest'       { Invoke-Gradle @('runGameTest') }
    'test-all' {
        Invoke-Check
        Invoke-TestConverter
        Invoke-Gradle @('test')
        Invoke-Gradle @('runGameTest')
    }
    'rigClient'      { Invoke-Gradle @('rigClient', '-PrigMaps') }
    'client'         { Invoke-Gradle @('runClient') }
    'live'           { Invoke-Live }
    'build-core-assets' {
        Invoke-Gradle @('localCoreAssetsJar')
        $core = Get-JarInfo -JarPath (Join-Path $FabricDir 'build\libs\halo3mc-core-assets.jar')
        if ($core.ModId -ne 'halo3mc_core_assets' -or !$core.HasObjects) {
            throw "Invalid core assets jar"
        }
        $core
    }
    'build'          { Invoke-BuildJar | Out-Null }
    'install'        { Invoke-Install }
    'logs'           { Invoke-Logs }
}
