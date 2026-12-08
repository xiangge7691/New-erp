# PDA 入库接入电子秤（蓝牙串口）· 改造方案

| 项 | 内容 |
|---|---|
| 版本 | V1.1（现场实测修正，待确认后实施） |
| 日期 | 2026-11-28 |
| 目标 | PDA 入库作业时读取电子秤重量，同时保留手填；重量可留痕、可审计 |
| 涉及端 | PDA 前端 `art-design-pro-main/pda`、后端 `New-erp` |

> **V2.0 说明**：现场确认 PDA 必须独立称重后，PDA 主方案已改为原生桥接，见
> [pda-native-scale-bridge-plan.md](pda-native-scale-bridge-plan.md)。
> 本文保留为 **PC 工位（Web Serial）与本地网关** 的方案，可继续作为复核端/备用端使用。

---

## 0. 结论摘要

1. **现场已实测（2026-11-28，见 1.1）**：这台秤是**经典蓝牙 SPP**（Windows 上映射为 `BthModem` 虚拟串口 COM4/COM5），协议为**安衡 ZCS+R**（`ST,NT,+0.071kg`）。因此 **Web Bluetooth 方案直接排除**——浏览器不支持 SPP，无论 BLE 还是经典蓝牙都读不到。可行路线只剩三条：桌面 `Web Serial` 打开虚拟串口、把 `ScaleTool.exe` 升级成本地网关、PDA 端做原生壳或换 BLE 模块。
2. **三条可行路线**（其余方案已排除）：

   | 路线 | 通道 | 适用 | 新增依赖 |
   |---|---|---|---|
   | ① 桌面 Web Serial | Edge/Chrome 直接打开 COM4/COM5（或 COM3） | 入库在称重台的 PC 上操作 | 无（替代 ScaleTool） |
   | ② ScaleTool 升级为本地网关 | 127.0.0.1 上的 HTTP/SSE/WebSocket | Edge 列不出蓝牙虚拟串口、或多标签/多浏览器共存 | 改造现有 C# 工具 |
   | ③ PDA 原生壳 / 换 BLE 模块 | Android `BluetoothSocket`(SPP) + JSBridge，或换 BLE 透传模块 | PDA 必须在现场独立过秤 | APK 打包或硬件更换 |
   | 兜底 | 手填 + 主管授权 + 留痕 | 全部场景 | 无 |

3. **推荐组合**：PC 端先做 ①（当天可验证），必要时补 ② 作为兜底；PDA 端本期先只读"已称重"（称重固定在工位 PC 完成），确有独立称重需求再上 ③。手填兜底贯穿全部。
4. **业务口径建议**：物料级开关（或"计量单位为 kg/g"自动判定）决定称重值是**覆盖入库数量**还是**仅留痕对比**；默认对按重量入库的物料强制称重，未称重不允许签名入库。
5. **合规**：称重记录独立成表，保留原始报文、秤编号、稳定标志、操作人、设备号、时间、授权人与原因；撤销/覆盖均留痕，符合 GMP 数据可靠性要求。

---

## 1. 现状核实（已看代码）

| 事实 | 位置 |
|---|---|
| PDA 是独立 Vue3 + Vite 浏览器应用，非原生 App | `art-design-pro-main/pda/`、`pda/vite.config.js` |
| 部署方式为 Nginx 静态目录 + `/api` 反向代理，README 已要求 HTTPS | `pda/README.md` |
| 入库作业页 = 扫标签 + 逐行扫码 + 签名确认 | `pda/src/views/StockTaskDetailView.vue` |
| 明细行字段只有 `quantity / unitName / labelCode / scanStatus` | `Common/Dto/Pda/PdaStockLineDto.java` |
| 扫码/手工录入已有"主管授权 + 原因 + 留痕"范式 | `PdaStockScanRequest`、`StockScanRecord`、`manual-scan` 接口 |
| 入库确认会校验"是否全部已扫" | `PdaStockServiceImpl.confirm`（约 696 行） |
| 入库明细分数量/单位/库位，无任何重量字段 | `Data/Entity/StockInDetail.java` |
| 已存在系统配置能力（阈值类参数走 `system_config`） | `SystemConfigService`、`FinishedStockWarningServiceImpl` |
| PDA 设备号已在前端保存并随请求上报 | `pda/src/store.js` 的 `deviceNo` |

