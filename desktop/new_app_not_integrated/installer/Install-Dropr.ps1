param(
  [switch]$NoLaunch,
  [switch]$NoFirewall,
  [switch]$NoWizardPreview
)

$ErrorActionPreference = "Stop"
[Console]::OutputEncoding = [System.Text.Encoding]::UTF8

function Write-Step($Index, $Total, $Text) {
  $pct = [int](($Index / $Total) * 100)
  $filled = [int]($pct / 5)
  $bar = ("#" * $filled) + ("-" * (20 - $filled))
  Write-Host ("  [{0}] {1,3}%  {2}" -f $bar, $pct, $Text) -ForegroundColor Cyan
}

Clear-Host
Write-Host ""
Write-Host "  =============================================" -ForegroundColor Magenta
Write-Host "     DROPR PRO WINDOWS 1.0.0 - INSTALATOR      " -ForegroundColor Green
Write-Host "     mTLS 1.3 · Offline Wi-Fi · QR & Tutorial  " -ForegroundColor Cyan
Write-Host "  =============================================" -ForegroundColor Magenta
Write-Host ""

$ScriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$SourceDir = Split-Path -Parent $ScriptDir
$InstallDir = Join-Path $env:LOCALAPPDATA "Programs\Dropr"

if (-not $NoWizardPreview) {
  $WizardPath = Join-Path $ScriptDir "installer-wizard.html"
  if (Test-Path $WizardPath) {
    Start-Process $WizardPath | Out-Null
  }
}

Write-Step 1 5 "Kontroluji prostředí Node.js a npm..."
if (-not (Get-Command node -ErrorAction SilentlyContinue)) {
  Write-Host ""
  Write-Host "  Node.js není nainstalovaný. Nainstaluj ho pomocí:" -ForegroundColor Yellow
  Write-Host "    winget install OpenJS.NodeJS.LTS" -ForegroundColor White
  Write-Host "  Potom tento instalátor spusť znovu." -ForegroundColor Yellow
  exit 1
}

Write-Step 2 5 "Kopíruji moderní aplikaci Dropr do $InstallDir..."
New-Item -ItemType Directory -Force -Path $InstallDir | Out-Null
Copy-Item -Path (Join-Path $SourceDir "package.json") -Destination $InstallDir -Force
Copy-Item -Path (Join-Path $SourceDir "start.bat") -Destination $InstallDir -Force
Copy-Item -Path (Join-Path $SourceDir "README.md") -Destination $InstallDir -Force
Copy-Item -Path (Join-Path $SourceDir "src") -Destination $InstallDir -Recurse -Force
Copy-Item -Path (Join-Path $SourceDir "installer") -Destination $InstallDir -Recurse -Force

Write-Step 3 5 "Instaluji Electron běhové prostředí..."
Push-Location $InstallDir
try {
  npm install --no-audit --no-fund | Out-Null
} finally {
  Pop-Location
}

Write-Step 4 5 "Vytvářím zástupce na ploše a v nabídce Start..."
$WshShell = New-Object -ComObject WScript.Shell
$TargetBat = Join-Path $InstallDir "start.bat"
$DesktopLnk = Join-Path ([Environment]::GetFolderPath("Desktop")) "Dropr.lnk"
$StartMenuDir = Join-Path $env:APPDATA "Microsoft\Windows\Start Menu\Programs"
$StartMenuLnk = Join-Path $StartMenuDir "Dropr.lnk"

foreach ($lnkPath in @($DesktopLnk, $StartMenuLnk)) {
  $Shortcut = $WshShell.CreateShortcut($lnkPath)
  $Shortcut.TargetPath = $TargetBat
  $Shortcut.WorkingDirectory = $InstallDir
  $Shortcut.Description = "Dropr pro Windows - offline přenos souborů"
  $Shortcut.WindowStyle = 7
  $Shortcut.Save()
}

if (-not $NoFirewall) {
  try {
    netsh advfirewall firewall add rule name="Dropr mDNS (Private)" dir=in action=allow protocol=UDP localport=5353 profile=private | Out-Null
  } catch {
    Write-Host "  (Pravidlo Firewallu přeskočeno — není vyžadováno pro manuální QR párování)" -ForegroundColor DarkYellow
  }
}

Write-Step 5 5 "Hotovo! Dropr 1.0.0 je nainstalován."
Write-Host ""
Write-Host "  Úvodní animace a interaktivní tutoriál se spustí automaticky při prvním otevření." -ForegroundColor Green
Write-Host ""

if (-not $NoLaunch) {
  Start-Process -FilePath $TargetBat -WorkingDirectory $InstallDir
}
