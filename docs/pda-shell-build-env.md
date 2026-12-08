# PDA 壳 APK · 本机构建环境安装说明

| 项 | 内容 |
|---|---|
| 目标 | 在这台 Windows 电脑上能打出 APK（`assembleDebug` / `assembleRelease`） |
| 现状（2026-11-28 实测） | ✅ JDK 21（`C:\Path\Java\JDK\jdk-21.0.12.1`）；✅ Android SDK（`C:\Path\Android`，含 android-37.0 + build-tools 36.0.0 + platform-tools 37.0.3）；✅ Android Studio（`C:\Software\IT\Android\Android Studio`）；❌ 无 Gradle、无 wrapper |
| 目标机 | Urovo i6310，Android 12（API 31） |
| 结论 | SDK 工具链齐全，`pda-shell/build-apk.ps1` 已可离线出包；Gradle 仅在改用 Studio 工程时需要 |

---

## 0. 两条路，选一条即可

| 路线 | 体积 | 省心程度 | 适合 |
|---|---|---|---|
| **A. Android Studio**（推荐给人工操作） | 约 10 GB（含模拟器） | 最高，SDK/Gradle 全自带 | 你或安卓同事日常开发 |
| **B. 命令行 SDK + Gradle**（推荐给我直接跑） | 约 2~3 GB | 需要配环境变量 | 只出 APK、不装 IDE |

两条路可以只装一条。**如果希望我在这台机器上直接编译打包，选 B**。

---

## 1. 方案 A：Android Studio

1. 下载：<https://developer.android.com/studio>（Windows 版，约 1 GB）
2. **安装器只有两个可勾选项**（正常现象，SDK 不在安装器里下）：
   - ✅ `Android Studio`（约 4.3 GB）
   - ⬜ `Android Virtual Device`（模拟器，**不用勾**，真机调试即可，省 8~10 GB）
3. 首次启动 → Setup Wizard 选 **Custom**，把 **SDK 路径设为 `C:\Android\Sdk`**（避免用户名路径过长）
4. 向导/SDK Manager 中确认勾选：
   - Android SDK Platform-Tools
   - Android SDK Command-line Tools
   - **Android 14.0 (API 34)**
   - **Build-Tools 34.0.0**（需在 SDK Platforms 页勾选 "Show Package Details" 才会显示）
5. 装完设置用户环境变量 `ANDROID_HOME=C:\Android\Sdk`，并把 `%ANDROID_HOME%\platform-tools` 加入 PATH

---

## 2. 方案 B：命令行（推荐给我用）

### 2.1 目录规划

```
C:\Android\Sdk\                    ← ANDROID_HOME
├── cmdline-tools\latest\bin\      ← sdkmanager / avdmanager
├── platform-tools\                ← adb
├── platforms\android-34\
└── build-tools\34.0.0\
```

### 2.2 手工步骤（约 20 分钟，取决于网速）

```powershell
# 1) 建目录
New-Item -ItemType Directory -Force -Path C:\Android\Sdk\cmdline-tools | Out-Null

# 2) 下载命令行工具（版本号以官网最新为准）
#    https://developer.android.com/studio#command-line-tools-only
Invoke-WebRequest -Uri "https://dl.google.com/android/repository/commandlinetools-win-11076708_latest.zip" `
  -OutFile "$env:TEMP\cmdline-tools.zip"

# 3) 解压到 cmdline-tools\latest（注意层级：必须是 latest\bin\sdkmanager.bat）
Expand-Archive "$env:TEMP\cmdline-tools.zip" -DestinationPath "$env:TEMP\cmdline-tools" -Force
Move-Item "$env:TEMP\cmdline-tools\cmdline-tools" "C:\Android\Sdk\cmdline-tools\latest"

# 4) 环境变量（用户级，重开终端生效）
[Environment]::SetEnvironmentVariable("ANDROID_HOME", "C:\Android\Sdk", "User")
[Environment]::SetEnvironmentVariable("ANDROID_SDK_ROOT", "C:\Android\Sdk", "User")
$path = [Environment]::GetEnvironmentVariable("Path", "User")
[Environment]::SetEnvironmentVariable("Path", "$path;C:\Android\Sdk\platform-tools;C:\Android\Sdk\cmdline-tools\latest\bin", "User")