**结论**：现在没有任何称重入口与重量字段，需要"前端驱动层 + 后端重量模型 + 入库页集成"三块新建，但可完全复用现有的扫码、授权、幂等（`requestId`）、审计范式。

### 1.1 现场实测证据（2026-11-28）

| 证据 | 结论 |
|---|---|
| `HKLM\HARDWARE\DEVICEMAP\SERIALCOMM` 中存在 `\Device\BthModem10 → COM5`、`\Device\BthModem11 → COM4` | 蓝牙通道是**经典 SPP（RFCOMM）**，Windows 侧生成虚拟串口；**不是 BLE**，Web Bluetooth 无法使用 |
| `ScaleTool.exe`（19KB）为 .NET 4.0 WinForms，依赖 `System.IO.Ports.SerialPort`，字符串中无 HTTP/Socket/WebSocket 相关 API | 只是串口调试工具，**不能直接被网页调用**，但逻辑可复用（协议解析已实现） |
| 工具内控件：`cbbPort/cbbBaud/btnOpen/btnRead/btnTare/btnZero/chkCrlf/chkSim`，波特率 1200~115200 | 需兼容"命令触发读取（R）"与"连续输出"两种模式；去皮 T、清零 Z 可作为可选功能 |
| 工具内正则 `^\s*([A-Za-z]{2})\s*,\s*([A-Za-z]{2})\s*,\s*([+-])?\s*([0-9]+(?:\.[0-9]+)?)\s*([A-Za-z%]*)\s*(?:,.*)?$` | 帧格式为安衡 `ST,NT,+0.071kg`：状态 + 类型 + 符号 + 数值 + 单位 |
| 本机装有 Edge 158，未见 Chrome | Web Serial 可用（Edge 89+ 支持）；但 Web Serial 仅桌面端存在 |
| 只读探测 COM4 无数据、COM5 `Open` 报 semaphore timeout | 当前蓝牙链路未建立（秤未上电/未连）；同时确认**串口是独占资源**，ScaleTool 开着时浏览器打不开 |
| 另发现 `\Device\USBSER000 → COM3` | 秤可能同时具备 USB 串口（待确认是否为同一台秤），若有则桌面 Web Serial 更稳 |

> 依据：安衡 ZCS+R 通讯协议文档（桌面 `安衡串行通讯协议2025_10.doc` / `安衡ZCS+R通讯调试方法.doc`），ASCII 编码、CRLF 结尾、默认 9600 8N1。

---

## 2. 浏览器能力边界（决定方案选型的关键事实）

| 能力 | 平台/条件 | 能否读蓝牙串口秤 |
|---|---|---|
| Web Bluetooth | Android Chrome 56+、桌面 Chrome/Edge；**必须 HTTPS**（安全上下文）、需用户手势 | ✅ BLE 秤（透传模块、Nordic UART、FFE0/FFE1 等） |
| Web Bluetooth | Android **WebView**（多数国产 PDA 自带壳/浏览器） | ❌ 不支持 |
| Web Serial | 仅桌面 Chrome/Edge 89+ | ✅ USB 转串口 / RS232 秤（PC） |
| Web Serial | Android / iOS | ❌ 不支持 |
| 经典蓝牙 SPP | 浏览器一律不支持 | ❌ 必须原生 App 或网关 |
| 经典蓝牙 SPP + Windows 虚拟串口（`BthModem`） | 桌面 Chrome/Edge 的 Web Serial 可尝试打开该 COM 口 | ⚠️ 可行但需现场验证选择器能否列出 |
| USB-HID 键盘模式 | 全平台，无需 API | ✅ 只能读数字，无稳定/单位标识 |

