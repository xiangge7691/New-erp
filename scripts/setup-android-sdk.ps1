# 一键安装 Android SDK（命令行版），供 PDA 壳 APK 构建使用
# 用法：powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\setup-android-sdk.ps1
# 可选：-WithGradle 同时安装 Gradle 8.7
param(
    [string]$SdkRoot = "C:\Android\Sdk",
    [string]$CmdlineToolsUrl = "https://dl.google.com/android/repository/commandlinetools-win-11076708_latest.zip",
    [string]$GradleVersion = "8.7",
    [switch]$WithGradle
)

$ErrorActionPreference = "Stop"

function Write-Step($msg) { Write-Host "`n==> $msg" -ForegroundColor Cyan }

# region 环境检查
Write-Step "检查 JDK"
if (-not $env:JAVA_HOME -or -not (Test-Path (Join-Path $env:JAVA_HOME "bin\java.exe"))) {
    throw "未找到 JAVA_HOME 或其中没有 java.exe。请先安装 JDK 17+ 并设置 JAVA_HOME。"
}
& "$env:JAVA_HOME\bin\java.exe" -version 2>&1 | Write-Host
# endregion

# region 目录准备
Write-Step "准备 SDK 目录：$SdkRoot"
New-Item -ItemType Directory -Force -Path $SdkRoot | Out-Null
$cmdlineRoot = Join-Path $SdkRoot "cmdline-tools"
New-Item -ItemType Directory -Force -Path $cmdlineRoot | Out-Null
# endregion

# region 下载并解压命令行工具
$sdkManager = Join-Path $SdkRoot "cmdline-tools\latest\bin\sdkmanager.bat"
if (Test-Path $sdkManager) {
    Write-Step "命令行工具已存在，跳过下载"
} else {
    Write-Step "下载 Android 命令行工具"
    $zip = Join-Path $env:TEMP "cmdline-tools.zip"
    if (-not (Test-Path $zip)) {
        Invoke-WebRequest -Uri $CmdlineToolsUrl -OutFile $zip -UseBasicParsing
    }
    $tmp = Join-Path $env:TEMP ("cmdline-unzip-" + [Guid]::NewGuid().ToString("N"))
    Expand-Archive $zip -DestinationPath $tmp -Force
    # zip 内层目录名固定为 cmdline-tools
    $inner = Get-ChildItem $tmp -Directory | Select-Object -First 1
    if (Test-Path (Join-Path $cmdlineRoot "latest")) {
        Remove-Item (Join-Path $cmdlineRoot "latest") -Recurse -Force
    }
    Move-Item $inner.FullName (Join-Path $cmdlineRoot "latest")
    Remove-Item $tmp -Recurse -Force -ErrorAction SilentlyContinue
}
# endregion

# region 环境变量
Write-Step "写入用户环境变量"
[Environment]::SetEnvironmentVariable("ANDROID_HOME", $SdkRoot, "User")
[Environment]::SetEnvironmentVariable("ANDROID_SDK_ROOT", $SdkRoot, "User")
$env:ANDROID_HOME = $SdkRoot
$env:ANDROID_SDK_ROOT = $SdkRoot

$userPath = [Environment]::GetEnvironmentVariable("Path", "User")
$adds = @(
    (Join-Path $SdkRoot "platform-tools"),
    (Join-Path $SdkRoot "cmdline-tools\latest\bin")
)
foreach ($p in $adds) {
    if ($userPath -notlike "*$p*") { $userPath = "$userPath;$p" }
}
$env:Path = "$env:Path;" + ($adds -join ";")
# endregion

# region 许可与组件
Write-Step "接受 SDK 许可（批量 y）"
$answers = @()
for ($i = 0; $i -lt 40; $i++) { $answers += "y" }
$answers | & $sdkManager --licenses 2>&1 | Out-Null

Write-Step "安装 platform-tools / platforms;android-34 / build-tools;34.0.0"
& $sdkManager "platform-tools" "platforms;android-34" "build-tools;34.0.0"
if ($LASTEXITCODE -ne 0) { throw "sdkmanager 安装失败，退出码 $LASTEXITCODE" }
# endregion

# region 可选：Gradle
if ($WithGradle) {
    $gradleHome = "C:\Android\gradle-$GradleVersion"
    if (Test-Path (Join-Path $gradleHome "bin\gradle.bat")) {
        Write-Step "Gradle 已存在，跳过"
    } else {
        Write-Step "下载 Gradle $GradleVersion"
        $zip = Join-Path $env:TEMP "gradle-$GradleVersion-bin.zip"
        if (-not (Test-Path $zip)) {
            Invoke-WebRequest -Uri "https://services.gradle.org/distributions/gradle-$GradleVersion-bin.zip" -OutFile $zip -UseBasicParsing
        }
        Expand-Archive $zip -DestinationPath "C:\Android" -Force
    }
    [Environment]::SetEnvironmentVariable("GRADLE_HOME", $gradleHome, "User")
    $userPath = [Environment]::GetEnvironmentVariable("Path", "User")
    if ($userPath -notlike "*$gradleHome\bin*") {
        [Environment]::SetEnvironmentVariable("Path", "$userPath;$gradleHome\bin", "User")
    }
}
# endregion

# region 结果
Write-Step "安装结果"
& $sdkManager --list_installed | Select-Object -First 20
Write-Host "`n完成。请重新打开终端以加载新的 PATH，然后执行：" -ForegroundColor Green
Write-Host "  adb version"
Write-Host "  sdkmanager --list_installed"
if ($WithGradle) { Write-Host "  gradle -v" }
# endregion
