<#
.SYNOPSIS
    Windows dev workflow helper for halo3mc (PowerShell 5.1+).

.DESCRIPTION
    Reads optional gitignored private/local.json ({ "javaHome": "...", "instanceDir": "..." })
    when -JavaHome or -InstanceDir are not provided.

.EXAMPLE
    .\tools\dev.ps1 test-all
    .\tools\dev.ps1 build -Classifier remaster22
    .\tools\dev.ps1 install -Classifier remaster22
    .\tools\dev.ps1 logs
#>
[CmdletBinding()]
param(
    [Parameter(Position = 0)]
    [ValidateSet('check', 'test-converter', 'test', 'gametest', 'test-all', 'client', 'build', 'install', 'logs')]
    [string]$Action = 'check',

    [string]$Classifier = 'all-in-one',
    [string]$JavaHome = '',
    [string]$InstanceDir = '',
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
        & .\gradlew.bat @GradleArgs --no-daemon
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

function Invoke-BuildJar {
    Invoke-Gradle @('localAllInOneJar', "-Phalo3mcClassifier=$Classifier")
    $jarPath = Join-Path $FabricDir "build\libs\halo3mc-0.1.0-alpha-$Classifier.jar"
    if (-not (Test-Path -LiteralPath $jarPath)) {
        $matches = Get-ChildItem (Join-Path $FabricDir 'build\libs') -Filter "halo3mc-*-$Classifier.jar" | Sort-Object LastWriteTime -Descending
        if (-not $matches) {
            throw "Built jar with classifier '$Classifier' not found in fabric/build/libs"
        }
        $jarPath = $matches[0].FullName
    }
    $info = Get-JarInfo -JarPath $jarPath
    Write-Output ("Built: {0} ({1} MB, {2} entries, objects.json={3})" -f $info.Name, $info.SizeMB, $info.Entries, $info.HasObjects)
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
        $candidates = Get-ChildItem (Join-Path $FabricDir 'build\libs') -Filter "halo3mc-*-$Classifier.jar" | Sort-Object LastWriteTime -Descending
        if (-not $candidates) {
            throw "No built jar found for classifier '$Classifier' in fabric/build/libs"
        }
        $jarInfo = Get-JarInfo -JarPath $candidates[0].FullName
    }
    else {
        $jarInfo = Invoke-BuildJar
    }

    if (-not $jarInfo.HasModJson -or -not $jarInfo.HasObjects) {
        throw "Jar sanity check failed for $($jarInfo.Name): HasModJson=$($jarInfo.HasModJson), HasObjects=$($jarInfo.HasObjects)"
    }

    $modsDir = Join-Path $InstanceDir 'mods'
    if (-not (Test-Path -LiteralPath $modsDir)) {
        throw "Mods directory not found: $modsDir"
    }

    $activeMain = @()
    foreach ($existing in (Get-ChildItem -LiteralPath $modsDir -Filter 'halo3mc-*.jar' -File)) {
        $exInfo = Get-JarInfo -JarPath $existing.FullName
        if ($exInfo.ModId -eq 'halo3mc') {
            $activeMain += $exInfo
        }
    }

    if ($activeMain.Count -gt 0 -and -not $Force) {
        $refCount = ($activeMain | Measure-Object -Property Entries -Maximum).Maximum
        $minAllowed = [math]::Floor($refCount * 0.8)
        if ($jarInfo.Entries -lt $minAllowed) {
            throw "New jar has $($jarInfo.Entries) entries, less than 80% of existing active jar ($refCount entries). Use -Force to override."
        }
    }

    foreach ($old in $activeMain) {
        $disabledName = "$($old.Name).disabled"
        $disabledPath = Join-Path $modsDir $disabledName
        if (Test-Path -LiteralPath $disabledPath) {
            throw "Backup target already exists: $disabledPath"
        }
        Rename-Item -LiteralPath $old.Path -NewName $disabledName
        Write-Output "Disabled previous jar: $($old.Name) -> $disabledName"
    }

    $destPath = Join-Path $modsDir $jarInfo.Name
    Copy-Item -LiteralPath $jarInfo.Path -Destination $destPath -Force
    Write-Output ("Installed: {0} ({1} MB, {2} entries) -> {3}" -f $jarInfo.Name, $jarInfo.SizeMB, $jarInfo.Entries, $modsDir)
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
    'client'         { Invoke-Gradle @('runClient') }
    'build'          { Invoke-BuildJar | Out-Null }
    'install'        { Invoke-Install }
    'logs'           { Invoke-Logs }
}
