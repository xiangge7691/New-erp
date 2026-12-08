# PDA 直连电子秤（经典蓝牙 SPP）· 原生桥接方案

| 项 | 内容 |
|---|---|
| 版本 | V2.0（PDA 独立称重口径） |
| 日期 | 2026-11-28 |
| 前提 | ① 称重必须在 PDA 上完成；② 称重值即入库数量；③ 秤为经典蓝牙 SPP（`BthModem` COM4/COM5），协议安衡 ZCS+R |
| 关联 | 桌面/网关方案见 [pda-weighing-scale-integration-plan.md](pda-weighing-scale-integration-plan.md) |

---

## 0. 结论

1. **PDA 上没有任何浏览器方案能读 SPP**：Web Bluetooth 只做 BLE，Web Serial 在 Android 不存在，Chrome 的 `navigator.serial` 是 undefined。所以"改造 web 端"在 PDA 上必须落成**原生桥接**——网页还是那套网页，但需要一层原生能力。
2. 推荐 **WebView 壳 + JSBridge**（方案 A1）：把现有 PDA 网页装进一个薄壳 App，原生侧负责 SPP 连接与字节流，通过 `window.PdaScale` 把**原始帧**交给网页，网页复用同一套 `parser.js` 解析。
3. 备选 **本地网关 APK**（方案 A2）：只做一个 127.0.0.1 的读数服务，PDA 继续用浏览器访问，页面 fetch 本地端口。适合"不想换掉浏览器工作流"的场景。
4. 若不愿维护 APK，可换 **BLE 透传模块**（方案 B），代价是硬件改造，且必须用 Chrome 而非厂商 WebView 浏览器。
5. 协议的解析细节已从 opencode 历史中**完整恢复**（见第 1 节），不需要再试错。

---

## 1. 已恢复的资产（可直接复用）

opencode 的项目 `C:\\Users\\87954\\Desktop\\scale_demo_cs` 源码已从会话库恢复，编译并通过全部测试：

```
_analysis/scale-tool-recovered/ScaleTool/
├── src/Protocol.cs        协议解析（107 行，纯逻辑）
├── src/MainForm.cs        串口收发与界面（实现参考）
├── src/Program.cs         入口（支持 /sim）
├── src/app.manifest       DPI 感知
├── tools/ProtocolTest.cs  29 项断言
├── tools/run-tests.ps1    一键编译+跑测
├── build.ps1              单文件编译（csc /target:winexe）
└── README.md
```

验证结果：`run-tests.ps1` 输出 **ALL TESTS PASSED**（含文档正负示例、超载、皮重/毛重、前导零、非法输入、组帧往返）。

**协议要点（已确认）**：

| 项 | 值 |
|---|---|
| 帧格式 | `ST,NT,+  0.071kg\r\n`；Header1=ST/US/UN/OL，Header2=NT/TR/GS |
| 重量字段 | 8 位 = 1 位符号 + 7 位数字（兼容不定长、前导零、负零） |
| 串口 | 8 数据位、1 停止位、无校验（每字节 10 位）；波特率文档未写，默认 9600 |
| 结束符 | `LF` 或 `ETX`；`STX` 复位缓冲；忽略 `CR` |
| 指令 | `R` 读一次、`T` 去皮、`Z` 置零；仪表返回 CR LF |
| 单位 | kg / g / t，可能为空（沿用上次） |

> 也就是说：**协议不用再猜**，Android 侧只需把 SPP 字节流按 `\n` 切行，其余交给网页里现成的解析器。

---

## 2. 方案对比

