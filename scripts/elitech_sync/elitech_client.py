#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
精创云温湿度采集 —— 公共能力模块

本模块把「读令牌、调平台接口、解析探头数据、按天汇总、写 ERP 库、本地缓存」
等纯逻辑集中起来，供以下两个入口复用：

    1. sync_room_th.py  命令行脚本（可由 Windows 计划任务定时调用）
    2. th_console.py    本地网页控制台（页面化弹窗，人工挑选后导入）

设计约定：
    - 平台数据按 5 分钟一条上报，一天最多 288 条；
    - 一条「采集点」需要温度、湿度同时存在才算有效，光照探头（Lux）忽略；
    - 写库按 房间 + 日期 + 记录人（逐条模式再加备注时间）幂等更新；
    - 所有异常统一抛 ElitechError，由入口决定是打印退出还是转成 HTTP 错误。

依赖：
    Python 3.9+，pymysql（仅数据库相关函数需要）
"""

import base64
import json
import os
import re
import time
import urllib.error
import urllib.parse
import urllib.request
from concurrent.futures import ThreadPoolExecutor
from datetime import date, datetime, timedelta, timezone

# ===================================
# 配置读取
# ===================================
# 所有配置均可用环境变量覆盖，未设置时使用下面的默认值。

# region 路径与常量

SCRIPT_DIR = os.path.dirname(os.path.abspath(__file__))

# 东八区时区对象，平台返回的时间字符串本身也是东八区
TZ_CN = timezone(timedelta(hours=8))

# 温度、湿度探头的识别规则：优先按单位判断，单位缺失时回退到参数编码
TEMP_UNITS = {"℃", "°C", "C"}
HUMI_UNITS = {"%RH", "%", "RH"}
TEMP_PARAM_CODES = {"0110"}
HUMI_PARAM_CODES = {"0120"}

# 平台按 5 分钟上报，一天理论上的最大采集点数
POINTS_PER_DAY = 288

# endregion

# region 平台与设备配置

ELITECH_BASE = os.environ.get("ELITECH_BASE", "https://new.e-elitech.cn").rstrip("/")
ELITECH_TOKEN_FILE = os.environ.get("ELITECH_TOKEN_FILE", os.path.join(SCRIPT_DIR, "token.txt"))
ELITECH_DEVICE_ID = int(os.environ.get("ELITECH_DEVICE_ID", "1708729"))
ELITECH_DEVICE_TYPE_ID = int(os.environ.get("ELITECH_DEVICE_TYPE_ID", "37159"))
ELITECH_DEVICE_NAME = os.environ.get("ELITECH_DEVICE_NAME", "温湿度检测仪")
ELITECH_DEVICE_GUID = os.environ.get("ELITECH_DEVICE_GUID", "90265662327170175293")
ELITECH_DEVICE_MODEL = os.environ.get("ELITECH_DEVICE_MODEL", "GSP-8G-C")

# endregion

# region ERP 侧配置

# 目标房间编码（固定为恒天2004办公室）
ROOM_CODE = os.environ.get("ERP_ROOM_CODE", "HT2004")

# 记录人字段，同时作为写库查重条件之一
RECORDER = os.environ.get("ERP_RECORDER", "精创云自动采集")

DB_HOST = os.environ.get("ERP_DB_HOST", "127.0.0.1")
DB_PORT = int(os.environ.get("ERP_DB_PORT", "3306"))
DB_USER = os.environ.get("ERP_DB_USER", "root")
DB_PASSWORD = os.environ.get("ERP_DB_PASSWORD", "89749050")
DB_NAME = os.environ.get("ERP_DB_NAME", "erp_db")

# endregion

# region 缓存与模拟配置

# 本地缓存目录：保存按月拉取的平台采集点，减少重复请求
CACHE_DIR = os.environ.get("ELITECH_CACHE_DIR", os.path.join(SCRIPT_DIR, "cache"))

# 缓存有效期（秒），默认 10 分钟
CACHE_TTL = int(os.environ.get("ELITECH_CACHE_TTL", "600"))

# 模拟模式：无需有效令牌即可生成规律数据，用于演示页面或本地联调
MOCK_MODE = os.environ.get("ELITECH_MOCK", "0").strip().lower() in ("1", "true", "yes", "on")

# 模拟模式下可提供数据的最大回溯天数
MOCK_DAYS = int(os.environ.get("ELITECH_MOCK_DAYS", "45"))

# 进程内月份缓存：{(模式, "YYYY-MM"): (采集点, 缓存时间, 来源)}
_MONTH_MEMO = {}

# endregion

# ===================================
# 异常定义
# ===================================


class ElitechError(Exception):
    """
    统一的业务异常

    携带三个属性，便于 HTTP 层映射：
        message      中文错误说明
        status       建议的 HTTP 状态码
        unauthorized 是否为令牌失效（页面收到后弹出令牌更新提示）
    """

    def __init__(self, message, status=500, unauthorized=False):
        super().__init__(message)
        self.message = message
        self.status = status
        self.unauthorized = unauthorized


# ===================================
# 令牌处理
# ===================================


def mask_token(token):
    """把令牌脱敏成「前 8 位...后 4 位」，用于页面展示。"""
    if not token:
        return ""
    if len(token) <= 16:
        return token[:4] + "..." + token[-2:]
    return token[:8] + "..." + token[-4:]


def load_token():
    """读取访问令牌：优先环境变量 ELITECH_TOKEN，其次读取 token.txt。"""
    token = os.environ.get("ELITECH_TOKEN", "").strip()
    if token:
        return token
    if os.path.exists(ELITECH_TOKEN_FILE):
        with open(ELITECH_TOKEN_FILE, "r", encoding="utf-8") as f:
            token = f.read().strip()
        if token:
            return token
    raise ElitechError(
        "缺少访问令牌：请在页面粘贴令牌，或把令牌写入 %s" % ELITECH_TOKEN_FILE,
        status=401,
        unauthorized=True,
    )


def save_token(token):
    """
    把令牌写入 token.txt（原子替换，避免写入过程中断留下半截文件）。

    只做最基本的格式校验，真正的有效性由调用方请求平台确认。
    """
    token = (token or "").strip()
    if not token:
        raise ElitechError("令牌不能为空", status=400)
    if any(ch.isspace() for ch in token):
        raise ElitechError("令牌中不能包含空格或换行，请只粘贴令牌本身", status=400)
    if len(token) < 20:
        raise ElitechError("令牌长度异常（少于 20 个字符），请确认复制完整", status=400)

    directory = os.path.dirname(ELITECH_TOKEN_FILE) or "."
    os.makedirs(directory, exist_ok=True)
    tmp_path = ELITECH_TOKEN_FILE + ".tmp"
    with open(tmp_path, "w", encoding="utf-8", newline="\n") as f:
        f.write(token)
    os.replace(tmp_path, ELITECH_TOKEN_FILE)
    return token


def token_expire_at(token):
    """
    解析 JWT 的 exp，返回东八区的到期时间；解析失败返回 None。

    只做 payload 解码，不校验签名（签名校验由平台完成）。
    """
    try:
        payload = token.split(".")[1]
        payload += "=" * (-len(payload) % 4)
        data = json.loads(base64.urlsafe_b64decode(payload))
        return datetime.fromtimestamp(data["exp"], TZ_CN)
    except Exception:
        return None


def token_status():
    """
    返回页面顶部令牌卡片所需的全部状态信息。

    包含：是否存在令牌、脱敏值、到期时间、剩余天数、是否过期、是否即将过期。
    """
    info = {
        "present": False,
        "masked": "",
        "expireAt": None,
        "daysLeft": None,
        "hoursLeft": None,
        "expired": False,
        "expiringSoon": False,
        "mock": MOCK_MODE,
        "tokenFile": ELITECH_TOKEN_FILE,
    }
    try:
        token = load_token()
    except ElitechError:
        return info

    info["present"] = True
    info["masked"] = mask_token(token)
    expire = token_expire_at(token)
    if expire is None:
        info["expireAt"] = None
        return info

    now = datetime.now(TZ_CN)
    seconds_left = (expire - now).total_seconds()
    info["expireAt"] = expire.strftime("%Y-%m-%d %H:%M")
    info["daysLeft"] = int(seconds_left // 86400)
    info["hoursLeft"] = int(seconds_left // 3600)
    info["expired"] = seconds_left <= 0
    info["expiringSoon"] = 0 < seconds_left < 2 * 86400
    return info


# ===================================
# 平台接口调用
# ===================================


def api_request(token, method, path, body=None):
    """
    调用平台接口，返回解析后的 JSON。

    失败时抛 ElitechError：
        HTTP 401 → unauthorized=True，页面据此提示更新令牌
        其它错误 → 带上原始响应前 300 字符，便于排查
    """
    url = ELITECH_BASE + path
    headers = {
        "Authorization": "bearer " + token,
        "localeCode": "zh-CN",
        "Time-Zone": "Asia/Shanghai",
        "Accept": "application/json, text/plain, */*",
    }
    data = None
    if body is not None:
        data = json.dumps(body).encode("utf-8")
        headers["Content-Type"] = "application/json"

    req = urllib.request.Request(url, data=data, headers=headers, method=method)
    try:
        with urllib.request.urlopen(req, timeout=60) as resp:
            return json.loads(resp.read().decode("utf-8"))
    except urllib.error.HTTPError as e:
        text = e.read().decode("utf-8", "replace")
        if e.code == 401:
            raise ElitechError(
                "平台返回 401，访问令牌已失效。请重新登录 new.e-elitech.cn，"
                "复制 localStorage 中的 Access-Token 后在页面保存。",
                status=401,
                unauthorized=True,
            )
        raise ElitechError(
            "平台接口调用失败 HTTP %s：%s\n原始响应：%s" % (method, e.code, text[:300]),
            status=502,
        )
    except urllib.error.URLError as e:
        raise ElitechError("无法连接精创云平台：%s" % e.reason, status=502)
    except TimeoutError:
        raise ElitechError(
            "请求精创云平台超时（60 秒无响应），平台可能繁忙，请稍后重试。",
            status=504,
        )


def list_devices(token):
    """列出账号下的设备，用于核对 deviceId / deviceTypeId。"""
    result = api_request(token, "POST", "/api/device/Device/get/deviceList",
                         {"pageNum": 1, "pageSize": 100})
    devices = []
    for dev in (result.get("data") or {}).get("list") or []:
        devices.append({
            "id": dev.get("id"),
            "typeId": dev.get("typeId"),
            "deviceName": dev.get("deviceName"),
            "deviceTypeName": dev.get("deviceTypeName"),
            "deviceGuid": dev.get("deviceGuid"),
            "onlineFlag": dev.get("onlineFlag"),
        })
    return devices


def fetch_records(token, start_dt, end_dt, chunk_days=3, workers=4):
    """
    拉取任意时间段的原始采集记录（自动分段 + 并发请求 + 按 rowKey 去重 + 按时间正序）。

    分段原因：平台单次返回有上限（pageSize=1000），按 3 天切分可以保证
    每段 864 条以内只需一次请求；同时保留翻页兜底，防止平台侧截断。

    并发原因：平台单次请求约 3~4 秒，整月 11 段串行要 40 秒左右，
    4 路并发后约 10 秒，页面「扫描本月」才可接受。
    """
    if start_dt >= end_dt:
        return []

    # 先把时间轴切分成互不重叠的段
    segments = []
    cursor = start_dt
    while cursor < end_dt:
        seg_end = min(cursor + timedelta(days=chunk_days), end_dt)
        segments.append((cursor, seg_end))
        cursor = seg_end

    def request_page(start, end, body):
        """
        请求平台的一页数据。

        平台偶发 60 秒无响应，这里对超时和 5xx 重试一次；
        401（令牌失效）和 4xx 属于确定性错误，直接抛出不做无用重试。
        """
        path = "/api/data/attribute/device/chartData?" + urllib.parse.urlencode({
            "deviceId": ELITECH_DEVICE_ID,
            "deviceTypeId": ELITECH_DEVICE_TYPE_ID,
            "startTime": int(start.timestamp()),
            "endTime": int(end.timestamp()),
            "showAllProbe": 0,
        })
        last_error = None
        for attempt in range(2):
            try:
                return api_request(token, "POST", path, body)
            except ElitechError as e:
                last_error = e
                if e.unauthorized or (e.status and e.status < 500):
                    raise
                if attempt == 0:
                    time.sleep(1.5)
        raise last_error

    def load_segment(segment):
        """拉取一个时间段的全部数据（含翻页兜底）。"""
        start, end = segment
        chunk = {}
        page_num = 1
        while page_num <= 5:
            body = {"pageSize": 1000}
            if page_num > 1:
                body["pageNum"] = page_num
            result = request_page(start, end, body)
            if result.get("code") != 0:
                raise ElitechError(
                    "平台返回业务错误：%s" % json.dumps(result, ensure_ascii=False)[:400],
                    status=502,
                )
            rows = (result.get("data") or {}).get("data") or []
            if not rows:
                break
            before = len(chunk)
            for rec in rows:
                chunk[rec.get("rowKey")] = rec
            # 没有新增说明翻页无效（平台忽略 pageNum），直接结束本段
            if len(chunk) == before:
                break
            if len(rows) < body["pageSize"]:
                break
            page_num += 1
        return chunk

    records = {}
    if len(segments) <= 1 or workers <= 1:
        for segment in segments:
            records.update(load_segment(segment))
    else:
        with ThreadPoolExecutor(max_workers=min(workers, len(segments))) as pool:
            futures = [pool.submit(load_segment, segment) for segment in segments]
            for future in futures:
                records.update(future.result())
    return sorted(records.values(), key=lambda r: r.get("monitorTime") or "")


def fetch_day_records(token, target_date):
    """拉取某一天（00:00-23:59:59）的全部原始采集记录。"""
    day_start = datetime(target_date.year, target_date.month, target_date.day, 0, 0, 0, tzinfo=TZ_CN)
    day_end = day_start + timedelta(days=1) - timedelta(seconds=1)
    return fetch_records(token, day_start, day_end, chunk_days=1)


# ===================================
# 数据解析
# ===================================


def parse_monitor_time(text):
    """把 "2026-11-23 16:31:30(+08:00)" 解析成本地时区的 datetime。"""
    if not text:
        return None
    try:
        return datetime.strptime(text[:19], "%Y-%m-%d %H:%M:%S").replace(tzinfo=TZ_CN)
    except ValueError:
        return None


def extract_point(rec):
    """
    从一条采集记录中提取 (温度, 湿度)。

    温度探头单位是 ℃，湿度探头单位是 %RH；另有光照探头（Lux）需要忽略。
    探头数值可能为 null 或故障，取不到时返回 None。
    """
    temperature = None
    humidity = None
    for param in rec.get("paramDataModelList") or []:
        value = param.get("paramValue")
        if value in (None, "") or param.get("fault"):
            continue
        try:
            number = float(value)
        except (TypeError, ValueError):
            continue
        unit = (param.get("unitCode") or "").strip()
        code = (param.get("paramCode") or "").strip()
        if temperature is None and (unit in TEMP_UNITS or code in TEMP_PARAM_CODES):
            temperature = number
        elif humidity is None and (unit in HUMI_UNITS or code in HUMI_PARAM_CODES):
            humidity = number
    return temperature, humidity


def normalize_records(records):
    """
    把平台原始记录转换成统一结构，按时间正序返回。

    每个点的字段：
        key         平台 rowKey（同一点去重用）
        time        "YYYY-MM-DD HH:MM:SS"
        date        "YYYY-MM-DD"
        temperature 温度（可能为 None）
        humidity    湿度（可能为 None）
        ok          温湿度是否都有效（无效点只展示、不可导入）
    """
    points = []
    for rec in records:
        when = parse_monitor_time(rec.get("monitorTime"))
        if when is None:
            continue
        temperature, humidity = extract_point(rec)
        points.append({
            "key": rec.get("rowKey") or when.strftime("%Y%m%d%H%M%S"),
            "time": when.strftime("%Y-%m-%d %H:%M:%S"),
            "date": when.strftime("%Y-%m-%d"),
            "temperature": None if temperature is None else round(temperature, 2),
            "humidity": None if humidity is None else round(humidity, 2),
            "ok": temperature is not None and humidity is not None,
        })
    points.sort(key=lambda p: p["time"])
    return points


def group_by_date(points):
    """把采集点按日期分组，返回 {"2026-11-23": [点, ...]}。"""
    grouped = {}
    for point in points:
        grouped.setdefault(point["date"], []).append(point)
    return grouped


def day_stat(day_text, points):
    """
    汇总某一天的展示信息（只统计温湿度都有效的点）。

    返回：日期、采样条数、有效条数、首末采集时间、温湿度区间与均值。
    """
    valid = [p for p in points if p["ok"]]
    info = {
        "date": day_text,
        "points": len(points),
        "valid": len(valid),
        "first": valid[0]["time"][11:16] if valid else "",
        "last": valid[-1]["time"][11:16] if valid else "",
        "tMin": None, "tMax": None, "tAvg": None,
        "hMin": None, "hMax": None, "hAvg": None,
    }
    if not valid:
        return info
    temps = [p["temperature"] for p in valid]
    humis = [p["humidity"] for p in valid]
    info["tMin"] = round(min(temps), 2)
    info["tMax"] = round(max(temps), 2)
    info["tAvg"] = round(sum(temps) / len(temps), 2)
    info["hMin"] = round(min(humis), 2)
    info["hMax"] = round(max(humis), 2)
    info["hAvg"] = round(sum(humis) / len(humis), 2)
    return info


def build_daily_rows(points, target_date, room_name, room_id=None):
    """
    把一天的采集点汇总为一行温湿度记录（温度、湿度取日均值）。

    极值、样本数、采集起止时间和设备信息写入 remark，便于追溯。
    没有有效点时返回空列表。
    """
    valid = [p for p in points if p["ok"]]
    if not valid:
        return []

    temperatures = [p["temperature"] for p in valid]
    humidities = [p["humidity"] for p in valid]
    avg_t = round(sum(temperatures) / len(temperatures), 2)
    avg_h = round(sum(humidities) / len(humidities), 2)
    remark = (
        "精创云自动采集：采样 %d 条（%s - %s），"
        "温度 %.2f~%.2f℃，湿度 %.2f~%.2f%%RH，设备 %s（%s，GUID %s）"
        % (len(valid),
           valid[0]["time"][11:16], valid[-1]["time"][11:16],
           min(temperatures), max(temperatures), min(humidities), max(humidities),
           ELITECH_DEVICE_NAME, ELITECH_DEVICE_MODEL, ELITECH_DEVICE_GUID)
    )
    return [{
        "room_id": room_id,
        "record_date": target_date,
        "inspection_area": room_name,
        "temperature": avg_t,
        "humidity": avg_h,
        "recorder": RECORDER,
        "remark": remark,
        "point_count": len(valid),
        "mode": "daily",
        "time": "",
    }]


def build_raw_rows(points, target_date, room_name, room_id=None):
    """
    把每个有效采集点生成一行记录（record_date 相同，采集时间写在 remark）。

    备注格式固定，逐条导入时以「房间 + 日期 + 记录人 + 备注」查重，
    所以重复执行不会重复插入。
    """
    rows = []
    for point in points:
        if not point["ok"]:
            continue
        rows.append({
            "room_id": room_id,
            "record_date": target_date,
            "inspection_area": room_name,
            "temperature": point["temperature"],
            "humidity": point["humidity"],
            "recorder": RECORDER,
            "remark": "精创云自动采集：%s 采集，设备 %s（%s，GUID %s）"
                      % (point["time"], ELITECH_DEVICE_NAME,
                         ELITECH_DEVICE_MODEL, ELITECH_DEVICE_GUID),
            "point_count": 1,
            "mode": "raw",
            "time": point["time"],
        })
    return rows


# ===================================
# 本地缓存
# ===================================


def month_cache_path(month_text):
    """缓存文件路径：cache/points_<设备ID>_<YYYY-MM>.json。"""
    return os.path.join(CACHE_DIR, "points_%s_%s.json" % (ELITECH_DEVICE_ID, month_text))


def read_month_cache(month_text, ttl=None):
    """
    读取按月缓存，返回 (采集点列表, 缓存时间文本)；不存在或已过期时返回 (None, None)。

    ttl 为 None 时使用 CACHE_TTL；传 0 表示强制不使用缓存。
    """
    ttl = CACHE_TTL if ttl is None else ttl
    if ttl <= 0:
        return None, None
    path = month_cache_path(month_text)
    if not os.path.exists(path):
        return None, None
    try:
        with open(path, "r", encoding="utf-8") as f:
            payload = json.load(f)
        fetched = datetime.fromisoformat(payload["fetched_at"])
        if (datetime.now(TZ_CN) - fetched).total_seconds() > ttl:
            return None, None
        return payload.get("points") or [], payload["fetched_at"]
    except Exception:
        return None, None


def write_month_cache(month_text, points):
    """把某个月的采集点写入缓存（写入失败不影响主流程）。"""
    try:
        os.makedirs(CACHE_DIR, exist_ok=True)
        payload = {
            "fetched_at": datetime.now(TZ_CN).isoformat(timespec="seconds"),
            "month": month_text,
            "deviceId": ELITECH_DEVICE_ID,
            "points": points,
        }
        path = month_cache_path(month_text)
        tmp_path = path + ".tmp"
        with open(tmp_path, "w", encoding="utf-8") as f:
            json.dump(payload, f, ensure_ascii=False)
        os.replace(tmp_path, path)
    except Exception:
        pass


# ===================================
# 模拟数据（演示 / 联调用）
# ===================================


def mock_points_for_day(target_date):
    """
    按 5 分钟间隔生成一天 288 个模拟采集点。

    数值使用正弦波 + 伪随机抖动，同一天生成的数值固定（便于重复验证）。
    """
    import math
    import random

    seed = target_date.toordinal()
    rnd = random.Random(seed)
    points = []
    for minute in range(0, 24 * 60, 5):
        hour = minute // 60
        # 白天温度高、夜间温度低，幅度约 ±2℃
        base_t = 20 + 2 * math.sin((hour - 8) / 24 * 2 * math.pi)
        temperature = round(base_t + rnd.uniform(-0.4, 0.4), 1)
        humidity = round(55 + 4 * math.sin((hour - 12) / 24 * 2 * math.pi) + rnd.uniform(-1.5, 1.5), 1)
        when = "%s %02d:%02d:00" % (target_date.isoformat(), hour, minute % 60)
        points.append({
            "key": "mock-%s-%04d" % (target_date.strftime("%Y%m%d"), minute),
            "time": when,
            "date": target_date.isoformat(),
            "temperature": temperature,
            "humidity": humidity,
            "ok": True,
        })
    return points


def mock_points_for_month(year, month):
    """生成某个月的模拟采集点（只覆盖最近 MOCK_DAYS 天，未来日期不产生数据）。"""
    today = datetime.now(TZ_CN).date()
    earliest = today - timedelta(days=MOCK_DAYS)
    points = []
    cursor = date(year, month, 1)
    while cursor.month == month:
        if earliest <= cursor <= today:
            points.extend(mock_points_for_day(cursor))
        cursor += timedelta(days=1)
    return points


# ===================================
# 数据获取（带缓存与模拟分支）
# ===================================


def fetch_month_points(month_text, token=None, force=False):
    """
    获取某个月的全部采集点。

    参数：
        month_text  "YYYY-MM"
        token       访问令牌；为空时自动读取
        force       是否跳过缓存强制重新拉取

    返回：
        (采集点列表, 缓存时间文本 / "live" / "mock")

    说明：除磁盘缓存外还有一层进程内缓存（同一 TTL），
    页面连续切换日期时不必反复解析几 MB 的 JSON 文件。
    """
    year, month = parse_month(month_text)
    if MOCK_MODE:
        # 模拟数据与时间无关，直接按 (模式, 月份) 缓存一份即可
        memo = _MONTH_MEMO.get(("mock", month_text))
        if memo and not force:
            return memo[0], "mock"
        points = mock_points_for_month(year, month)
        _MONTH_MEMO[("mock", month_text)] = (points, datetime.now(TZ_CN), "mock")
        return points, "mock"

    now = datetime.now(TZ_CN)
    if not force:
        memo = _MONTH_MEMO.get(("live", month_text))
        if memo and (now - memo[1]).total_seconds() <= CACHE_TTL:
            return memo[0], memo[2]

        cached, fetched_at = read_month_cache(month_text)
        if cached is not None:
            _MONTH_MEMO[("live", month_text)] = (cached, now, fetched_at)
            return cached, fetched_at

    token = token or load_token()
    month_start = datetime(year, month, 1, 0, 0, 0, tzinfo=TZ_CN)
    next_month = datetime(year + (1 if month == 12 else 0), 1 if month == 12 else month + 1, 1,
                          tzinfo=TZ_CN)
    records = fetch_records(token, month_start, next_month, chunk_days=3)
    points = normalize_records(records)
    write_month_cache(month_text, points)
    _MONTH_MEMO[("live", month_text)] = (points, now, "live")
    return points, "live"


def fetch_day_points(day_text, token=None, force=False):
    """获取某一天的采集点，优先复用所在月份的缓存。"""
    month_text = day_text[:7]
    points, _ = fetch_month_points(month_text, token=token, force=force)
    return [p for p in points if p["date"] == day_text]


def parse_month(month_text):
    """解析 "YYYY-MM"，非法时抛 ElitechError。"""
    try:
        year, month = (int(x) for x in month_text.split("-")[:2])
        if not (1 <= month <= 12 and 2000 <= year <= 2100):
            raise ValueError
        return year, month
    except Exception:
        raise ElitechError("月份格式不正确：%s（应为 YYYY-MM）" % month_text, status=400)


# ===================================
# 数据库读写
# ===================================


def connect_db():
    """连接 ERP 数据库，缺少 pymysql 时给出安装提示。"""
    try:
        import pymysql
    except ImportError:
        raise ElitechError("缺少依赖 pymysql，请先执行：pip install pymysql", status=500)
    try:
        return pymysql.connect(
            host=DB_HOST, port=DB_PORT, user=DB_USER, password=DB_PASSWORD,
            database=DB_NAME, charset="utf8mb4", autocommit=False,
        )
    except Exception as e:
        raise ElitechError("数据库连接失败（%s:%s/%s）：%s" % (DB_HOST, DB_PORT, DB_NAME, e),
                           status=500)


def db_info():
    """返回数据库连接信息（页面展示用，不含密码）。"""
    return {"host": DB_HOST, "port": DB_PORT, "database": DB_NAME}


def resolve_room(conn, room_code=None):
    """按房间编码查询房间，返回 (room_id, room_name)。"""
    room_code = room_code or ROOM_CODE
    with conn.cursor() as cur:
        cur.execute(
            "SELECT room_id, room_name FROM room_info WHERE room_code = %s AND is_deleted = 0 LIMIT 1",
            (room_code,),
        )
        row = cur.fetchone()
    if not row:
        raise ElitechError("未找到房间编码 %s，请先在系统中维护该房间" % room_code, status=404)
    return row[0], row[1]


def _is_daily_remark(remark):
    """判断该行是不是「按天汇总」产生的（备注以「精创云自动采集：采样」开头）。"""
    return bool(re.match(r"^精创云自动采集：采样 \d+ 条", remark or ""))


def _is_raw_remark(remark):
    """判断该行是不是「逐条采集」产生的（备注含具体采集时间）。"""
    return bool(re.match(r"^精创云自动采集：\d{4}-\d{2}-\d{2} \d{2}:\d{2}:\d{2} 采集", remark or ""))


def fetch_imported_map(conn, room_id, recorder, start_date, end_date):
    """
    查询某房间在指定日期区间内已导入的精创云记录。

    返回 {"2026-11-23": {"daily": 1, "raw": 0, "remarks": [...]}}，
    用于页面给每一天打「未导入 / 部分导入 / 已导入」标记。
    """
    with conn.cursor() as cur:
        cur.execute(
            "SELECT record_date, remark FROM temperature_humidity_record "
            "WHERE room_id = %s AND recorder = %s AND is_deleted = 0 "
            "AND record_date BETWEEN %s AND %s",
            (room_id, recorder, start_date, end_date),
        )
        rows = cur.fetchall()

    result = {}
    for record_date, remark in rows:
        key = record_date.isoformat() if hasattr(record_date, "isoformat") else str(record_date)
        item = result.setdefault(key, {"daily": 0, "raw": 0, "remarks": []})
        if _is_daily_remark(remark):
            item["daily"] += 1
        elif _is_raw_remark(remark):
            item["raw"] += 1
        else:
            # 人工录入或其它来源的记录，单独计数，不参与精创云导入状态判断
            item.setdefault("other", 0)
            item["other"] += 1
        item["remarks"].append(remark or "")
    return result


def upsert_rows(conn, rows, match_remark=False):
    """
    查重后更新或插入，返回 (新增数, 更新数)。

    查重规则必须与写入形态严格对齐，否则会出现「汇总行覆盖逐条行」的脏数据：
        按天汇总模式（match_remark=False）：房间 + 日期 + 记录人 + 备注是汇总格式
        原始逐条模式（match_remark=True）：房间 + 日期 + 记录人 + 备注完全一致

    说明：汇总行的备注固定以「精创云自动采集：采样 N 条」开头，用 LIKE 前缀
    限定只会命中历史汇总行，不会把人工录入或逐条采集的行当成同一条。
    """
    inserted = updated = 0
    daily_pattern = "精创云自动采集：采样 %"
    with conn.cursor() as cur:
        for row in rows:
            where = "room_id = %s AND record_date = %s AND recorder = %s AND is_deleted = 0"
            params = [row["room_id"], row["record_date"], row["recorder"]]
            if match_remark:
                where += " AND remark = %s"
                params.append(row["remark"])
            else:
                where += " AND remark LIKE %s"
                params.append(daily_pattern)
            cur.execute(
                "SELECT id FROM temperature_humidity_record WHERE " + where + " ORDER BY id DESC LIMIT 1",
                tuple(params),
            )
            exist = cur.fetchone()
            if exist:
                cur.execute(
                    "UPDATE temperature_humidity_record SET inspection_area = %s, temperature = %s, "
                    "humidity = %s, remark = %s, updated_time = NOW(), is_deleted = 0 WHERE id = %s",
                    (row["inspection_area"], row["temperature"], row["humidity"], row["remark"], exist[0]),
                )
                updated += 1
            else:
                cur.execute(
                    "INSERT INTO temperature_humidity_record "
                    "(room_id, record_date, inspection_area, temperature, humidity, recorder, remark, "
                    "created_time, is_deleted) VALUES (%s, %s, %s, %s, %s, %s, %s, NOW(), 0)",
                    (row["room_id"], row["record_date"], row["inspection_area"],
                     row["temperature"], row["humidity"], row["recorder"], row["remark"]),
                )
                inserted += 1
    return inserted, updated
