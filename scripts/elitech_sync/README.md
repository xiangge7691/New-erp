# 精创云温湿度同步脚本

从精创云平台（`new.e-elitech.cn`）读取温湿度检测仪的采集数据，写入 ERP 的
`temperature_humidity_record` 表，默认目标房间为「恒天2004办公室」（房间编码 `HT2004`）。

提供两种使用方式，取数、解析、写库逻辑完全共用：

| 方式 | 入口 | 适用场景 |
|---|---|---|
| **网页控制台**（推荐） | `run_console.bat` / `python th_console.py` | 更新令牌、人工挑选日期、逐条勾选后导入 |
| 命令行脚本 | `sync_room_th.py` | Windows 计划任务每天自动同步 |

## 文件说明

| 文件 | 说明 |
|---|---|
| `th_console.py` | 网页控制台服务（只监听 127.0.0.1），提供页面与导入接口 |
| `th_console_page.html` | 控制台页面（内嵌样式与脚本，不依赖外网 CDN） |
| `run_console.bat` | 双击启动网页控制台并自动打开浏览器 |
| `elitech_client.py` | 公共模块：令牌、平台接口、探头解析、按天汇总、写库、缓存 |
| `sync_room_th.py` | 命令行同步脚本，支持 `--serve` 直接启动控制台 |
| `run_daily.bat` | 计划任务调用的批处理，默认同步昨天的数据并追加日志 |
| `token.txt` | 平台访问令牌（**不要提交到仓库**，已在 `.gitignore` 中排除） |
| `cache/` | 按月缓存的平台采集点（自动生成，已忽略提交） |
| `sync.log` | 运行日志，由批处理自动生成 |

## 平台接口说明

- 登录后的令牌存在浏览器 localStorage 的 `Access-Token`，请求头为 `Authorization: bearer <token>`，有效期 7 天。
- 设备列表：`POST /api/device/Device/get/deviceList`
- 历史数据：`POST /api/data/attribute/device/chartData?deviceId=&deviceTypeId=&startTime=&endTime=&showAllProbe=0`
  - 时间参数是秒级时间戳，按东八区解释。
  - 返回按 5 分钟一条，每条包含多个探头：探头1 光照（Lux）、探头2 温度（℃）、探头3 湿度（%RH）。
- 当前设备：`deviceId=1708729`、`deviceTypeId=37159`（温湿度检测仪 GSP-8G-C，GUID `90265662327170175293`）。

## 网页控制台

### 启动

```bash
# 方式一：双击 run_console.bat
# 方式二：
python th_console.py                 # 自动打开 http://127.0.0.1:8765/
python th_console.py --port 8800     # 指定端口（被占用时自动顺延）
python th_console.py --no-browser    # 只启动服务
python sync_room_th.py --serve       # 从主脚本进入同一个页面
```

页面只监听 `127.0.0.1`，不需要额外账号，也不会把令牌暴露给其它机器。

### 页面流程

1. **更新令牌**：顶部卡片显示令牌到期时间与剩余天数。把新的 Access-Token 粘贴到输入框，
   点「验证并保存」——脚本会先调用平台设备接口确认令牌可用，通过后才原子写入 `token.txt`。
   令牌脱敏显示为 `前8位...后4位`；接口返回 401 时页面会弹出红色提示并自动聚焦输入框。
2. **扫描月份**：选择月份 → 「扫描本月数据」。页面按天列出：采样条数、采集时段、
   温度/湿度区间与均值，以及 ERP 导入状态（未导入 / 已导入·汇总 / 部分导入 / 已导入·逐条）。
   - 数据来自 `cache/` 的按月缓存，默认 10 分钟内复用；勾选「强制刷新」可重新拉取。
   - 整月拉取按 3 天分段并发请求，11 月这类整月约 10~15 秒；命中缓存时不到 0.1 秒。
3. **选择天数**：表格勾选（或点整行），底部显示「已选 N 天」。
4. **选择导入形态**（底部右侧切换）：
   - **按天汇总（每天 1 条）**：温度/湿度取日均值，极值、样本数、采集时段写进备注；
   - **逐条导入（每个采集点 1 条）**：每个 5 分钟采集点一行，`record_date` 相同、采集时间写进备注。
5. **预览并导入**：弹窗左侧是所选日期的列表，右侧是当天明细，支持分页（100 行/页）、
   按时间筛选（如输入 `09:`）、`全选本天 / 清空本天 / 仅选未导入`。
   每行标注「新增 / 已存在·将更新」；温湿度缺值的采集点置灰且不可勾选。
   - 「仅试算」只统计不写库；
   - 「确认导入」二次确认后写库，完成后弹窗显示新增/更新条数，天列表状态自动刷新。