| 方案 | 形态 | 页面改动 | 新增依赖 | 工期 | 风险 |
|---|---|---|---|---|---|
| **A1 WebView 壳 + JSBridge**（推荐） | 一个薄壳 APK，内嵌现有 PDA 网页 | 加 `transport-bridge.js` | APK 打包/分发 | 约 2 周 | 壳的维护、Android 版本兼容 |
| **A2 本地网关 APK** | 一个常驻服务 APK，页面仍用浏览器 | 加 `transport-gateway.js` | APK + 本机 HTTP | 约 2 周 | PNA/混合内容、双应用状态 |
| **B 换 BLE 透传模块** | 硬件改造，Web Bluetooth 直连 | 加 `transport-bluetooth.js` | 硬件 | 1 周 + 硬件周期 | 必须 Chrome、WebView 不支持 |
| C 手填兜底 | 无 | 授权+留痕 | 无 | 2 天 | 无自动化，但必须保留 |

**推荐 A1**：确定性最高，网页几乎不用改，协议只维护一份；`PdaScale` 桥接口设计成通用传输层，将来换 BLE 秤也能复用。

---

## 3. 方案 A1：WebView 壳 + JSBridge

### 3.1 架构

```
┌──────────────────── 壳 App（Kotlin）────────────────────┐
│ MainActivity                                            │
│  └─ WebView（加载 https://erp/pda/，仅白名单域名注入桥） │
│       └─ window.PdaScaleNative  ← addJavascriptInterface│
│            ├─ listDevices()   已配对设备（含名称/MAC）   │
│            ├─ connect(mac)    建立 SPP 连接              │
│            ├─ sendCommand(R/T/Z)                        │
│            └─ onReading(cb)   逐行推送原始帧             │
│  └─ SppScaleClient（BluetoothSocket + 读线程 + 重连）    │
│  └─ ScaleState（单例：连接状态/最后帧/错误）             │
└──────────────────────────┬──────────────────────────────┘
                           │ SPP (RFCOMM, UUID 00001101-…)
                    安衡电子秤
```

### 3.2 壳的关键实现点

| 点 | 做法 |
|---|---|
| 权限 | Android 12+ 申请 `BLUETOOTH_CONNECT`（连已配对设备只需它）；11 及以下用 `BLUETOOTH`/`BLUETOOTH_ADMIN`，搜索才需要定位权限 |
| 设备发现 | 优先 `getBondedDevices()` 列已配对设备（SPP 必须先系统配对），过滤名称含"安衡/秤/SPP/Scale"或全部列出让用户选 |
| 连接 | `createRfcommSocketToServiceRecord(SPP_UUID)`；失败降级 `createInsecureRfcommSocket`，再降级反射 `createRfcommSocket(1)`（部分模块只认 channel 1） |
| 读线程 | 后台线程阻塞读 `InputStream`，按 `\n`/`0x03` 切行，`Handler` 回主线程 `evaluateJavascript` 推送 |
| 重连 | 断线后 3 次退避重连（1s/3s/5s），并向前端发 `state=disconnected` |
| 生命周期 | `onPause` 保持连接（称重期间不主动断）；`onDestroy` 关闭 socket |
| 安全 | `addJavascriptInterface` 仅对 `https://erp` 注入（`onPageStarted` 判断 host）；`allowFileAccess=false`；`mixedContentMode=NEVER_ALLOW`；`setSafeBrowsingEnabled(true)` |
| 兼容 | `minSdk 24`（Android 7）、`targetSdk 34`；WebView 版本过旧时提示升级 |

### 3.3 JSBridge 契约（前端只用这一层）

```ts
interface PdaScale {
  readonly version: string          // "1.0"
  readonly available: boolean       // 壳存在且蓝牙可用
  listDevices(): Promise<Array<{ name: string; address: string }>>
  connect(address?: string): Promise<{ name: string; address: string }>
  disconnect(): Promise<void>
  sendCommand(cmd: 'R' | 'T' | 'Z'): Promise<void>
  getState(): { connected: boolean; name?: string; lastFrame?: string; ts?: number; error?: string }
  onReading(cb: (frame: string, ts: number) => void): () => void
  onStateChange(cb: (state: ReturnType<PdaScale['getState']>) => void): () => void
}
```