**关键判断**：
- 本秤是 **SPP**，所以 PDA 上"网页直连蓝牙秤"这条路**根本不存在**（Web Bluetooth 只做 BLE）。
- 桌面端最省事：虚拟串口对浏览器而言就是普通 COM 口，Web Serial 直接读，不需要任何中间进程。
- 若 Edge 的串口选择器列不出 `BthModem` 虚拟口（已知偶发），退化为路线 ②——把 `ScaleTool.exe` 变成 `127.0.0.1` 上的本地网关。
- PDA 端要独立称重，只能走原生壳（SPP）或把秤换成 BLE 模块。

---

## 3. 整体架构

### 3.1 形态一（推荐）：桌面 Web Serial 直连

```
┌──────────── PC 工位（Edge 158）────────────┐
│ 入库页 StockTaskDetailView                 │
│   └─ WeighSheet.vue                        │
│        └─ ScaleManager                     │
│             ├─ transport-serial.js ────────┼── Web Serial ── COM4/COM5（SPP 虚拟口）
│             └─ parser.js（安衡 ZCS+R）      │                └─ 或 COM3（USB 串口）
└──────────────────────┬─────────────────────┘
                       │ POST /api/pda/stock/.../weigh
┌──────────────────────▼─────────────────────┐
│ PdaStockController → StockWeighService     │
│  · 校验容差/稳定/单位/授权/幂等/重复称重    │
│  · 落库 stock_weigh_record + 明细冗余       │
│  · 确认入库：按口径写 quantity / 校验未称重 │
└────────────────────────────────────────────┘
```

### 3.2 形态二（兜底）：ScaleTool 升级为本地网关

```
秤 ──SPP──> COM4/COM5 ──> ScaleTool.exe（改造）
                              ├─ 串口线程：解析安衡帧，维护最新读数（含稳定/单位/时间戳）
                              ├─ HttpListener：GET http://127.0.0.1:18080/weight → JSON
                              ├─ SSE/WS：/stream 推送，避免轮询
                              └─ 预热：/health 返回 connected/port/baud/lastFrame
                                        ▲
                                  浏览器 fetch / EventSource
```

要点与坑：
1. **串口独占**：网关运行时，浏览器不能再开同一串口；两者只能二选一，UI 要提示"ScaleTool 正在占用 COM4"。
2. **跨域**：需 `Access-Control-Allow-Origin`，并响应 Chrome PNA 预检（`Access-Control-Allow-Private-Network: true`）。
3. **混合内容**：HTTPS 页面访问 `http://127.0.0.1` 一般被放行（localhost 视为可信源），但访问 `http://192.168.x.x` 会被拦截——所以"网关"只适合本机浏览器；PDA 跨设备访问必须走后端反代（`/api/scale/relay`）或 wss。
4. **失败可见**：秤没连上时返回 `connected=false`，页面显示"秤未连接"，绝不能显示 0kg 让人误以为已过秤。
5. **开机自启**：网关需注册为开机启动（任务计划/服务），否则电脑重启后称重静默失效。

### 3.3 代码分层（与形态无关）

```
┌──────────────── StockTaskDetailView（入库页，PC/PDA 共用）──────────────┐
│   └─ WeighSheet.vue（大字重量 / 稳定灯 / 去皮 / 取值 / 手填切换）        │
│        └─ ScaleManager（单例：状态机、重连、订阅、事件总线）              │
│             ├─ transport-serial.js   （Web Serial，桌面，主）            │
│             ├─ transport-gateway.js  （本地网关 HTTP/SSE）               │
│             ├─ transport-bridge.js   （原生壳 JSBridge，PDA 二期）       │
│             ├─ transport-bluetooth.js（Web Bluetooth，换 BLE 秤时启用）  │
│             └─ transport-manual.js   （手填兜底）                        │
│        └─ parser.js（安衡 ZCS+R / 托利多 / 耀华 / 自定义正则 / 稳定判定）│
└─────────────────────────────────────────────────────────────────────────┘
```

