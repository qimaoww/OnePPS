# Build 100% Native Android Universal Root APK for OnePPS (zero WebView, zero Gradle, zero AndroidX)
# Package: io.github.qimaoww.onepps
#
# Usage:
#   .\apk\build_apk.ps1                        # Auto: release if signing config found, else debug
#   .\apk\build_apk.ps1 -BuildType release     # Strict release signing (env vars or apk\signing.properties)
#   .\apk\build_apk.ps1 -BuildType debug       # Local debug keystore ($env:LOCALAPPDATA\OnePPS\onepps-debug.jks)
#   .\apk\build_apk.ps1 -InitReleaseKeystore   # Interactively generate RSA-4096 release keystore & signing.properties
param(
  [ValidateSet("auto", "release", "debug")]
  [string]$BuildType = "auto",
  [switch]$InitReleaseKeystore
)

$ErrorActionPreference = 'Stop'

$ApkDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$RepoDir = Split-Path -Parent $ApkDir
$PayloadSrc = Join-Path $RepoDir "payload"
$DistDir = Join-Path $RepoDir "dist"
$ManifestPath = Join-Path $ApkDir "AndroidManifest.xml"
$SigningPropsPath = Join-Path $ApkDir "signing.properties"
$KeystoreDir = Join-Path $env:LOCALAPPDATA "OnePPS"

function Read-SigningProps($path) {
  $map = @{}
  if (-not (Test-Path $path)) { return $map }
  foreach ($line in Get-Content $path -Encoding UTF8) {
    $t = $line.Trim()
    if (-not $t -or $t.StartsWith("#")) { continue }
    $idx = $t.IndexOf("=")
    if ($idx -gt 0) {
      $k = $t.Substring(0, $idx).Trim()
      $v = $t.Substring($idx + 1).Trim()
      $map[$k] = $v
    }
  }
  return $map
}