**设计要点**：桥只传**原始帧字符串**，解析、稳定判定、单位换算全部留在网页的 `parser.js`——与 PC 测试页、`ScaleTool` 使用同一套规则，协议永远只有一份实现。

### 3.4 前端接入（`pda/src/scale/`）

```
scale-manager.js      统一状态机，按通道选择 transport
transport-bridge.js   包装 window.PdaScaleNative → 事件流
transport-serial.js   PC 端 Web Serial（保留）
transport-gateway.js  本地网关（备用）
transport-manual.js   手填兜底
parser.js             安衡协议（把恢复的 Protocol.cs 逻辑 1:1 移植为 JS）
```

降级顺序：`PdaScaleNative` → 本地网关 → Web Serial → 手填。任何一步失败都不得阻塞扫码与提交。

### 3.5 交互（与 PC 一致）

- 入库明细行显示：`应称 25.000 kg · 实称 25.012 kg · 差异 +0.012 kg · 已称重`
- 行内「称重」打开 `WeighSheet`：大字读数、稳定灯、去皮/置零、取值、手填切换
- 稳定后才允许「使用该重量」；超差红字提示，需主管授权
- 秤未连接时按钮显示「电子秤未连接 · 手填」

### 3.6 壳到底要打包什么（不要理解成"把前端编译进 APK"）

**必须打包进 APK 的只有原生能力**：WebView 容器、蓝牙权限、SPP 连接、JSBridge。前端产物**不需要**塞进 APK。

| 做法 | 包内内容 | 升级方式 | 适用 |
|---|---|---|---|
| **远程加载（推荐）** | 一个 WebView + `loadUrl("https://erp/pda/")` | 改前端只需重新部署，APK 不动 | 现场有网（现状就是在线作业） |
| 内置离线包 | 前端 `dist/` 打进 assets，本地 `file://` 加载 | 每次改前端都要重发 APK | 需要离线作业 |

选远程加载的理由：
1. 现场本来就是在线作业（扫码/确认都调后端），离线包没有收益；
2. 换样式、改字段不用重新装机，避免"现场版本不一致"；
3. APK 只剩壳，体积 3~5MB，逻辑 200 行以内，维护成本极低。

配套要求：
- 首屏加"网络异常"兜底页，避免白屏；
- 壳内做一次 `GET /api/pda/app/version` 版本检查，低于最低版本时提示更新（不强制也可）；
- 签名固定，后续升级必须同一 keystore，否则无法覆盖安装；
- 若客户有 MDM，可直接推送安装包。

**代价清单**（要提前和现场说清）：
- 首次需安装 APK 并授予蓝牙权限；
- 壳内 WebView 内核版本受设备限制，过旧需升级系统 WebView；
- 扫码枪如果走系统级"键盘输入"则无影响；若走厂商广播/Intent，则需要在壳里额外转发（现有页面用隐藏输入框接收扫码，属于前者，一般不受影响）。

---

## 4. 方案 A2：本地网关 APK（备选）

```
秤 ──SPP──> 网关 APK（前台服务）
              ├─ 串口线程解析帧，维护最新读数
              ├─ 127.0.0.1:18080 /weight（JSON）
              ├─ /stream（SSE 推送）
              └─ /health（端口、连接状态、最后帧）
                     ▲
              浏览器 fetch / EventSource
```

优点：不接管 WebView，PDA 继续用现有浏览器与书签；页面只多一个 `transport-gateway.js`。
缺点：
- Android 页面若是 **HTTPS**，访问 `http://127.0.0.1` 需处理混合内容与 Chrome 的 Private Network Access 预检；
- 需要常驻前台服务（通知栏常驻），杀后台后称重静默失效；
- 多一层进程，排障更绕。

只有在"现场坚持不换浏览器入口"时才推荐。

---

## 5. 方案 B：换 BLE 模块