设计原则：
- **传输与业务解耦**：业务页面只认 `ScaleManager.getState()/on('weight')`，换通道不改页面；
- **协议可配置**：秤型号多、协议杂，模板放后端 `system_config`，前端可临时选；
- **断开不影响作业**：蓝牙断开自动提示并可一键重连，期间可切手填；
- **服务端说了算**：重量、稳定标志、容差结果以服务端校验为准，前端不做最终裁决。

---

## 4. 前端改造设计

### 4.1 目录与文件

```
pda/src/scale/
├── scale-manager.js      # 连接状态机、通道切换、断线重连、事件分发
├── transport-serial.js   # Web Serial 通道（桌面，主用）
├── transport-gateway.js  # 本地网关通道（HTTP 轮询 / SSE）
├── transport-bridge.js   # 原生壳 JSBridge 通道（PDA 二期）
├── transport-bluetooth.js# Web Bluetooth 通道（换 BLE 秤时启用）
├── transport-manual.js   # 手填兜底
├── parser.js             # 帧解析、单位换算、稳定判定
└── profiles.js           # 协议模板（安衡 ZCS+R 为默认）
pda/src/components/
├── ScalePanel.vue        # 秤状态条：通道类型、端口/设备名、连接状态、重连
└── WeighSheet.vue        # 称重弹层：实时读数、稳定灯、取值、手填切换
```

### 4.2 连接状态机（按通道）

`idle → requesting（用户选择端口/设备）→ connecting → streaming → disconnected → error`

- **Web Serial**：`navigator.serial.requestPort()` 选中 COM 口 → `port.open({baudRate:9600, dataBits:8, stopBits:1, parity:'none', flowControl:'none'})` → `port.readable.getReader()` 循环读字节；可选写入 `R\r\n` 触发一次读数（兼容命令模式）；
- **网关**：`EventSource('/stream')` 或 200ms 轮询 `/weight`，用 `connected + ts` 判断数据是否新鲜（>2s 未更新视为断线）；
- **重连**：Web Serial 断线（秤关机/超出范围）触发 `navigator.serial` `disconnect` 事件；前端提示"秤已断开"并提供"重新连接"（需再次点选，浏览器安全要求）；
- **记住上次**：`navigator.serial.getPorts()` 可取已授权端口，实现"一键连接上次的秤"；
- **独占**：同一端口被 ScaleTool 占用时 `open()` 抛错，提示"请关闭 ScaleTool 或断开该串口"。

### 4.3 协议解析

```js
// 预设（可后端下发、可自定义正则）
const PRESETS = [
  { name: '安衡 ZCS+R（本现场）', re: /^\s*([A-Za-z]{2})\s*,\s*([A-Za-z]{2})\s*,\s*([+-])?\s*(\d+(?:\.\d+)?)\s*([A-Za-z%]*)\s*(?:,.*)?$/ },
  { name: '托利多连续输出', re: /(ST|US)\s*,\s*(GS|NT)\s*,\s*([+-]?\s*\d+(?:\.\d+)?)\s*(kg|g|t)/i, stable: 1 },
  { name: '耀华 XK3190',    re: /(?:=|ST|US)\s*([+-]?\d+(?:\.\d+)?)\s*(kg|g)/i },
  { name: '通用数字+单位',   re: /([+-]?\d+(?:\.\d+)?)\s*(kg|g|t)/i },
  { name: '纯数字',          re: /^\s*([+-]?\d+(?:\.\d+)?)\s*$/ }
]
// 安衡帧语义：第1段=稳定标志（ST 稳定 / US 不稳定 / OL 超载），
//            第2段=数据类型（NT 净重 / GS 毛重），第3段=符号，第4段=数值，第5段=单位
```