function ConvertFrom-SecurePlain([Security.SecureString]$sec) {
  $bstr = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($sec)
  try { return [Runtime.InteropServices.Marshal]::PtrToStringAuto($bstr) }
  finally { [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($bstr) }
}

if ($InitReleaseKeystore) {
  if (-not (Get-Command keytool -ErrorAction SilentlyContinue)) {
    throw "Missing JDK tool in PATH: keytool"
  }
  New-Item -ItemType Directory -Force -Path $KeystoreDir | Out-Null
  $ksFile = Join-Path $KeystoreDir "onepps-release.jks"
  if (Test-Path $ksFile) {
    throw "Release keystore already exists at $ksFile (refusing to overwrite)."
  }
  $sec1 = Read-Host "Enter new release keystore password (min 8 chars)" -AsSecureString
  $sec2 = Read-Host "Confirm release keystore password" -AsSecureString
  $pass1 = ConvertFrom-SecurePlain $sec1
  $pass2 = ConvertFrom-SecurePlain $sec2
  if ($pass1.Length -lt 8 -or $pass1 -ne $pass2) {
    throw "Passwords do not match or are shorter than 8 characters."
  }
  $alias = "onepps-release"
  & keytool -genkeypair -v `
    -storetype PKCS12 `
    -keystore $ksFile `
    -storepass $pass1 `
    -keypass $pass1 `
    -alias $alias `
    -keyalg RSA -keysize 4096 -sigalg SHA256withRSA -validity 10000 `
    -dname "CN=OnePPS, OU=Android, O=qimaoww, C=CN"
  if ($LASTEXITCODE -ne 0) { throw "keytool failed" }

  $ksNorm = $ksFile -replace '\\', '/'
  $propsContent = @(
    "# Local release signing config (gitignored - NEVER commit)",
    "keystore=$ksNorm",
    "keyAlias=$alias",
    "storePass=$pass1",
    "keyPass=$pass1"
  ) -join "`n"
  [System.IO.File]::WriteAllText($SigningPropsPath, $propsContent + "`n", [System.Text.UTF8Encoding]::new($false))
  Write-Host ""
  Write-Host "Generated RSA-4096 release keystore: $ksFile"
  Write-Host "Wrote local gitignored config:       $SigningPropsPath"
  Write-Host "Back up $ksFile safely - losing it prevents in-place APK upgrades!"
  exit 0
}

# Parse versionName and package from AndroidManifest.xml
[xml]$ManifestXml = Get-Content $ManifestPath -Encoding UTF8
$PkgName = $ManifestXml.manifest.package
$VerName = $ManifestXml.manifest.GetAttribute("versionName", "http://schemas.android.com/apk/res/android")
if (-not $VerName) { $VerName = "1.0.0" }
Write-Host "Package: $PkgName  Version: $VerName"

# Resolve signing config (Env Vars > apk/signing.properties > Debug fallback)
$Props = Read-SigningProps $SigningPropsPath
$RelKeystore  = if ($env:ONEPPS_KEYSTORE)   { $env:ONEPPS_KEYSTORE }   else { $Props["keystore"] }
$RelAlias     = if ($env:ONEPPS_KEY_ALIAS)  { $env:ONEPPS_KEY_ALIAS }  else { $Props["keyAlias"] }
$RelStorePass = if ($env:ONEPPS_STORE_PASS) { $env:ONEPPS_STORE_PASS } else { $Props["storePass"] }
$RelKeyPass   = if ($env:ONEPPS_KEY_PASS)   { $env:ONEPPS_KEY_PASS }   else { $Props["keyPass"] }
if (-not $RelKeyPass) { $RelKeyPass = $RelStorePass }

$HasReleaseCfg = ($RelKeystore -and $RelAlias -and $RelStorePass -and (Test-Path $RelKeystore))
$EffectiveType = if ($BuildType -eq "auto") { if ($HasReleaseCfg) { "release" } else { "debug" } } else { $BuildType }

if ($EffectiveType -eq "release") {
  if (-not $HasReleaseCfg) {
    throw "Release signing config missing! Run '.\apk\build_apk.ps1 -InitReleaseKeystore' or set ONEPPS_KEYSTORE / ONEPPS_KEY_ALIAS / ONEPPS_STORE_PASS (or apk\signing.properties)."
  }
  $Keystore  = $RelKeystore
  $KeyAlias  = $RelAlias
  $StorePass = $RelStorePass
  $KeyPass   = $RelKeyPass
  Write-Host "Signing mode: RELEASE ($Keystore, alias=$KeyAlias)"
} else {
  New-Item -ItemType Directory -Force -Path $KeystoreDir | Out-Null
  $Keystore  = Join-Path $KeystoreDir "onepps-debug.jks"
  $KeyAlias  = "onepps-debug"
  $StorePass = "androiddebug"
  $KeyPass   = "androiddebug"
  Write-Host "Signing mode: DEBUG ($Keystore) -- for release builds run -InitReleaseKeystore" -ForegroundColor Yellow
}

# Pure ASCII staging dir (Windows aapt2 does not handle non-ASCII paths cleanly)
$Stage = Join-Path $env:TEMP "onepps_apk_build"

$SdkDir = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } elseif ($env:ANDROID_SDK_ROOT) { $env:ANDROID_SDK_ROOT } else { "$env:LOCALAPPDATA\Android\Sdk" }

$BuildToolsRoot = Join-Path $SdkDir "build-tools"
$BuildTools = Join-Path $BuildToolsRoot "34.0.0"
if (-not (Test-Path $BuildTools) -and (Test-Path $BuildToolsRoot)) {
  $cand = Get-ChildItem $BuildToolsRoot -Directory | Sort-Object Name -Descending | Select-Object -First 1
  if ($cand) { $BuildTools = $cand.FullName }
}

$AndroidJar = Join-Path $SdkDir "platforms\android-34\android.jar"
if (-not (Test-Path $AndroidJar) -and (Test-Path (Join-Path $SdkDir "platforms"))) {
  $plat = Get-ChildItem (Join-Path $SdkDir "platforms") -Directory | Sort-Object Name -Descending | Select-Object -First 1
  if ($plat) { $AndroidJar = Join-Path $plat.FullName "android.jar" }
}

$Aapt2 = Join-Path $BuildTools "aapt2.exe"
$D8 = Join-Path $BuildTools "d8.bat"
$ZipAlign = Join-Path $BuildTools "zipalign.exe"
$ApkSigner = Join-Path $BuildTools "apksigner.bat"

foreach ($f in @($Aapt2, $D8, $ZipAlign, $ApkSigner, $AndroidJar)) {
  if (-not (Test-Path $f)) {
    throw "Missing Android SDK tool: $f`nPlease install Android SDK (platforms;android-34 and build-tools;34.0.0) and set ANDROID_HOME."
  }
}
foreach ($cmd in @("javac", "jar", "keytool")) {
  if (-not (Get-Command $cmd -ErrorAction SilentlyContinue)) {
    throw "Missing JDK tool in PATH: $cmd`nPlease install JDK 17/21 and ensure JAVA_HOME\bin is in PATH."
  }
}

