<#
  Builds the WygTV Beta APK on this Windows PC with the local Android SDK, without GitHub Actions.

  Run it from PowerShell inside the WygTV-AndroidTV folder:
      powershell -ExecutionPolicy Bypass -File tools\build-beta-windows.ps1
  Options:
      -Release        build the regular WygTV app (com.wygtv.tv) instead of the beta
      -Version 490    version number to use (default: the published beta's number + 1)
      -Install        install it on BlueStacks (or any device adb sees) when it's built
      -NoPull         don't fetch the newest code from GitHub first

  Signing: to get an APK that updates the installed beta/release, put the WygTV keystore somewhere on this PC and set
      $env:WYGTV_KEYSTORE = "C:\path\to\wygtv-release.jks"
      $env:WYGTV_KEY_PASSWORD = "<its password>"
  before running. Without them the APK is signed with this PC's debug key, and the installed copy must be
  uninstalled first.
#>
param(
    [switch]$Release,
    [int]$Version = 0,
    [switch]$Install,
    [switch]$NoPull
)

$ErrorActionPreference = 'Stop'
$repo = Split-Path -Parent $PSScriptRoot
Set-Location $repo

function Fail($msg) { Write-Host ""; Write-Host "X  $msg" -ForegroundColor Red; exit 1 }
function Step($msg) { Write-Host ""; Write-Host "==> $msg" -ForegroundColor Yellow }

# --- Android SDK -------------------------------------------------------------------------------------------------
Step "Finding the Android SDK"
$sdk = $env:ANDROID_HOME
if (-not $sdk) { $sdk = $env:ANDROID_SDK_ROOT }
if (-not $sdk) { $sdk = Join-Path $env:LOCALAPPDATA 'Android\Sdk' }
if (-not (Test-Path (Join-Path $sdk 'platforms'))) {
    Fail "No Android SDK at $sdk. Open Android Studio > More Actions > SDK Manager, install 'Android 15 (API 35)' and 'Build-Tools 35', then run this again."
}
Write-Host "    $sdk"
$env:ANDROID_HOME = $sdk
# local.properties tells Gradle where the SDK is (it's in .gitignore, never committed).
"sdk.dir=$($sdk -replace '\\','\\')" | Set-Content -Encoding ASCII (Join-Path $repo 'local.properties')
if (-not (Test-Path (Join-Path $sdk 'platforms\android-35'))) {
    $mgr = Join-Path $sdk 'cmdline-tools\latest\bin\sdkmanager.bat'
    if (Test-Path $mgr) { Step "Installing Android 15 (API 35)"; & $mgr "platforms;android-35" "build-tools;35.0.0" }
    else { Fail "Android 15 (API 35) isn't installed. Install it from Android Studio > SDK Manager." }
}

# --- Java 17+ (Android Studio's own JDK is used when JAVA_HOME isn't set) -----------------------------------------
Step "Finding Java"
if (-not $env:JAVA_HOME -or -not (Test-Path (Join-Path $env:JAVA_HOME 'bin\java.exe'))) {
    $jbr = @("$env:ProgramFiles\Android\Android Studio\jbr", "$env:LOCALAPPDATA\Programs\Android Studio\jbr",
             "${env:ProgramFiles(x86)}\Android\Android Studio\jbr") | Where-Object { Test-Path (Join-Path $_ 'bin\java.exe') } | Select-Object -First 1
    if (-not $jbr) { Fail "No Java found. Install Android Studio (it includes Java), or set JAVA_HOME to a JDK 17 or newer." }
    $env:JAVA_HOME = $jbr
}
Write-Host "    $env:JAVA_HOME"

# --- Newest code ------------------------------------------------------------------------------------------------
if (-not $NoPull -and (Get-Command git -ErrorAction SilentlyContinue)) {
    Step "Getting the newest code (branch app)"
    git checkout app
    git pull --ff-only origin app
    if ($LASTEXITCODE -ne 0) { Write-Host "    (couldn't update; building what's here)" -ForegroundColor DarkYellow }
}

# --- Version number --------------------------------------------------------------------------------------------
if ($Version -le 0) {
    try {
        # Beta and release share one numbering (a release is a promoted beta), so the beta's number + 1 is always newest.
        $v = Invoke-RestMethod "https://github.com/wyglaf01/WygTV-AndroidTV/releases/download/wygtv-beta/version.json" -TimeoutSec 20
        $Version = [int]$v.versionCode + 1
    } catch {
        Fail "Couldn't read the published version number. Run again with -Version <number> (higher than the installed one)."
    }
}
$env:WYGTV_VERSION_CODE = "$Version"
if ($Release) { Remove-Item Env:WYGTV_BETA -ErrorAction SilentlyContinue } else { $env:WYGTV_BETA = '1' }
$what = if ($Release) { 'WygTV' } else { 'WygTV Beta' }
if ($env:WYGTV_KEYSTORE) { Write-Host "    Signing with $env:WYGTV_KEYSTORE" }
else { Write-Host "    No WYGTV_KEYSTORE set: signing with this PC's debug key (uninstall the installed copy first)." -ForegroundColor DarkYellow }

# --- Build ------------------------------------------------------------------------------------------------------
Step "Building $what 1.0.$Version (the first build downloads Gradle and libraries; later ones are quick)"
& (Join-Path $repo 'gradlew.bat') --no-daemon :app:assembleDebug
if ($LASTEXITCODE -ne 0) { Fail "The build failed. The error is just above." }

$apk = Join-Path $repo 'app\build\outputs\apk\debug\app-debug.apk'
$outDir = Join-Path $repo 'dist'
New-Item -ItemType Directory -Force $outDir | Out-Null
$name = if ($Release) { "wygtv-1.0.$Version.apk" } else { "wygtv-beta-1.0.$Version.apk" }
$out = Join-Path $outDir $name
Copy-Item $apk $out -Force
Write-Host ""
Write-Host "OK  $out" -ForegroundColor Green

# --- Install on BlueStacks / a TV over adb (optional) -------------------------------------------------------------
if ($Install) {
    $adb = Join-Path $sdk 'platform-tools\adb.exe'
    if (-not (Test-Path $adb)) { Fail "adb isn't installed (SDK Manager > SDK Tools > Android SDK Platform-Tools)." }
    Step "Installing on the connected device"
    & $adb connect 127.0.0.1:5555 | Out-Null   # BlueStacks (turn on Settings > Advanced > Android Debug Bridge)
    & $adb install -r $out
    if ($LASTEXITCODE -ne 0) { Write-Host "    If it says INSTALL_FAILED_UPDATE_INCOMPATIBLE, uninstall the installed $what first (different signing key)." -ForegroundColor DarkYellow }
}