- 若安衡支持选配 BLE（或外挂 BLE 串口透传模块），换成 BLE 后网页可用 **Web Bluetooth** 直连，无需 APK。
- **硬前提**：PDA 必须用 **Chrome**（Android WebView 不支持 Web Bluetooth），且页面为 HTTPS。
- 代价：每台秤改硬件；不同批次模块 Service UUID 可能不同，仍需协议适配层。
- 结论：**短期不做**，作为"不想维护 APK"时的长期替代。

---

## 6. 后端改造（称重即入库数量）

### 6.1 口径落法

`StockServiceImpl.applyInbound` 直接读 `detail.getQuantity()` 写库存，因此最小改动是：

1. `stock_in_detail` 增加 `expected_quantity`（原单据数量）与 `actual_weight` 等字段；
2. 称重提交时写 `actual_weight`；
3. **确认入库时**（`PdaStockServiceImpl.confirm` → `stockInService.confirmStockIn`）把 `quantity = actual_weight`，原值保留在 `expected_quantity`；
4. 这样库存、流水、报表全部按实称，`applyInbound` 一行不用改。

```sql
ALTER TABLE stock_in_detail
  ADD COLUMN expected_quantity decimal(18,4) NULL COMMENT '原单据数量',
  ADD COLUMN actual_weight     decimal(18,4) NULL COMMENT '实称净重',
  ADD COLUMN weight_unit       varchar(8)    NULL COMMENT '重量单位',
  ADD COLUMN weight_source     varchar(8)    NULL COMMENT 'SCALE/MANUAL',
  ADD COLUMN scale_no          varchar(64)   NULL COMMENT '秤编号',
  ADD COLUMN weigh_time        datetime      NULL COMMENT '称重时间';
```

新增 `stock_weigh_record`：`biz_type/biz_id/detail_id/label_code/gross/tare/net/unit/expected/deviation/stable/source/scale_no/raw_frame/operator/device_no/authorizer/reason/request_id/weigh_time` + 审计字段，**只增不改**。

### 6.2 接口

| 方法 | 路径 | 说明 |
|---|---|---|
| POST | `/api/pda/stock/tasks/{type}/{id}/lines/{lineId}/weigh` | 提交称重（幂等 `requestId`） |
| POST | `/api/pda/stock/tasks/{type}/{id}/lines/{lineId}/weigh/cancel` | 撤销（需授权，留痕） |
| GET | `/api/pda/stock/scale/config` | 容差、单位、是否强制称重 |
| GET | `/api/pda/stock/tasks/{type}/{id}` | 详情增加重量字段与"待称重行" |

### 6.3 确认入库校验

```
1) 所有需称重明细已称重，否则：还有 N 行未称重，不能确认入库
2) 所有标签已扫（现有逻辑不变）
3) quantity = actual_weight；差异 = actual - expected
4) |差异| ≤ max(绝对容差, expected × 百分比) 才可直接确认；
   超出需主管授权并填原因；超过上限（建议 5%）禁止确认，走异常流程
```

### 6.4 两个必须提前定的坑

1. **标签数量**：入库码标签在称重前打印，印的是单据数量；实称后系统数量与标签不一致。
   - 方案 i：标签只印身份码（单号/物料/批号/库位），不印数量 —— 最干净；
   - 方案 ii：称重后再打印 —— 会改变现有"先打印后扫码"的作业顺序；
   - 方案 iii：标签保留计划数量，系统以实称为准，界面标注"以系统为准" —— 改动最小但需在 GMP 文件里写清。
2. **一台秤只能连一个主机**：SPP 单连接，PDA 连着时工位 PC 就连不上（反之亦然）。若两边都要过秤，必须约定分工，或 PC 只做查询/复核。

---

## 7. GMP 与审计

| 要求 | 落地 |
|---|---|
| 可追溯 | 称重记录独立表 + 原始帧 + 秤编号 + 设备号 + 操作人 + 服务端时间 |
| 不可篡改 | 只增不改，撤销用新记录/状态，走 `@OperationLog` 与字段审计 |
| 授权 | 手填、超差必须记录授权人与原因 |
| 量值溯源 | 二期接设备台账，校验秤的校准有效期 |
| 防误读 | 稳定标志 + 人工点"使用该重量" + 容差提示 |