# 5) 新开一个 PowerShell，接受许可（一路 y）
$env:ANDROID_HOME = "C:\Android\Sdk"
$sdk = "C:\Android\Sdk\cmdline-tools\latest\bin\sdkmanager.bat"
for ($i = 0; $i -lt 30; $i++) { "y" } | & $sdk --licenses

# 6) 安装必需组件
& $sdk "platform-tools" "platforms;android-34" "build-tools;34.0.0"

# 7) 验证
adb version
& $sdk --list_installed
```

### 2.3 安装 Gradle

```powershell
# 方式一：scoop（若已装 scoop）
scoop install gradle

# 方式二：直接下载
Invoke-WebRequest -Uri "https://services.gradle.org/distributions/gradle-8.7-bin.zip" -OutFile "$env:TEMP\gradle.zip"
Expand-Archive "$env:TEMP\gradle.zip" -DestinationPath "C:\Android" -Force
[Environment]::SetEnvironmentVariable("GRADLE_HOME", "C:\Android\gradle-8.7", "User")
[Environment]::SetEnvironmentVariable("Path", [Environment]::GetEnvironmentVariable("Path","User") + ";C:\Android\gradle-8.7\bin", "User")
```

> 也可以先不装 Gradle：工程里带 `gradlew` wrapper，第一次构建会自动下载（同样需要能访问 `services.gradle.org`）。装一个本地 Gradle 更稳。

### 2.4 版本组合（已验证兼容）

| 组件 | 版本 | 说明 |
|---|---|---|
| JDK | 17 ~ 21 | 你的是 21，✅ 可用 |
| Gradle | 8.7 | AGP 8.5 要求 ≥ 8.7 |
| Android Gradle Plugin | 8.5.2 | compileSdk 34 |
| compileSdk / targetSdk | 34 | Android 12 设备向下兼容 |
| minSdk | 24 | 覆盖 i6310 及更老机型 |
| Build-Tools | 34.0.0 | |

---

## 3. 网络不通时的镜像

| 场景 | 做法 |
|---|---|
| `dl.google.com` 下载慢/超时 | 用国内 SDK 镜像（腾讯 `https://mirrors.cloud.tencent.com/AndroidSDK/`），或直接在 Android Studio 里挂代理 |
| Gradle 依赖下载慢 | 在工程 `settings.gradle` 的 `pluginManagement` 与 `dependencyResolutionManagement` 里加阿里云仓库：`https://maven.aliyun.com/repository/google`、`.../public`、`.../gradle-plugin` |
| Gradle 发行包下载慢 | 用本地安装的 Gradle（2.3），不依赖 wrapper 下载 |

---

## 4. 真机调试（i6310）

```powershell
# 1) 设备上：设置 → 关于手机 → 连点版本号 7 次 → 开发者选项 → USB 调试
# 2) 连 USB，手机上允许"USB 调试授权"
adb devices          # 应看到设备序列号
adb install -r app-debug.apk
adb logcat -s ScaleBridge:* SppScale:*
```

> Android 12 安装 APK 时，设备会要求允许"安装未知应用"，点允许即可。

---

## 5. 常见坑

| 现象 | 原因 | 处理 |
|---|---|---|
| `sdkmanager` 报 "Warning: Could not create file" | 解压层级多了一层 `cmdline-tools\cmdline-tools\` | 保证是 `cmdline-tools\latest\bin\sdkmanager.bat` |
| `sdkmanager` 找不到 Java | `JAVA_HOME` 未设或路径带空格 | 指向 `C:\Path\Java\JDK\jdk-21.0.12.1` |
| `gradle` 命令不存在 | PATH 未生效 | 重开终端；确认 `%GRADLE_HOME%\bin` |
| 构建报 `SDK location not found` | 缺 `local.properties` | 工程根目录写 `sdk.dir=C\:\\Android\\Sdk` |
| 首次构建卡在下载 | Gradle/AGP 依赖走国外源 | 按第 3 节配镜像 |
| `INSTALL_FAILED_UPDATE_INCOMPATIBLE` | 之前装过不同签名的包 | 先 `adb uninstall <包名>` |

---

## 6. 装完告诉我

把下面三条命令的输出发我即可确认环境就绪：

```powershell
java -version
adb version
gradle -v
```

我据此开始建 `pda-shell` 工程（WebView 壳 + 可配置地址 + 蓝牙 SPP 桥）。