if (Test-Path $Stage) { Remove-Item -Recurse -Force $Stage }
New-Item -ItemType Directory -Force -Path `
  (Join-Path $Stage "assets\payload"), `
  (Join-Path $Stage "res"), `
  (Join-Path $Stage "src"), `
  (Join-Path $Stage "gen"), `
  (Join-Path $Stage "classes"), `
  (Join-Path $Stage "dex"), `
  $DistDir | Out-Null

function Copy-LfFile($src, $dst) {
  New-Item -ItemType Directory -Force -Path (Split-Path $dst) | Out-Null
  $text = [System.IO.File]::ReadAllText($src, [System.Text.UTF8Encoding]::new($false))
  $text = $text -replace "`r`n", "`n"
  if ($text.Contains("`r")) { throw "Unexpected CR in $src" }
  [System.IO.File]::WriteAllText($dst, $text, [System.Text.UTF8Encoding]::new($false))
}

# Stage manifest, res, and java sources
Copy-Item $ManifestPath (Join-Path $Stage "AndroidManifest.xml") -Force
Copy-Item (Join-Path $ApkDir "res\*") (Join-Path $Stage "res") -Recurse -Force
Copy-Item (Join-Path $ApkDir "src\*") (Join-Path $Stage "src") -Recurse -Force