6. 若某天已存在另一种形态的记录（例如已有汇总记录又要逐条导入），弹窗顶部会给出提示，
   两种形态互不覆盖，需要时在 ERP 里自行删除多余的那种。

### 幂等与查重规则

| 形态 | 查重条件 |
|---|---|
| 按天汇总 | 房间 + 日期 + 记录人 + 备注是汇总格式（`精创云自动采集：采样 N 条` 开头） |
| 逐条导入 | 房间 + 日期 + 记录人 + 备注完全一致（备注里带采集时间） |

因此重复导入只会更新，不会产生重复行；汇总导入也不会覆盖已有的逐条记录。

## 命令行同步

```bash
# 预览昨天的数据，不写库（默认行为）
python sync_room_th.py

# 预览指定日期
python sync_room_th.py --date 2026-11-23

# 写入昨天数据
python sync_room_th.py --commit

# 写入今天已经产生的数据（补数用）
python sync_room_th.py --date today --commit

# 按原始采集点逐条写入（一天多行，record_date 相同）
python sync_room_th.py --date 2026-11-23 --mode raw --commit

# 列出账号下的设备，核对 deviceId / deviceTypeId
python sync_room_th.py --list-devices

# 保存平台原始数据，便于排查字段问题
python sync_room_th.py --date 2026-11-23 --dump raw.json
```

## 配置项（环境变量）

不设置时使用括号内的默认值。

| 变量 | 说明 |
|---|---|
| `ELITECH_TOKEN` / `ELITECH_TOKEN_FILE` | 访问令牌，或令牌文件路径（`./token.txt`） |
| `ELITECH_BASE` | 平台地址（`https://new.e-elitech.cn`） |
| `ELITECH_DEVICE_ID` | 设备 ID（`1708729`） |
| `ELITECH_DEVICE_TYPE_ID` | 设备类型 ID（`37159`） |
| `ELITECH_DEVICE_NAME` / `ELITECH_DEVICE_MODEL` / `ELITECH_DEVICE_GUID` | 写入备注的设备信息 |
| `ERP_ROOM_CODE` | 目标房间编码（`HT2004`） |
| `ERP_RECORDER` | 记录人字段（`精创云自动采集`），也用于查重 |
| `ERP_DB_HOST` / `ERP_DB_PORT` / `ERP_DB_USER` / `ERP_DB_PASSWORD` / `ERP_DB_NAME` | 数据库连接（默认本地库 `127.0.0.1/erp_db`，即 JDBC 配置里的 localhost） |
| `ELITECH_CACHE_DIR` / `ELITECH_CACHE_TTL` | 缓存目录（`./cache`）/ 缓存有效期秒数（`600`） |
| `ELITECH_MOCK` | 设为 `1` 时使用本地生成的模拟数据，不请求平台、不需要令牌，便于演示页面 |

## 计划任务

`run_daily.bat` 默认同步「昨天」的完整数据。注册 Windows 计划任务：

1. 打开「任务计划程序」→ 创建任务
2. 触发器：每天 07:10（可在触发器里调整）
3. 操作：启动程序，程序填 `run_daily.bat` 的完整路径
4. 勾选「不管用户是否登录都要运行」时，注意 `token.txt` 和 Python 的路径要使用绝对路径

也可以手动执行：

```bash
run_daily.bat
```

日志追加在 `sync.log`。

## 常见问题

- **401 / 令牌失效**：打开网页控制台，粘贴新的 Access-Token 点「验证并保存」；也可直接覆盖 `token.txt`。
- **令牌 7 天就过期**：页面顶部会提前 2 天提示，建议固定每周一更新一次。
- **当天没有数据**：设备离线或当天尚未产生记录，脚本会正常退出，不写库。
- **扫描结果不是最新**：本地缓存默认 10 分钟，勾选「强制刷新」重新拉取；或调小 `ELITECH_CACHE_TTL`。
- **端口被占用**：控制台会自动从 8765 向后顺延，实际地址以启动时打印的为准。
- **提示未找到房间编码**：确认 `room_info` 中存在 `room_code = HT2004` 且未删除。
- **切换到其它库**：默认写本地库（`127.0.0.1/erp_db`）。需要写测试库或生产库时，用环境变量
  `ERP_DB_HOST` / `ERP_DB_USER` / `ERP_DB_PASSWORD` / `ERP_DB_NAME` 覆盖，例如
  `set ERP_DB_HOST=192.168.5.100` 后再启动页面。
- **页面顶部显示「数据库未连接」**：确认本机 MySQL 已启动，且 `erp_db` 库里已有 `room_info`、
  `temperature_humidity_record` 表；此时页面仍可预览，但不能导入。
- **页面打不开但服务已启动**：确认访问的是 `127.0.0.1` 而不是 `0.0.0.0`，且没有被本机代理拦截。
