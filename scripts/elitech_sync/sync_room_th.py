#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
精创云（new.e-elitech.cn）温湿度数据同步脚本

功能：
    从精创云平台按天读取温湿度记录仪的采集数据，汇总后写入 ERP 的
    temperature_humidity_record 表（房间温湿度记录表）。

设计说明：
    1. 不侵入 ERP 后端，独立运行，可由 Windows 计划任务定时调用。
    2. 平台按 5 分钟一条上报，而 ERP 表只有 record_date（无采集时间），
       默认按天汇总成一条：温度/湿度取日均值，极值和样本数写入 remark。
    3. 支持 --mode raw 按原始采集点逐条写入（一天多行，record_date 相同），
       仅在确认前端能接受重复日期时使用。
    4. 写库前按 房间+日期+记录人 查重，存在则更新，保证重复执行幂等。
    5. 需要人工挑选日期、逐条勾选后再导入时，使用同目录的网页控制台：
       python th_console.py（或本脚本的 --serve 参数）。

依赖：
    Python 3.9+，pymysql（pip install pymysql）

示例：
    # 预览昨天数据，不写库（默认行为）
    python sync_room_th.py

    # 预览指定日期
    python sync_room_th.py --date 2026-11-23

    # 写入昨天数据到本地库
    python sync_room_th.py --commit

    # 写入今天已经产生的数据（手动补数时用）
    python sync_room_th.py --date today --commit

    # 打开网页控制台（可更新令牌、按天/逐条勾选导入）
    python sync_room_th.py --serve

    # 列出账号下的设备，确认 deviceId / deviceTypeId
    python sync_room_th.py --list-devices
"""

import argparse
import json
import sys
from datetime import date, datetime, timedelta

import elitech_client as client

# ===================================
# 命令行参数
# ===================================


def parse_args(argv):
    """解析命令行参数。"""
    parser = argparse.ArgumentParser(description="同步精创云温湿度数据到 ERP 房间温湿度记录表")
    parser.add_argument("--date", default="yesterday",
                        help="目标日期：yyyy-MM-dd、yesterday（默认）或 today")
    parser.add_argument("--commit", action="store_true",
                        help="真正写入数据库；不加此参数时只预览")
    parser.add_argument("--mode", choices=["daily", "raw"], default="daily",
                        help="daily=按天汇总一行（默认）；raw=逐条写入原始采集点")
    parser.add_argument("--dump", metavar="FILE",
                        help="把当天拉取的原始数据保存为 JSON，便于排查")
    parser.add_argument("--list-devices", action="store_true", help="列出账号下的设备后退出")
    parser.add_argument("--serve", action="store_true", help="启动本地网页控制台（可更新令牌、勾选导入）")
    parser.add_argument("--port", type=int, default=8765, help="网页控制台端口（默认 8765）")
    parser.add_argument("--no-browser", action="store_true", help="启动网页控制台时不自动打开浏览器")
    return parser.parse_args(argv)


def resolve_target_date(text):
    """把 today / yesterday / yyyy-MM-dd 解析成日期。"""
    today = datetime.now(client.TZ_CN).date()
    if text == "today":
        return today
    if text == "yesterday":
        return today - timedelta(days=1)
    try:
        return date.fromisoformat(text)
    except ValueError:
        raise client.ElitechError("日期格式不正确：%s（应为 yyyy-MM-dd）" % text, status=400)


# ===================================
# 主流程
# ===================================


def run_sync(args):
    """执行一次同步：取数 → 组装行 → 预览或写库。"""
    token = client.load_token()

    expire = client.token_expire_at(token)
    if expire:
        days_left = (expire - datetime.now(client.TZ_CN)).days
        print("令牌到期时间：%s（剩余 %d 天）" % (expire.strftime("%Y-%m-%d %H:%M"), days_left))
        if days_left < 2:
            print("警告：令牌即将过期，请及时更新 token.txt 或使用网页控制台更新。", file=sys.stderr)

    target_date = resolve_target_date(args.date)
    records = client.fetch_day_records(token, target_date)
    points = client.normalize_records(records)
    print("平台返回原始采集记录 %d 条（%s）" % (len(records), target_date))

    if args.dump:
        with open(args.dump, "w", encoding="utf-8") as f:
            json.dump(records, f, ensure_ascii=False, indent=1)
        print("原始数据已保存到 %s" % args.dump)

    day_points = [p for p in points if p["date"] == target_date.isoformat()]
    if not any(p["ok"] for p in day_points):
        print("当天没有可写入的温湿度数据（设备离线或未产生记录）")
        return 0

    conn = client.connect_db()
    try:
        room_id, room_name = client.resolve_room(conn)
        print("目标房间：%s（room_id=%s）" % (room_name, room_id))

        if args.mode == "raw":
            rows = client.build_raw_rows(day_points, target_date, room_name, room_id)
        else:
            rows = client.build_daily_rows(day_points, target_date, room_name, room_id)

        for index, row in enumerate(rows):
            if index >= 3 and len(rows) > 5:
                if index == len(rows) - 1:
                    print("  ...（其余 %d 条省略）" % (len(rows) - 4))
                else:
                    continue
            print("准备写入：日期=%s 温度=%s 湿度=%s 采样=%s"
                  % (row["record_date"], row["temperature"], row["humidity"], row["point_count"]))
            print("  备注：%s" % row["remark"])

        if not args.commit:
            print("\n当前为预览模式，未写库。确认无误后加 --commit 参数执行写入。")
            return 0

        inserted, updated = client.upsert_rows(conn, rows, match_remark=(args.mode == "raw"))
        conn.commit()
        print("写入完成：新增 %d 条，更新 %d 条" % (inserted, updated))
        return 0
    finally:
        conn.close()


def main(argv=None):
    """入口：分发到设备列表、网页控制台或同步流程。"""
    args = parse_args(argv)

    if args.serve:
        import th_console
        serve_args = ["--port", str(args.port)]
        if args.no_browser:
            serve_args.append("--no-browser")
        return th_console.main(serve_args)

    try:
        if args.list_devices:
            for dev in client.list_devices(client.load_token()):
                print("deviceId=%s deviceTypeId=%s 名称=%s 型号=%s GUID=%s 在线=%s"
                      % (dev["id"], dev["typeId"], dev["deviceName"],
                         dev["deviceTypeName"], dev["deviceGuid"], dev["onlineFlag"]))
            return 0
        return run_sync(args)
    except client.ElitechError as e:
        print(e.message, file=sys.stderr)
        return 1


if __name__ == "__main__":
    try:
        sys.stdout.reconfigure(encoding="utf-8", errors="replace")
        sys.stderr.reconfigure(encoding="utf-8", errors="replace")
    except Exception:
        pass
    sys.exit(main())
