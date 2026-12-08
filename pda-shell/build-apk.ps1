# ERP PDA 壳 · 离线打包脚本（aapt2 + javac + d8 + apksigner）
# 不依赖 Gradle / 网络，直接用 Android SDK 自带工具链产出 debug APK。
# 用法：
#   powershell -NoProfile -ExecutionPolicy Bypass -File .\build-apk.ps1
#   powershell -NoProfile -ExecutionPolicy Bypass -File .\build-apk.ps1 -Sdk "C:\Path\Android" -BuildTools "36.0.0" -Platform "android-37.0"
param(
    [string]$Sdk = "C:\Path\Android",
    [string]$BuildTools = "36.0.0",
    [string]$Platform = "android-37.0",
    [string]$VersionName = "1.0.0",
    [int]$VersionCode = 1
)

$ErrorActionPreference = "Stop"

$root = Split-Path -Parent $MyInvocation.MyCommand.Path
$main = Join-Path $root "app\src\main"
$out = Join-Path $root "build"
$bt = Join-Path $Sdk "build-tools\$BuildTools"
$androidJar = Join-Path $Sdk "platforms\$Platform\android.jar"

# region 环境检查
$cscDummy = $null
$javaHome = $env:JAVA_HOME
if (-not $javaHome -or -not (Test-Path (Join-Path $javaHome "bin\javac.exe"))) {
    throw "未找到 JAVA_HOME 或 javac，请先安装 JDK 17+ 并设置 JAVA_HOME。"
}
$javac = Join-Path $javaHome "bin\javac.exe"
$keytool = Join-Path $javaHome "bin\keytool.exe"
$env:Path = (Join-Path $javaHome "bin") + ";" + $env:Path

foreach ($p in @($bt, $androidJar)) {
    if (-not (Test-Path $p)) { throw "缺少 SDK 组件：$p" }
}
$env:ANDROID_HOME = $Sdk
$env:ANDROID_SDK_ROOT = $Sdk
# endregion

# region 清理
if (Test-Path $out) { Remove-Item $out -Recurse -Force }
New-Item -ItemType Directory -Force -Path $out, "$out\gen", "$out\classes", "$out\dex" | Out-Null
# endregion

# region 资源与清单
Write-Host "==> aapt2 link" -ForegroundColor Cyan
$linkArgs = @(
    "link",
    "-o", "$out\base.apk",
    "-I", $androidJar,
    "--manifest", (Join-Path $main "AndroidManifest.xml"),
    "-A", (Join-Path $main "assets"),
    "--java", "$out\gen",
    "--min-sdk-version", "24",
    "--target-sdk-version", "34",
    "--version-code", "$VersionCode",
    "--version-name", $VersionName,
    "--auto-add-overlay"
)
$resDir = Join-Path $main "res"
if (Test-Path $resDir) {
    & (Join-Path $bt "aapt2.exe") compile --dir $resDir -o "$out\res.zip"
    if ($LASTEXITCODE -ne 0) { throw "aapt2 compile 失败" }
    $linkArgs += @("-R", "$out\res.zip")
}
& (Join-Path $bt "aapt2.exe") @linkArgs
if ($LASTEXITCODE -ne 0) { throw "aapt2 link 失败" }
# endregion

# region 编译 Java
Write-Host "==> javac" -ForegroundColor Cyan
$sources = @()
$sources += (Get-ChildItem -Recurse -Filter *.java (Join-Path $main "java") | ForEach-Object { $_.FullName })
$genJava = Get-ChildItem -Recurse -Filter *.java "$out\gen" -ErrorAction SilentlyContinue
if ($genJava) { $sources += ($genJava | ForEach-Object { $_.FullName }) }
if ($sources.Count -eq 0) { throw "没有找到 Java 源码" }

& $javac -encoding UTF-8 -source 8 -target 8 -bootclasspath $androidJar -nowarn -d "$out\classes" @sources
if ($LASTEXITCODE -ne 0) { throw "javac 编译失败" }
# endregion

# region dex
Write-Host "==> d8" -ForegroundColor Cyan
$classes = Get-ChildItem -Recurse -Filter *.class "$out\classes" | ForEach-Object { $_.FullName }
& (Join-Path $bt "d8.bat") --lib $androidJar --min-api 24 --output "$out\dex" @classes
if ($LASTEXITCODE -ne 0) { throw "d8 转换 dex 失败" }
# endregion

# region 打包
Write-Host "==> 合并 classes.dex" -ForegroundColor Cyan
Copy-Item "$out\base.apk" "$out\unsigned.apk" -Force
Add-Type -AssemblyName System.IO.Compression.FileSystem
$zip = [System.IO.Compression.ZipFile]::Open("$out\unsigned.apk", "Update")
try {
    $existing = $zip.GetEntry("classes.dex")
    if ($existing) { $existing.Delete() }
    [System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile($zip, "$out\dex\classes.dex", "classes.dex") | Out-Null
} finally {
    $zip.Dispose()
}

Write-Host "==> zipalign" -ForegroundColor Cyan
& (Join-Path $bt "zipalign.exe") -f 4 "$out\unsigned.apk" "$out\aligned.apk"
if ($LASTEXITCODE -ne 0) { throw "zipalign 失败" }
# endregion

# region 签名
$keystore = Join-Path $root "debug.keystore"
if (-not (Test-Path $keystore)) {
    Write-Host "==> 生成 debug keystore" -ForegroundColor Cyan
    & $keytool -genkeypair -keystore $keystore -storepass android -keypass android `
        -alias androiddebugkey -keyalg RSA -keysize 2048 -validity 10000 `
        -dname "CN=Android Debug,O=Android,C=US" | Out-Null
}

Write-Host "==> apksigner" -ForegroundColor Cyan
& (Join-Path $bt "apksigner.bat") sign `
    --ks $keystore --ks-pass pass:android --key-pass pass:android `
    --out "$out\app-debug.apk" "$out\aligned.apk"
if ($LASTEXITCODE -ne 0) { throw "apksigner 签名失败" }

& (Join-Path $bt "apksigner.bat") verify --print-certs "$out\app-debug.apk" | Select-Object -First 4
# endregion

$apk = Get-Item "$out\app-debug.apk"
Write-Host ""
Write-Host ("APK: " + $apk.FullName) -ForegroundColor Green
Write-Host ("大小: " + [math]::Round($apk.Length / 1KB, 1) + " KB")
Write-Host "安装: adb install -r `"$($apk.FullName)`""
