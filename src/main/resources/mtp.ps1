# Acceso MTP a telefonos Android mediante Windows Shell (el mismo mecanismo del Explorador de archivos).
# Uso: powershell -File mtp.ps1 -Mode list
#      powershell -File mtp.ps1 -Mode send -Request <archivo UTF-8>
# Archivo de peticion (UTF-8): linea 1 = ruta Shell del dispositivo, linea 2 = nombre de carpeta, resto = archivos locales.
# Salida (una linea por evento, UTF-8): DEV|nombre|ruta  LOG|texto  FILE|OK|nombre  FILE|SKIP|nombre  FILE|TIMEOUT|nombre  FILE|ERR|nombre|motivo  FATAL|texto
param([string]$Mode, [string]$Request)
$ErrorActionPreference = 'Stop'
[Console]::OutputEncoding = New-Object System.Text.UTF8Encoding($false)
$FLAGS = 4 + 16 + 1024
$shell = New-Object -ComObject Shell.Application
$pc = $shell.NameSpace(17)

function Out-Line([string]$s) { [Console]::Out.WriteLine($s); [Console]::Out.Flush() }

function Get-Portable {
    foreach ($i in $pc.Items()) {
        if ($i.IsFolder -and -not $i.IsFileSystem) {
            $p = [string]$i.Path
            if ($p -like '*\\?\*' -or $p -match 'usb#|swd#wpdbusenum') { $i }
        }
    }
}

function Find-Child($folder, [string[]]$names) {
    foreach ($it in $folder.Items()) {
        if ($it.IsFolder -and ($names -contains $it.Name)) { return $it }
    }
    return $null
}

function New-RemoteFolder($parent, [string]$name) {
    try { $parent.NewFolder($name) } catch { }
    for ($k = 0; $k -lt 6; $k++) {
        Start-Sleep -Milliseconds 500
        $c = Find-Child $parent @($name)
        if ($c) { return $c }
    }
    # Alternativa: copiar una carpeta local vacia (asi lo hace el Explorador en algunos telefonos)
    $tmp = Join-Path ([IO.Path]::GetTempPath()) ("mtp_" + [guid]::NewGuid().ToString('N'))
    $dir = Join-Path $tmp $name
    New-Item -ItemType Directory -Path $dir -Force | Out-Null
    try {
        $parent.CopyHere($dir, $FLAGS)
        for ($k = 0; $k -lt 30; $k++) {
            Start-Sleep -Milliseconds 500
            $c = Find-Child $parent @($name)
            if ($c) { return $c }
        }
    } finally { Remove-Item -Recurse -Force $tmp -ErrorAction SilentlyContinue }
    return $null
}

function Resolve-Dest([string]$devPath, [string]$sub, [bool]$create) {
    $dev = $null
    foreach ($i in $pc.Items()) { if ([string]$i.Path -eq $devPath) { $dev = $i; break } }
    if (-not $dev) { throw 'dispositivo no encontrado (desconectado?)' }
    $root = $dev.GetFolder
    $storage = $null
    foreach ($it in $root.Items()) { if ($it.IsFolder) { $storage = $it; break } }
    if (-not $storage) { throw 'no se ve el almacenamiento interno: desbloquea el telefono y elige el modo Transferencia de archivos' }
    $sf = $storage.GetFolder
    $music = Find-Child $sf @('Music', 'Música', 'Musica')
    if (-not $music) {
        if (-not $create) { return $null }
        $music = New-RemoteFolder $sf 'Music'
        if (-not $music) { throw 'no se pudo crear la carpeta Music' }
    }
    $mf = $music.GetFolder
    $dest = Find-Child $mf @($sub)
    if (-not $dest) {
        if (-not $create) { return $null }
        $dest = New-RemoteFolder $mf $sub
        if (-not $dest) { throw "no se pudo crear la carpeta Music/$sub" }
    }
    return $dest.GetFolder
}

function Find-File($folder, [string]$name) {
    foreach ($it in $folder.Items()) { if (-not $it.IsFolder -and $it.Name -eq $name) { return $it } }
    return $null
}

try {
    if ($Mode -eq 'list') {
        foreach ($d in Get-Portable) { Out-Line ("DEV|" + $d.Name + "|" + $d.Path) }
        exit 0
    }
    if ($Mode -ne 'send') { Out-Line 'FATAL|modo desconocido'; exit 2 }
    $lines = [IO.File]::ReadAllLines($Request, [Text.Encoding]::UTF8)
    $devPath = $lines[0]; $sub = $lines[1]
    $files = @($lines | Select-Object -Skip 2 | Where-Object { $_ -ne '' })
    if ($sub -match '[\\/:*?"<>|]') { Out-Line 'FATAL|nombre de carpeta invalido'; exit 2 }
    Out-Line "LOG|abriendo Music/$sub en el telefono"
    $dest = Resolve-Dest $devPath $sub $true
    foreach ($f in $files) {
        $name = [IO.Path]::GetFileName($f)
        try {
            if (-not (Test-Path -LiteralPath $f -PathType Leaf)) { Out-Line "FILE|ERR|$name|archivo local no existe"; continue }
            $size = (Get-Item -LiteralPath $f).Length
            $dest = Resolve-Dest $devPath $sub $true
            if (Find-File $dest $name) { Out-Line "FILE|SKIP|$name"; continue }
            $dest.CopyHere($f, $FLAGS)
            $timeout = [Math]::Max(60, 60 + [int]($size / 1MB) * 2)
            $sw = [Diagnostics.Stopwatch]::StartNew()
            $ok = $false; $lastSize = -1; $stable = 0
            while ($sw.Elapsed.TotalSeconds -lt $timeout) {
                Start-Sleep -Milliseconds 1000
                $cur = Resolve-Dest $devPath $sub $false
                if (-not $cur) { continue }
                $it = Find-File $cur $name
                if ($it) {
                    $sz = [int64]$it.Size
                    if ($sz -eq $size) { $ok = $true; break }
                    # algunos telefonos no informan el tamano: se da por buena si no cambia en 3 lecturas
                    if ($sz -le 0 -or $sz -eq $lastSize) { $stable++ } else { $stable = 0 }
                    $lastSize = $sz
                    if ($sz -le 0 -and $stable -ge 3) { $ok = $true; break }
                }
            }
            if ($ok) { Out-Line "FILE|OK|$name" } else { Out-Line "FILE|TIMEOUT|$name" }
        } catch { Out-Line ("FILE|ERR|$name|" + $_.Exception.Message) }
    }
    exit 0
} catch {
    Out-Line ("FATAL|" + $_.Exception.Message)
    exit 1
}