解析要点：
1. **粘包/拆包**：按 `\r\n` 切帧（工具里有 CRLF 开关，说明部分秤不带结束符），无结束符时按帧最大长度或超时切分；
2. **编码**：本秤为 ASCII，个别国产品牌 GBK（可配置）；
3. **稳定判定**：优先用 `ST/US` 标志；`OL` 超载、`US` 不稳时禁止取值；无标志时用"连续 ≥3 帧同值（按分度值取整）且在 1.2s 内"兜底；
4. **命令模式兼容**：若 5s 内无主动数据，自动尝试发送 `R\r\n` 轮询（工具已有 `btnRead`，说明该秤可能支持请求应答）；去皮 `T`、清零 `Z` 仅作为可选按钮，默认不开放给操作工；
5. **单位换算**：g/kg/t 统一换算到明细计量单位，保留 3~4 位小数；
5. **量程/分度值**：配置项，用于校验"读数跳变过大""超出量程"。

### 4.4 称重弹层交互（WeighSheet.vue）

```
┌────────────────────────────┐
│ 称重 · 维生素C 批号 20261101│
│                            │
│      25.012 kg   ● 稳定    │
│      应称 25.000 kg        │
│      差异 +0.012 kg        │
│      容差 ±0.050 kg  ✅    │
│                            │
│  [去皮] [清零] [重新取值]  │
│  ─────────────────────     │
│  [ 使用该重量 ]            │
│  连接秤：电子秤 E-01  ▾    │
│  ⚠ 无法连接？切换手填      │
└────────────────────────────┘
```

- **默认不自动提交**：稳定后由人点"使用该重量"（防误读，符合 GMP）；可选配置"稳定 1s 自动填入"；
- **手填切换**：同一弹层切到输入框，必须填"手填原因"，并按现有范式要求主管授权（姓名或账号+密码，建议复用签名密码）；
- **超差处理**：超出容差时红字告警，提交需主管授权并记录原因；不允许静默通过；
- **称重顺序**：入库明细逐行称（每行一张标签对应一次称重），支持"重新称重"覆盖旧值（旧记录保留为历史）。

### 4.5 入库页集成（StockTaskDetailView.vue）

- 明细行增加一行展示：`应称 25.000 kg · 实称 25.012 kg · 【已称重】`，未称重显示"待称重"；
- 行内"称重"按钮打开 WeighSheet；
- 顶部进度：`已扫 8/10 · 已称 6/8`；
- 签名入库前置校验由后端返回（未称重行清单），前端提示跳转；
- 断网/无秤时：仍可手填，但按钮文案明确"手填需授权"。

---

## 5. 后端改造设计

### 5.1 数据模型

**新表 `stock_weigh_record`（称重记录，留痕不可改）**

| 字段 | 类型 | 说明 |
|---|---|---|
| id | bigint PK | |
| biz_type / biz_id / detail_id | varchar/bigint | INBOUND/OUTBOUND/RETURN + 单据 + 明细 |
| label_code | varchar(64) | 入库标签码 |
| gross_weight / tare_weight / net_weight | decimal(18,4) | 毛重/皮重/净重（净重必填） |
| unit | varchar(8) | 计量单位 |
| expected_weight / deviation | decimal(18,4) | 应称重 / 偏差 |
| stable | tinyint | 是否稳定读数 |
| source | varchar(8) | SCALE / MANUAL |
| scale_no | varchar(64) | 秤编号 |
| raw_frame | varchar(255) | 原始报文（审计关键） |
| operator_id / operator_name / device_no | | 操作人、PDA 设备 |
| authorizer / reason | varchar | 手填或超差授权 |
| weigh_time | datetime | 称重时间 |
| request_id | varchar(64) UK | 幂等 |
| is_deleted / version / 审计四字段 | | 沿用项目规范 |

**`stock_in_detail` 增列**（冗余最新一次称重，便于列表/打印）