---

## 8. 工期（人日）

| 阶段 | 内容 | 工期 |
|---|---|---|
| 1 | 后端：表、实体、DTO、称重接口、确认校验、quantity 覆盖 | 3 |
| 2 | 前端：`scale/` 驱动层、parser.js（移植 Protocol.cs）、`WeighSheet`、入库页集成 | 3.5 |
| 3 | 壳 App：WebView、JSBridge、SPP 连接/重连、权限、白名单注入 | 4 |
| 4 | 真机联调：配对、断连、手填降级、超差授权、审计核对 | 2.5 |
| 5 | 打包分发、操作说明、培训 | 1 |
| 合计 | | **14 人日（约 3 周）** |

若只做 A2 网关，壳的 4 人日可降到 2.5（少了 WebView 兼容），但联调风险上升。

---

## 9. 风险

| 风险 | 影响 | 应对 |
|---|---|---|
| PDA 型号/Android 版本未知，个别国产机 SPP 栈异常 | 连不上/易断 | 阶段 0 先用一台真机验证 `createRfcommSocket` 三档降级 |
| 秤被 PC 占用 | PDA 连不上 | 界面明确"秤已被占用"，操作规范约定单主机 |
| WebView 版本过旧 | 页面白屏/JS 报错 | 检测内核版本并提示升级；或内置 X5/系统 WebView 更新 |
| APK 分发与升级 | 现场装不上/版本不一致 | 提供二维码下载 + 版本检查接口；保留浏览器访问作为只读兜底 |
| 标签数量与实称不一致 | 现场对不上账 | 6.4 的三个方案先定一个 |
| 超差处理规则未定 | 无法确认/随意确认 | 用 `system_config` 配置容差，默认 ±0.5% 或 ±0.05kg |
| 前端目录在工作区外 | 无法直接落码 | 授权 `C:\\Work\\Java\\art-design-pro-main\\pda` |

---

## 10. 待确认

| # | 问题 | 为什么必须先定 |
|---|---|---|
| 1 | PDA 品牌型号、Android 版本、是否允许安装自研 APK？ | 决定 A1 是否可行，以及权限/内核兼容 |
| 2 | 同一台秤是否还要给工位 PC 用？ | SPP 单连接，决定是否需要"一秤多端"方案 |
| 3 | 称重节奏：逐行称（扫一件称一件）还是整车称后按比例分摊？ | 决定 UI 与数据模型（分摊需要新表） |
| 4 | 标签数量怎么处理（6.4 的 i/ii/iii）？ | 决定打印时机与现场 SOP |
| 5 | 超差规则：允许偏差多少？超差是"授权放行"还是"禁止"？ | 决定确认入库的校验 |
| 6 | 是否需要"无秤时手填"仍然可用（我建议保留，强制授权）？ | 决定降级路径 |
| 7 | 是否保留 PC 端 Web Serial 作为复核/备用？ | 决定是否同时维护两条通道 |

---

## 11. 建议的推进顺序

1. **阶段 0（半天）**：拿一台目标 PDA，写 30 行 demo 验证"配对 → SPP 连接 → 收到 `ST,NT,...`"，这是全局唯一的技术未知点；
2. 阶段 0 通过后并行：后端（1）+ 前端（2）+ 壳（3）；
3. 真机联调（4）→ 打包分发（5）。

只要阶段 0 能收到帧，后面都是工程量；收不到，就退回方案 A2 或换 BLE 模块。

---

## 12. 优博讯（Urovo）适配要点

### 12.1 机型与系统（以"设置 → 关于手机"为准）

