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
    .\tools\dev.ps1 films
    .\tools\dev.ps1 laptop
    .\tools\dev.ps1 clean
    .\tools\dev.ps1 speed
    .\tools\dev.ps1 logs
#>
[CmdletBinding()]
param(
    [Parameter(Position = 0)]
    [ValidateSet('check', 'test-converter', 'test', 'gametest', 'test-all', 'client', 'rigClient', 'live', 'speed', 'build-core-assets', 'build', 'install', 'films', 'laptop', 'clean', 'logs')]
    [string]$Action = 'check',

    [string]$Classifier = 'all-in-one',
    [string]$JavaHome = '',
    [string]$InstanceDir = '',
    [switch]$AllInOne,
    [switch]$SkipBuild,
    [switch]$Shaders,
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

# The cutscenes, out of the Halo files that are on this PC, and into the game.
function Invoke-Films {
    $py = Get-PythonExe
    $arguments = @((Join-Path $RepoRoot 'tools\films.py'))
    if ($InstanceDir) {
        $arguments += @('--mods', (Join-Path $InstanceDir 'mods'))
    }
    & $py @arguments | Out-Host
    if ($LASTEXITCODE -ne 0) {
        throw "The cutscenes were not made (exit code $LASTEXITCODE)."
    }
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
        # Other mods still have a word or two to say after it.
        if (-not (Get-Content -LiteralPath $latestLog -Tail 20 | Where-Object { $_ -match 'Stopping!' })) {
            throw "logs\latest.log does not end with 'Stopping!'. Start Minecraft once and quit it, then try again."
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
    Push-Location $RepoRoot
    try {
        # Film files made without the game get its voices here; without them only the ending of Halo 3 is left out.
        & (Get-PythonExe) -m installer.voices $modsDir | Out-Host
    }
    catch {
        Write-Warning "The cutscenes did not get their voices: $_"
    }
    finally {
        Pop-Location
    }
}

# Installs, then packs the instance into one zip that Prism Launcher on another computer of the same owner takes in with
# Add Instance > Import. It holds the mods and the shader, not the worlds, nor what fits only this computer.
function Invoke-Laptop {
    if (-not $InstanceDir) {
        throw "InstanceDir not set. Pass -InstanceDir or configure private/local.json."
    }
    $pack = Join-Path (Split-Path -Parent $InstanceDir) 'mmc-pack.json'
    if (-not (Test-Path -LiteralPath $pack)) {
        throw "This is no Prism Launcher instance: $pack is missing."
    }
    Invoke-Install

    $files = [ordered]@{ 'mmc-pack.json' = $pack }
    foreach ($jar in (Get-ChildItem -LiteralPath (Join-Path $InstanceDir 'mods') -Filter '*.jar' -File | Where-Object { $_.Extension -eq '.jar' })) {
        $files["minecraft/mods/$($jar.Name)"] = $jar.FullName
    }
    $shaders = Join-Path $InstanceDir 'shaderpacks'
    if (Test-Path -LiteralPath $shaders) {
        foreach ($shader in (Get-ChildItem -LiteralPath $shaders -File)) {
            $files["minecraft/shaderpacks/$($shader.Name)"] = $shader.FullName
        }
    }
    $iris = Join-Path $InstanceDir 'config\iris.properties'
    if (Test-Path -LiteralPath $iris) {
        $files['minecraft/config/iris.properties'] = $iris
    }
    $settings = @('[General]', 'ConfigVersion=1.3', 'InstanceType=OneSix', 'name=halo3mc', 'iconKey=default', 'OverrideJavaArgs=true',
        'JvmArgs=-XX:+UseZGC', 'OverrideMemory=true', 'MinMemAlloc=512', 'MaxMemAlloc=8192', '') -join "`n"

    $to = Join-Path $HOME 'Downloads'
    New-Item -ItemType Directory -Force -Path $to | Out-Null
    $zipPath = Join-Path $to 'halo3mc-laptop.zip'
    $need = ($files.Values | ForEach-Object { (Get-Item -LiteralPath $_).Length } | Measure-Object -Sum).Sum
    $free = (New-Object System.IO.DriveInfo([IO.Path]::GetPathRoot($to))).AvailableFreeSpace
    if (Test-Path -LiteralPath $zipPath) {
        $free += (Get-Item -LiteralPath $zipPath).Length
    }
    if ($free -lt $need + 1GB) {
        throw ("There is not enough room: the zip needs {0:N1} GB, and {1:N1} GB are free." -f ($need / 1GB), ($free / 1GB))
    }
    if (Test-Path -LiteralPath $zipPath) {
        Remove-Item -LiteralPath $zipPath
    }
    # Jars are packed already, so nothing is squeezed again; that would only take long.
    $plain = [System.IO.Compression.CompressionLevel]::NoCompression
    $done = $false
    $zip = [System.IO.Compression.ZipFile]::Open($zipPath, [System.IO.Compression.ZipArchiveMode]::Create)
    try {
        $writer = New-Object System.IO.StreamWriter($zip.CreateEntry('instance.cfg').Open())
        try { $writer.Write($settings) } finally { $writer.Dispose() }
        foreach ($name in $files.Keys) {
            Write-Host "  $name"
            [System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile($zip, $files[$name], $name, $plain) | Out-Null
        }
        $done = $true
    }
    finally {
        $zip.Dispose()
        if (-not $done) { Remove-Item -LiteralPath $zipPath -ErrorAction SilentlyContinue }
    }
    Write-Host ("Done: {0} ({1:N1} GB). On the laptop: Prism Launcher, Add Instance, Import, and pick it." -f $zipPath, ((Get-Item -LiteralPath $zipPath).Length / 1GB))
    if (-not $env:CI) {
        & explorer.exe "/select,$zipPath"
    }
}

# Throws away what old builds and tests left behind. It shows everything first, and asks. The unpacked Editing Kit, the converted
# Halo files, the packs in use and anybody's own worlds are never on the list.
function Invoke-Clean {
    if (Get-Process java*, javaw* -ErrorAction SilentlyContinue) {
        throw "Minecraft or a build is running. Close it first."
    }
    $old = New-Object System.Collections.Generic.List[object]
    function Add-Old([string]$Path, [string]$What) {
        if (Test-Path -LiteralPath $Path) {
            $size = (Get-ChildItem -LiteralPath $Path -Recurse -Force -File -ErrorAction SilentlyContinue | Measure-Object -Property Length -Sum).Sum
            $old.Add([PSCustomObject]@{ What = $What; MB = [math]::Round($size / 1MB); Path = $Path })
        }
    }
    Add-Old (Join-Path $FabricDir 'build') 'Old builds and their test worlds. The next build makes what it needs.'
    Add-Old (Join-Path $FabricDir 'run\rig\saves') 'Worlds of the live test'
    Add-Old (Join-Path $FabricDir 'run\rig\.fabric') 'Leftovers of the live test'
    foreach ($cache in @((Join-Path $FabricDir '.gradle\loom-cache\minecraftMaven\net\minecraft'), (Join-Path $HOME '.gradle\caches\fabric-loom'))) {
        if (Test-Path -LiteralPath $cache) {
            Get-ChildItem -LiteralPath $cache -Directory -Recurse -Depth 1 | Where-Object { $_.Name -eq '26.3' } | ForEach-Object { Add-Old $_.FullName 'Minecraft 26.3, which the mod has left behind' }
        }
    }
    if ($InstanceDir -and (Test-Path -LiteralPath (Join-Path $InstanceDir 'mods'))) {
        # The newest one stays, to go back to.
        Get-ChildItem -LiteralPath (Join-Path $InstanceDir 'mods') -File | Where-Object { $_.Name -match '^halo3mc(-26\.3)?\.jar\..*disabled$|^halo3mc-26\.3\.jar\.disabled$' } |
            Sort-Object LastWriteTime -Descending | Select-Object -Skip 1 | ForEach-Object { Add-Old $_.FullName 'An older version of the mod, switched off' }
    }
    if ($old.Count -eq 0) {
        Write-Host 'There is nothing left to throw away.'
        return
    }
    foreach ($o in $old) {
        Write-Host ("{0,7} MB  {1}`n            {2}" -f $o.MB, $o.What, $o.Path)
    }
    Write-Host ("{0,7} MB  altogether" -f ($old | Measure-Object -Property MB -Sum).Sum)
    if (-not $Force -and (Read-Host 'Delete all of this for good? Type yes') -ne 'yes') {
        Write-Host 'Nothing was deleted.'
        return
    }
    foreach ($o in $old) {
        Remove-Item -LiteralPath $o.Path -Recurse -Force
    }
    Write-Host 'Done.'
}

# With -Shaders the test plays with the shader pack, Iris and Sodium of the installed game: copies of them, which are gone again without it.
function Set-Shaders([string]$RigDir) {
    $mods = Join-Path $RigDir 'mods'
    $packs = Join-Path $RigDir 'shaderpacks'
    $config = Join-Path $RigDir 'config\iris.properties'
    if (Test-Path -LiteralPath $mods) {
        Get-ChildItem -LiteralPath $mods -File | Where-Object { $_.Name -match '^(iris|sodium)-.*\.jar$' } | Remove-Item
    }
    if (Test-Path -LiteralPath $config) {
        Remove-Item -LiteralPath $config
    }
    if (-not $Shaders) {
        return
    }
    if (-not $InstanceDir) {
        throw 'Which game has the shaders? Say it with -InstanceDir.'
    }
    $settings = Join-Path $InstanceDir 'config\iris.properties'
    $jars = @(Get-ChildItem -LiteralPath (Join-Path $InstanceDir 'mods') -File | Where-Object { $_.Name -match '^(iris|sodium)-.*\.jar$' })
    if ($jars.Count -lt 2 -or -not (Test-Path -LiteralPath $settings)) {
        throw 'The installed game has no Iris and Sodium.'
    }
    New-Item -ItemType Directory -Force -Path $mods, $packs, (Split-Path $config) | Out-Null
    $jars | Copy-Item -Destination $mods -Force
    Copy-Item -LiteralPath $settings -Destination $config -Force
    Get-ChildItem -LiteralPath (Join-Path $InstanceDir 'shaderpacks') -File | Copy-Item -Destination $packs -Force
    Write-Host ("With " + (($jars | ForEach-Object { $_.Name }) -join ', '))
}

# Plays by itself in fabric/run/rig, a folder of its own: matches with bots, then cutscenes. Nothing of the installed game is touched.
# What came of it is in fabric/run/rig/live: the logs, a line for every part, and the pictures.
# Plays a few things by itself in the real game, one after the other, and keeps what came of it in fabric\run\rig\<folder>.
function Invoke-Rig {
    param([string]$Folder, [System.Collections.Specialized.OrderedDictionary]$Parts)
    if (Get-Process java*, javaw* -ErrorAction SilentlyContinue | Where-Object { $_.MainWindowTitle }) {
        throw "A game is open. Close it first, so that both do not share the graphics card."
    }
    $rigDir = Join-Path $FabricDir 'run\rig'
    $to = Join-Path $rigDir $Folder
    New-Item -ItemType Directory -Force -Path $to | Out-Null
    $summary = Join-Path $to 'summary.txt'
    Set-Content -LiteralPath $summary -Value ("{0} test of {1} on {2}" -f $Folder, (& git -C $RepoRoot rev-parse --short HEAD), (Get-Date))
    Set-Shaders $rigDir
    foreach ($part in $Parts.Keys) {
        Write-Host "--- $part"
        $went = 'fine'
        try {
            Invoke-Gradle (@('rigClient', '-PrigMaps', "-Drig.shots=$Folder/$part") + $Parts[$part])
        }
        catch {
            $went = "stopped: $($_.Exception.Message)"
        }
        Add-Content -LiteralPath $summary -Value "$part $went"
        foreach ($name in 'latest.log', 'halo3mc-frames.log') {
            $log = Join-Path $rigDir "logs\$name"
            if (Test-Path -LiteralPath $log) {
                Copy-Item -LiteralPath $log -Destination (Join-Path $to "$part-$name") -Force
            }
        }
        $log = Join-Path $rigDir 'logs\latest.log'
        if (Test-Path -LiteralPath $log) {
            Get-Content -LiteralPath $log | Where-Object { $_ -match '\[rig\]' } | ForEach-Object { Add-Content -LiteralPath $summary -Value $_ }
        }
    }
    Get-Content -LiteralPath $summary
    Write-Host "Done. Everything is in $to"
}

function Invoke-Live {
    Invoke-Rig 'live' ([ordered]@{
        'bots'      = @('-Drig.bots=guardian,wilds/savanna')
        'cutscenes' = @('-Drig.cutscene=opening,spire_meeting')
        'maps'      = @('-Drig.walk=true')
        'land'      = @('-Drig.land=true')
    })
}

# How fast it really is: without VSync, in fights with many bots and on the largest levels, at 1080p and on the whole screen.
function Invoke-Speed {
    $fights = '-Drig.bots=guardian,valhalla,wilds/savanna', '-Drig.places=16'
    $levels = '-Drig.walk=true', '-Drig.maps=floodgate,the_covenant'
    Invoke-Rig 'speed' ([ordered]@{
        'fights-1080p' = $fights + '-Drig.size=1920x1080'
        'fights-full'  = $fights + '-Drig.size=full'
        'levels-1080p' = $levels + '-Drig.size=1920x1080'
        'levels-full'  = $levels + '-Drig.size=full'
        'land-1080p'   = '-Drig.land=true', '-Drig.size=1920x1080'
        'land-full'    = '-Drig.land=true', '-Drig.size=full'
    })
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
    'speed'          { Invoke-Speed }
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
    'films'          { Invoke-Films }
    'laptop'         { Invoke-Laptop }
    'clean'          { Invoke-Clean }
    'logs'           { Invoke-Logs }
}