```sql
ALTER TABLE stock_in_detail
  ADD COLUMN actual_weight decimal(18,4) NULL COMMENT '实际净重',
  ADD COLUMN weight_unit  varchar(8)    NULL COMMENT '重量单位',
  ADD COLUMN weight_source varchar(8)   NULL COMMENT 'SCALE/MANUAL',
  ADD COLUMN scale_no     varchar(64)   NULL COMMENT '称重设备编号',
  ADD COLUMN weigh_time   datetime      NULL COMMENT '称重时间';
```

### 5.2 接口

| 方法 | 路径 | 说明 |
|---|---|---|
| POST | `/api/pda/stock/tasks/{type}/{id}/lines/{lineId}/weigh` | 提交称重（幂等 `requestId`） |
| POST | `/api/pda/stock/tasks/{type}/{id}/lines/{lineId}/weigh/cancel` | 撤销称重（需主管授权，留痕） |
| GET | `/api/pda/stock/scale/config` | 下发协议模板、容差、单位、是否强制称重 |
| GET | `/api/pda/stock/tasks/{type}/{id}` | 详情 DTO 增加重量字段与"待称重行清单" |

`PdaStockLineDto` 增加：`actualWeight / weightUnit / weightSource / scaleNo / weighTime / weighRequired / deviation`。

`PdaStockServiceImpl.confirm` 增加校验：按重量管控的物料若未称重 → 抛 `IllegalArgumentException("还有 N 行未称重")`，与现有"还有 N 行未扫码"完全同构。

### 5.3 业务口径（需确认，见第 10 节）

| 口径 | 行为 | 适用 |
|---|---|---|
| ① 称重即数量（推荐默认） | `quantity = net_weight`，确认入库时按实称写库存 | 物料以 kg/g 计量、按重量收货 |
| ② 仅留痕 | 数量仍用单据值，称重只做差异提示与审计 | 件数计量、称重仅复核 |
| ③ 物料级开关 | `material` 或 `system_config` 配置 `weigh_required`，逐物料决定 | 混合场景（最灵活） |

建议实现 ③，默认规则：计量单位为 kg/g/t 的物料自动 `weigh_required = true`。

### 5.4 校验规则（服务端）

- 稳定：`stable = 0` 且来源为 SCALE → 拒绝（除非主管授权）；
- 容差：`|net - expected| <= max(绝对值容差, expected × 百分比)`，超差需授权与原因；
- 单位：必须能换算到明细单位，否则拒绝；
- 重复：同一明细已有生效记录时，新记录覆盖并保留历史，`detail.actual_weight` 指向最新；
- 时间：`weigh_time` 以服务端时间为准，前端时间仅作参考字段；
- 权限：只有 PDA 仓储角色可称重；手填/超差授权沿用现有签名密码校验方式。

---

## 6. GMP / 数据可靠性

| 要求 | 落地 |
|---|---|
| 数据可追溯 | 独立称重记录表 + 原始报文 + 秤编号 + 设备号 + 操作人 |
| 不可篡改 | 记录只增不改不删（撤销用状态/新记录），走 `@OperationLog` 与字段级变更审计 |
| 授权可追溯 | 手填/超差必须填授权人与原因，记录进 `stock_weigh_record` |
| 时间可信 | 服务端时间落库 |
| 量值溯源 | 二期：称重前校验秤的校准有效期（复用 `instrument_management`/设备台账），过期禁止或需授权 |
| 防误读 | 稳定判定 + 人工点"使用该重量"+ 容差提示 |

---

## 7. 实施步骤与工期（估算）

| 阶段 | 内容 | 工期 |
|---|---|---|
| 0 | **桌面连通性验证（最高优先级）**：关闭 ScaleTool，用 `docs/prototype/scale-web-serial-test.html` 在 Edge 里尝试连接 COM4/COM5，放砝码看是否出数 | 0.2 天（10 分钟能出结论） |
| 1 | 后端：建表、实体、DTO、`StockWeighService`、4 个接口、确认校验 | 2.5 天 |
| 2 | 前端：`scale/` 驱动层（serial 为主，gateway 预留）+ 安衡解析器 + `ScalePanel/WeighSheet` | 2.5 天 |
| 3 | 前端：入库页集成、进度、手填授权、超差交互 | 1.5 天 |
| 4 | 桌面真机联调：断线重连、秤被占用、手填降级演练 | 1 天 |
| 5 | 可选：`ScaleTool.exe` 网关化（C# `HttpListener` + SSE，约 150 行） | 1 天 |
| 6 | 可选：PDA 端原生壳（SPP + JSBridge）或换 BLE 模块 | 3~5 天 |