| 系列 | 常见 Android | 蓝牙权限要点 |
|---|---|---|
| i6300 | 8.1 | 安装时授予 `BLUETOOTH`/`BLUETOOTH_ADMIN` |
| **i6310（本现场）** | **9~12，你的机器是 12（API 31）** | **运行时申请 `BLUETOOTH_CONNECT`**；`targetSdk ≥ 31` 时所有带 intent-filter 的组件必须写 `android:exported` |
| RT40 / RT40S | 10~11 | 同上（无运行时蓝牙权限） |
| DT40 | 11 | 同上 |
| DT50 / DT50 5G | 11~13 | Android 12+ 需运行时 `BLUETOOTH_CONNECT` |
| DT66 / CT48 / CT58 | 13+ | 同上；常驻通知还需 `POST_NOTIFICATIONS` |

> 结论：**Android 12 及以上要动态申请蓝牙权限**，这是壳里最容易漏的一步。

### 12.2 上机先确认三件事（约 5 分钟）

1. **系统信息**：设置 → 关于手机，记录型号、Android 版本、WebView 内核版本（低于 Chrome 80 需升级）；
2. **有没有现成的秤能力**：应用列表里是否有"蓝牙秤 / 电子秤 / 外设设置 / Urovo 外设"，以及"扫描设置"里是否有 **键盘模拟（KeyWedge）** 开关；
3. **能不能收到帧**：把秤在系统蓝牙里配对，装个通用串口 App（如 Serial Bluetooth Terminal）连上，看是否出现 `ST,NT,...`。

判读：
- 第 3 步能出帧 → 方案成立，按本文实施；
- 第 2 步发现系统自带秤服务、且能把读数打进输入框 → 可省掉 APK（可能性较低，但值得花 2 分钟看）；
- 第 2 步只有"键盘模拟"（面向扫码枪）→ **不能**用于秤，仍需壳。

### 12.3 Urovo 上的三个特有坑

| 坑 | 说明 | 应对 |
|---|---|---|
| 后台被杀 | Urovo 有自启动/省电白名单 | 壳加入"自启动白名单"，并在说明里写清 |
| 扫码枪模式 | 现网页靠隐藏输入框接键盘模拟；若现场改成广播/Intent 模式，网页收不到 | 保持键盘模拟；若必须广播，在壳里转发到 JS |
| WebView 内核旧 | 老机型系统 WebView 版本低，Vue3 页面可能白屏 | 启动时检测 UA 内核版本，低于要求提示升级或改用 X5 |

### 12.4 分发与升级

- 优先用 **Urovo MDM / 设备管理平台**批量推送安装（现场多台时省事）；
- 否则：APK 放 Nginx，做下载页 + 二维码，扫码安装；
- 签名必须固定（同一 keystore），版本号递增，壳内调 `/api/pda/app/version` 检查更新；
- 壳只加载 `https://erp/pda/`，前端更新不需要重新发 APK。

---

## 13. 可配置访问地址的通用壳（一次打包，多现场复用）

### 13.1 可行，而且是正确做法

壳只提供**原生能力**（蓝牙 + WebView），页面来源本来就该做成配置项。这样：

- 一个 APK 可同时用于测试环境、生产环境、多个客户现场；
- 换服务器地址、换域名、换部署路径都不用重新发版；
- 将来同一套壳还能装其他模块（仓储/生产），只是 URL 不同。

**但要说清边界**：地址可配置 ≠ 免安装。APK 仍然要装一次，Android 12 上还要授一次蓝牙权限。

### 13.2 配置项

| 配置 | 必填 | 说明 |
|---|---|---|
| 服务器地址 | 是 | 如 `http://192.168.5.100:8080/pda/` 或 `https://erp.example.com/pda/`；**http / https 都支持，不做警告** |
| 环境名称 | 否 | 显示在标题栏，如"生产/测试"，防止装错环境 |
| 设备编号 | 否 | 默认取 Android ID，可覆盖为 `PDA-A03`，随称重请求上报 |
| 自动连接秤 | 否 | 记住上次秤的 MAC，进入称重页自动重连 |
| 调试开关 | 否 | 显示 WebView 控制台、允许 http、显示原始帧日志 |

