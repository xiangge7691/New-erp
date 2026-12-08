# ERP PDA 壳（Android）

WebView 容器 + 可配置访问地址 + 经典蓝牙 SPP 秤桥。网页仍部署在服务器，换地址不用重新发版。

- 包名：`com.tonghui.erp.pdashell`
- 支持：Android 7.0（API 24）~ 14（targetSdk 34），已在 API 37 编译
- 目标机：Urovo i6310（Android 12）

---

## 1. 构建

不依赖 Gradle 和网络，直接使用 Android SDK 自带工具链（aapt2 + javac + d8 + apksigner）：

```powershell
# SDK 默认 C:\Path\Android，如不同用 -Sdk 指定
powershell -NoProfile -ExecutionPolicy Bypass -File .\build-apk.ps1

# 指定路径与版本
powershell -NoProfile -ExecutionPolicy Bypass -File .\build-apk.ps1 `
  -Sdk "C:\Path\Android" -BuildTools "36.0.0" -Platform "android-37.0" `
  -VersionName "1.0.1" -VersionCode 2
```

产物：`build\app-debug.apk`（约 25 KB，v2/v3 签名）。

首次构建会在工程根目录生成 `debug.keystore`（口令 `android`）。**正式发布请换成固定签名的 keystore**，否则后续版本无法覆盖安装。

---

## 2. 安装

```powershell
adb install -r build\app-debug.apk
# 或把 APK 拷到 PDA 上点击安装（需允许"安装未知应用"）
```

首次启动会申请蓝牙权限（Android 12 必须），拒绝后读不到秤。

---

## 3. 使用

1. 首次打开 → 配置页，填服务器地址（`http://` 或 `https://` 均可）、环境名、设备编号；
2. 保存后进入 ERP 页面；
3. 右下角**齿轮**可随时改地址；
4. 配置页的「本机称重测试」不进入系统，直接验证蓝牙秤：
   - 刷新 → 选已配对设备 → 连接 → 放砝码 → 看大字读数与 `ST/US/OL` 标志。

---

## 4. 网页侧 API（`window.PdaScale`）
壳在页面加载完成后注入 `shim.js`，网页无需打包，直接用：

```js
PdaScale.available            // 是否运行在壳内
PdaScale.version              // "1.0"
PdaScale.listDevices()        // [{name, address}]
await PdaScale.connect(addr)  // 连接（15s 超时）
PdaScale.disconnect()
PdaScale.sendCommand('R')     // R 读取 / T 去皮 / Z 置零
PdaScale.getState()           // {connected, name, address, error, lastFrame, ts}
const off = PdaScale.onReading((frame, ts) => { /* 原始帧，交给 parser */ })
const off2 = PdaScale.onStateChange((state) => { /* 连接状态 */ })
off(); off2();                // 取消订阅
```

设计约定：**桥只传原始帧**（如 `ST,NT,+ 25.012kg`），协议解析放在网页，和 PC 测试页、`ScaleTool` 共用同一套正则，避免两份实现漂移。

### 安全边界

- 只在页面 host 等于配置的服务器 host 时允许调用（自检页除外），跳到第三方域名即失效；
- 拒绝 `file://`、`javascript:`、`data:` 地址；
- 不读取、不持久化登录凭证（页面用 `sessionStorage`）。

---

## 5. 打印

Android WebView **不支持** `window.print()`，`window.open()` 也返回 `null`，所以页面里
「打开空白弹窗 → `document.write(html)` → `printWindow.print()`」这套在壳内原本是无效的
（接口却返回成功，标签被标记"已打印"）。壳已接管：

| 页面写法 | 壳内行为 |
|---|---|
| `const w = window.open('', '_blank')` + `w.document.write(html)` + `w.print()` | 内容进内存缓冲，`print()` 走原生打印（A4 横向、无页边距） |
| `window.print()` | 打印当前页面（依赖页面自身 `@media print`） |
| `window.PdaPrint.printHtml(html, jobName)` | 直接打印指定 HTML，返回 `{ok, error}` |
| `window.PdaPrint.printPage()` | 打印当前页 |

实现：`PrintBridge.java` 用一个离屏 WebView 渲染 HTML，再交给 `PrintManager` 走系统打印对话框。

**前提**：设备上要有打印服务。Android 自带「保存为 PDF」；网络打印机通常需要 Mopria 之类的
打印服务插件，蓝牙标签机则需要厂商的打印服务或 SDK——这类机型 `PrintManager` 里可能看不到，
需要单独接入厂商 SDK。

---

## 6. 已知限制

| 限制 | 说明 |
|---|---|
| 一秤一主机 | SPP 单连接，PDA 连着时工位 PC 连不上 |
| 需系统先配对 | 壳只列已配对设备，不做蓝牙搜索 |
| 无后台保活 | 切后台较久可能被系统回收，重进页面重连即可 |
| 自检页不校验域名 | 仅内置页面可用，正常页面仍走域名白名单 |

---

## 7. 目录

```
pda-shell/
├── app/src/main/
│   ├── AndroidManifest.xml
│   ├── assets/shim.js          网页侧垫片（window.PdaScale）
│   ├── assets/selftest.html    本机称重测试页
│   └── java/com/tonghui/erp/pdashell/
│       ├── MainActivity.java   WebView 容器 + 配置页 + 权限
│       ├── ScaleBridge.java    @JavascriptInterface 暴露的桥
│       ├── SppClient.java      SPP 连接（三档降级）与按行切帧
│       └── AppPrefs.java       本地配置
└── build-apk.ps1               离线打包脚本
```