合计 **约 7.7 个工作日**（阶段 0~4），可选阶段另计。阶段 0 若失败（Edge 列不出蓝牙虚拟串口），则阶段 2 改走网关，工期 +1 天。

---

## 8. 风险与应对

| 风险 | 影响 | 应对 |
|---|---|---|
| Edge 的串口选择器列不出蓝牙虚拟串口 | 形态一不可用 | 改用形态二（ScaleTool 网关化，本机 HTTP），已预留通道 |
| ScaleTool 占着串口 | 网页 `open()` 报错 | UI 明确提示"请关闭 ScaleTool / 断开串口"，两者互斥写进操作说明 |
| 蓝牙链路不稳、秤自动休眠 | 称重中断 | 状态条实时显示"秤已断开"；3s 无帧自动提示；手填兜底不阻塞扫码 |
| 秤只有命令模式（不发 R 不出数） | 页面收不到数据 | 连接后 3s 无数据自动发 `R\r\n` 轮询，并提供手动"发送 R"按钮 |
| 秤协议变体（GS/毛重、单位 g、负号空格） | 解析失败 | 模板化 + 自定义正则 + 原始帧日志可见，现场可即时调 |
| 本地网关端口被其他网页访问 | 数据泄露/误写 | 网关只监听 `127.0.0.1`，每次启动生成随机 token，前端请求头校验 |
| PDA 无法直连（已确认 SPP） | PDA 端不能独立称重 | 形态一（PC 称重、PDA 只读）或形态三（原生壳/换 BLE） |
| 混合内容（HTTPS 页面访问 `http://127.0.0.1`） | 网关请求被拦 | localhost 视为可信源，一般放行；跨设备访问 `http://192.168.x.x` 会被拦，需后端反代 |
| 前端代码不在当前工作区 | 实施无法直接改 | 需授权 `C:\Work\Java\art-design-pro-main`（或把 `pda/` 纳入本工作区） |

---

## 9. 现场验证清单（阶段 0，10 分钟）

1. **关闭 `ScaleTool.exe`**（串口独占），确认任务管理器里没有它；
2. 用 Edge 打开 `docs/prototype/scale-web-serial-test.html`（本地直接打开，或 `python -m http.server 8080` 后访问 `http://localhost:8080/...`）；
3. 点「连接电子秤」，看弹窗里是否出现 **COM4 / COM5**（蓝牙 SPP 虚拟口）或 **COM3**（USB 串口）；
4. 选 9600 8N1，秤上放砝码，观察大字读数与 `ST,NT,+x.xxxkg` 原始帧；
5. 若 3 秒没数据，页面会自动发 `R` 询问；仍无数据则让秤重新配对/上电；
6. 记录：量程、分度值、是否命令模式、去皮/清零是否需要、`GS` 是否会出现。

**判定**：
- 能列出并读通 → 走形态一（桌面 Web Serial），当天就能出可用的称重页面；
- 列不出蓝牙虚拟口 → 走形态二（ScaleTool 网关化）；
- 若要求 PDA 独立称重 → 走形态三（原生壳或换 BLE），需另立工期。

---

## 10. 待确认事项

