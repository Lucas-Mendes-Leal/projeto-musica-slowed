$ErrorActionPreference = "Stop"

$RepoRoot = (Resolve-Path (Join-Path $PSScriptRoot "..\..\..")).Path
$LauncherDir = Join-Path $RepoRoot "apps\studio\launcher"
$DistDir = Join-Path $LauncherDir "dist"
$AssetsDir = Join-Path $LauncherDir "assets"
$VenvPython = Join-Path $RepoRoot "apps\studio\backend\.venv\Scripts\python.exe"
$IconScript = Join-Path $LauncherDir "generate_icon.py"
$IconPath = Join-Path $AssetsDir "slowcore-studio.ico"
$SourceCs = Join-Path $LauncherDir "SlowCoreStudioLauncher.cs"
$TargetExe = Join-Path $DistDir "SlowCoreStudio.exe"

if (-not (Test-Path $VenvPython)) {
    throw "Ambiente Python .venv não encontrado em: $VenvPython"
}

Write-Host "[1/3] Gerando ícone Windows (.ico)..."
& $VenvPython $IconScript
if ($LASTEXITCODE -ne 0) {
    throw "Falha ao gerar o arquivo de ícone (.ico)."
}

$CscExe = Get-ChildItem -Path "C:\Windows\Microsoft.NET\Framework64\v*\csc.exe" -ErrorAction SilentlyContinue |
    Sort-Object FullName -Descending |
    Select-Object -First 1 -ExpandProperty FullName

if (-not $CscExe) {
    throw "Compilador csc.exe (.NET Framework) não encontrado no Windows."
}

New-Item -ItemType Directory -Path $DistDir -Force | Out-Null

Write-Host "[2/3] Compilando SlowCoreStudio.exe com $CscExe ..."
& $CscExe /nologo /optimize+ /target:exe /win32icon:$IconPath /out:$TargetExe $SourceCs
if ($LASTEXITCODE -ne 0 -or -not (Test-Path $TargetExe)) {
    throw "Falha ao compilar SlowCoreStudio.exe."
}

Write-Host "[3/3] Criando atalho na Área de Trabalho do Windows..."
$DesktopDir = [Environment]::GetFolderPath("Desktop")
if (-not $DesktopDir) {
    throw "Não foi possível resolver o caminho da Área de Trabalho."
}
$ShortcutPath = Join-Path $DesktopDir "SlowCore Studio.lnk"

$Shell = New-Object -ComObject WScript.Shell
$Shortcut = $Shell.CreateShortcut($ShortcutPath)
$Shortcut.TargetPath = $TargetExe
$Shortcut.WorkingDirectory = $RepoRoot
$Shortcut.IconLocation = "$TargetExe,0"
$Shortcut.Description = "Abrir SlowCore Studio (Estúdio Web Local)"
$Shortcut.Save()

Write-Host ""
Write-Host "Executável compilado: $TargetExe"
Write-Host "Atalho criado na Área de Trabalho: SlowCore Studio.lnk"