# Stage universal payload (text scripts converted to strict LF; binary .ko copied verbatim)
$PayloadFiles = Get-ChildItem $PayloadSrc -Recurse -File
foreach ($pf in $PayloadFiles) {
  $rel = $pf.FullName.Substring($PayloadSrc.Length).TrimStart('\', '/')
  $dst = Join-Path (Join-Path $Stage "assets\payload") $rel
  if ($pf.Extension -in @(".sh", ".tsv", ".sha256")) {
    Copy-LfFile $pf.FullName $dst
  } else {
    New-Item -ItemType Directory -Force -Path (Split-Path $dst) | Out-Null
    Copy-Item $pf.FullName $dst -Force
  }
}

# Strict SHA-256 verification of all bundled device kernel payloads
$PjxKo = Join-Path $Stage "assets\payload\devices\pjx110\pjx110_pps_runtime.ko"
$PjxProf = Join-Path $Stage "assets\payload\devices\pjx110\zeroflash_profiles.tsv"
if ((Get-FileHash $PjxKo -Algorithm SHA256).Hash.ToLower() -ne "df1f06371abf0d8901296caa360f2b2a72223380ab3b85e1b1ee2f41ecaeb3d7") {
  throw "PJX110 pjx110_pps_runtime.ko SHA-256 mismatch!"
}
if ((Get-FileHash $PjxProf -Algorithm SHA256).Hash.ToLower() -ne "7b04bf659ffe910a3d0ce5861fef40c3a17e162902d84f53614acfa4c33823de") {
  throw "PJX110 zeroflash_profiles.tsv SHA-256 mismatch!"
}

$OpdShaFile = Join-Path $Stage "assets\payload\devices\opd2407\ko.sha256"
$OpdCount = 0
foreach ($line in Get-Content $OpdShaFile) {
  $t = $line.Trim()
  if (-not $t) { continue }
  $parts = $t -split '\s+'
  $expected = $parts[0].ToLower()
  $kver = $parts[1]
  $koFile = Join-Path $Stage "assets\payload\devices\opd2407\ko\$kver\opd2407_pps_cpa.ko"
  if (-not (Test-Path $koFile)) { throw "Missing OPD2407 KO for ${kver}: $koFile" }
  $actual = (Get-FileHash $koFile -Algorithm SHA256).Hash.ToLower()
  if ($actual -ne $expected) { throw "OPD2407 KO SHA-256 mismatch for ${kver}: actual=$actual expected=$expected" }
  $OpdCount++
}
$BuKo = Join-Path $Stage "assets\payload\common\oplus_batt_unlock.ko"
if ((Get-FileHash $BuKo -Algorithm SHA256).Hash.ToLower() -ne "4670926856f1eaf3282e1867419cf4eeb162c6b814fce3ce112af5326116bc2d") {
  throw "Common oplus_batt_unlock.ko SHA-256 mismatch!"
}
Write-Host "Verified universal payloads: PJX110 (1 GKI6.1 KO / 21 firmwares) + OPD2407 ($OpdCount KOs / 14 firmwares) + BattUnlock (1 zero-offset GKI6.1 KO)"

# 1. Compile resources
Write-Host "[1/6] aapt2 compile..."
& $Aapt2 compile --dir (Join-Path $Stage "res") -o (Join-Path $Stage "res.zip")
if ($LASTEXITCODE -ne 0) { throw "aapt2 compile failed" }

# 2. Link resources + manifest + assets
Write-Host "[2/6] aapt2 link..."
& $Aapt2 link `
  -I $AndroidJar `
  --manifest (Join-Path $Stage "AndroidManifest.xml") `
  -A (Join-Path $Stage "assets") `
  --java (Join-Path $Stage "gen") `
  -o (Join-Path $Stage "unsigned.apk") `
  (Join-Path $Stage "res.zip")
if ($LASTEXITCODE -ne 0) { throw "aapt2 link failed" }

# 3. Compile Java sources
Write-Host "[3/6] javac..."
$JavaFiles = @(
  (Get-ChildItem (Join-Path $Stage "src") -Recurse -Filter "*.java" | Select-Object -ExpandProperty FullName)
  (Get-ChildItem (Join-Path $Stage "gen") -Recurse -Filter "*.java" | Select-Object -ExpandProperty FullName)
)
& javac --release 8 -encoding UTF-8 -cp $AndroidJar -d (Join-Path $Stage "classes") @JavaFiles
if ($LASTEXITCODE -ne 0) { throw "javac failed" }

# 4. Dex classes
Write-Host "[4/6] d8..."
$ClassesJar = Join-Path $Stage "classes.jar"
& jar cf $ClassesJar -C (Join-Path $Stage "classes") .
if ($LASTEXITCODE -ne 0) { throw "jar cf failed" }
& $D8 --release --min-api 29 --lib $AndroidJar --output (Join-Path $Stage "dex") $ClassesJar
if ($LASTEXITCODE -ne 0) { throw "d8 failed" }

# 5. Pack classes.dex & zipalign
Write-Host "[5/6] pack classes.dex & zipalign..."
Push-Location (Join-Path $Stage "dex")
try {
  & jar uf (Join-Path $Stage "unsigned.apk") classes.dex
  if ($LASTEXITCODE -ne 0) { throw "jar uf failed" }
} finally {
  Pop-Location
}

& $ZipAlign -f -p 4 (Join-Path $Stage "unsigned.apk") (Join-Path $Stage "aligned.apk")
if ($LASTEXITCODE -ne 0) { throw "zipalign failed" }

# 6. Sign APK (v2 + v3 for minSdk 29+; no v1 Janus surface)
Write-Host "[6/6] apksigner ($EffectiveType)..."
if ($EffectiveType -eq "debug" -and -not (Test-Path $Keystore)) {
  & keytool -genkeypair -v `
    -storetype PKCS12 `
    -keystore $Keystore `
    -storepass $StorePass `
    -keypass $KeyPass `
    -alias $KeyAlias `
    -keyalg RSA -keysize 4096 -sigalg SHA256withRSA -validity 3650 `
    -dname "CN=OnePPS Debug, OU=Android, O=qimaoww, C=CN"
  if ($LASTEXITCODE -ne 0) { throw "keytool failed" }
}

$SignedStage = Join-Path $Stage "signed.apk"
& $ApkSigner sign `
  --ks $Keystore `
  --ks-key-alias $KeyAlias `
  --ks-pass "pass:$StorePass" `
  --key-pass "pass:$KeyPass" `
  --min-sdk-version 29 `
  --v1-signing-enabled false `
  --v2-signing-enabled true `
  --v3-signing-enabled true `
  --out $SignedStage `
  (Join-Path $Stage "aligned.apk")
if ($LASTEXITCODE -ne 0) { throw "apksigner sign failed" }

Write-Host ""
& $ApkSigner verify --verbose --print-certs $SignedStage
if ($LASTEXITCODE -ne 0) { throw "apksigner verify failed" }

$OutName = "OnePPS-v${VerName}-${EffectiveType}.apk"
$OutApk = Join-Path $DistDir $OutName
Copy-Item $SignedStage $OutApk -Force

$ApkInfo = Get-Item $OutApk
$ApkSha = (Get-FileHash $OutApk -Algorithm SHA256).Hash.ToLower()
Write-Host ""
Write-Host "Built Native Universal APK: $($ApkInfo.FullName) ($($ApkInfo.Length) bytes)"
Write-Host "Package:                    $PkgName"
Write-Host "BuildType:                  $EffectiveType (APK Sig v2 + v3, RSA-4096)"
Write-Host "APK SHA-256:                $ApkSha"