| # | 问题 | 影响 |
|---|---|---|
| 1 | **入库称重是在 PC 工位完成，还是必须由 PDA 独立完成？** | 决定形态一（1 周）还是形态三（2~3 周） |
| 2 | 是否允许把 `ScaleTool.exe` 升级成本地网关（我可以直接改 C# 代码）？ | 形态二的可行性 |
| 3 | 秤除了蓝牙，是否还有 USB / RS232 口？（COM3 是 `USBSER000`，疑似另一台设备） | 有线连接比 SPP 稳定得多 |
| 4 | 称重值是否作为入库数量（①称重即数量 / ②仅留痕 / ③物料级开关）？ | 影响库存与单据口径 |
| 5 | 范围：只做入库，还是出库/退库/生产称量工序一起？ | 影响接口与表设计的通用性 |
| 6 | 手填授权：沿用"主管姓名 + 原因"，还是要求主管账号密码签名？ | 影响交互与后端校验 |
| 7 | 是否允许修改 `C:\Work\Java\art-design-pro-main\pda`（当前工作区之外）？ | 决定实施能否直接落码 |
| 8 | 是否需要"称重前校验秤的校准有效期"（GMP 二期）？ | 影响是否接设备台账 |

**建议先做阶段 0（第 9 节）**：这一步能把问题 1、3 之外的通道不确定性一次性消除，再定工期最稳妥。

---

## 11. 附：核心代码骨架（供评审）

> 完整可运行版本见 `docs/prototype/scale-web-serial-test.html`（已实现连接、安衡解析、稳定判定、手填）。

```js
// transport-serial.js —— Web Serial 读取安衡秤
export async function openScale({ baudRate = 9600, onFrame, onError }) {
  const port = await navigator.serial.requestPort()   // 必须由用户手势触发
  await port.open({ baudRate, dataBits: 8, stopBits: 1, parity: 'none', flowControl: 'none' })
  const decoder = new TextDecoder('ascii')
  let buf = ''
  ;(async () => {
    const reader = port.readable.getReader()
    try {
      for (;;) {
        const { value, done } = await reader.read()
        if (done) break
        buf += decoder.decode(value, { stream: true })
        let i
        while ((i = buf.indexOf('\n')) >= 0) {
          const line = buf.slice(0, i).replace(/\r/g, '').trim()
          buf = buf.slice(i + 1)
          if (line) onFrame(line)     // 交给 parser.js
        }
      }
    } catch (e) { onError?.(e) } finally { reader.releaseLock() }
  })()
  return port
}
```

```csharp
// 形态二：把 ScaleTool 升级为本地网关（最小改动，约 150 行）
// 1) 保留现有 SerialPort 读取线程，把最新读数写入 volatile 字段
// 2) 起一个 HttpListener 监听 127.0.0.1:18080
//    GET /weight  -> {"connected":true,"weight":25.012,"unit":"kg","stable":true,"ts":1700000000000}
//    GET /stream  -> text/event-stream（SSE，推送同一 JSON）
//    GET /health  -> {"port":"COM4","baud":9600,"lastFrame":"ST,NT,+25.012kg"}
// 3) 响应头加：
//    Access-Control-Allow-Origin: *
//    Access-Control-Allow-Private-Network: true
//    Cache-Control: no-store
// 4) 启动时生成随机 token，前端带 X-Scale-Token 校验，防止任意网页读取
```

```js
// parser.js 稳定判定（无协议标志时的兜底）
export function createStabilizer({ decimals = 3, frames = 3, windowMs = 1200 }) {
  const buf = []
  return (value, ts) => {
    const rounded = Number(value.toFixed(decimals))
    while (buf.length && ts - buf[0].ts > windowMs) buf.shift()
    buf.push({ v: rounded, ts })
    return { stable: buf.length >= frames && buf.every((x) => x.v === rounded), value: rounded }
  }
}
```

```java
// 后端提交称重（签名示意）
@PostMapping("/tasks/{type}/{id}/lines/{lineId}/weigh")
public ApiResponse<PdaStockLineDto> weigh(@PathVariable String type,
                                          @PathVariable Long id,
                                          @PathVariable Long lineId,
                                          @RequestBody PdaWeighRequest request) {
    return success(pdaStockService.submitWeigh(type, id, lineId, request));
}
```