### 13.3 首次启动与修改入口

```
首次启动（无配置）
  └─ 配置页：扫码填入 / 手动输入 / 选择历史
        └─ 校验通过 → 保存 → loadUrl(baseUrl)

已配置
  └─ 直接进入页面
        └─ 修改入口：设置页「关于」连点版本号 5 次（或长按标题），
           避免操作工误改
```

扫码配置的二维码内容（部署时打印一张贴墙上即可）：

```
erp-pda://config?base=https%3A%2F%2Ferp.example.com%2Fpda%2F&device=PDA-A03&env=生产
```

### 13.4 校验与安全（这部分不能省）

| 规则 | 原因 |
|---|---|
| 允许 `http://` 与 `https://`，均不告警 | 内网 http 是正常部署形态，现场不需要额外提示 |
| 拒绝 `file://`、`javascript:`、`data:`、`intent://` | 防止本地文件被当成页面加载、防止注入 |
| JSBridge 只对**当前配置的 host** 注入 | 页面跳到第三方域名时立即移桥，避免蓝牙能力被外部页面调用 |
| `allowFileAccess=false`、`mixedContentMode=NEVER_ALLOW` | 默认关闭危险能力 |
| 不持久化登录 token | 现有页面用 `sessionStorage`，壳不碰凭证 |
| 配置写入 SharedPreferences（可选 EncryptedSharedPreferences） | 防篡改；企业设备可接受普通存储 |

> **http 的影响范围（已核实）**：现有 PDA 页面拍照用的是 `<input type="file" capture="environment">`，属于普通表单行为，http 下正常；页面没有用 `getUserMedia` 实时预览，所以不做 HTTPS 也不会掉功能。唯一受影响的是将来若引入 Web Bluetooth（本方案不用）。

### 13.5 版本检查与升级

- 壳启动时请求 `GET {baseUrl}/api/pda/app/version`，返回：

```json
{ "minVersion": 3, "latestVersion": 5, "url": "/download/pda-shell-5.apk", "notes": "修复断连重试" }
```

- 低于 `minVersion` → 强制提示下载；低于 `latestVersion` → 可跳过；
- Android 12 安装 APK 需要 `REQUEST_INSTALL_PACKAGES` 且用户手动确认，无法静默安装；
- 多台设备优先走 Urovo MDM 推送，避免逐台点。

### 13.6 两个必须提前说清的约束

1. **同源部署**：现有 PDA 页面用相对路径 `/api/...`，所以 `baseUrl` 必须与后端同源（Nginx 同域反代）。若要跨域，得改 CORS 与 `api.js` 的 base URL。
2. **一秤一主机**：SPP 单连接，PDA 连着时工位 PC 连不上；同一台秤不能既给 PDA 又给 PC 同时用。

### 13.7 首个可运行版本（已产出）

`pda-shell/` 工程已实现第 13 节设计，并**不依赖 Gradle**（aapt2 + javac + d8 + apksigner 离线打包）：

| 能力 | 状态 |
|---|---|
| WebView 加载可配置地址（http/https 均可） | ✅ |
| 配置页 + 右下角齿轮重新配置 | ✅ |
| `window.PdaScale`（listDevices/connect/disconnect/sendCommand/onReading/onStateChange） | ✅ |
| SPP 三档降级连接（标准/不安全/反射 channel 1） | ✅ |
| 域名白名单注入、拒绝 file:// | ✅ |
| 内置「本机称重测试」页（选秤→连接→读数→R/T/Z） | ✅ |
| 打印：接管 `window.print` / 空白 `window.open`，走系统打印（A4 横向） | ✅ |
| Android 12 蓝牙运行时权限 | ✅ |
| 工程：`pda-shell/`，产物 `build/app-debug.apk`（约 25 KB） | ✅ |
