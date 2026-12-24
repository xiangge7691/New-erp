#!/usr/bin/env python
# -*- coding: utf-8 -*-
"""
清理生产任务 GD202612240001 排产工序行的计划加工数量（邵阳库 8.148.27.237/erp_db_shaoyang）

背景：
    实际生产页登记第 1 道工序时，前端自动调用排产草稿保存（ensurePlanIdExists），
    请求未携带 planQty，后端排产保存以工单批量 7000 兜底写入 work_order_process_plan.plan_qty。
    排产的计划加工数量不应取自工单计划数量，需置空由用户在排产页手工填写，
    实际生产页的默认计划加工数量再从排产取值。

安全约束：
    1. 目标库硬校验为 8.148.27.237/erp_db_shaoyang；
    2. 默认 dry-run，只打印变更集；传 --apply 才执行；
    3. apply 时先导出备份 SQL（计划行 UPDATE 回滚语句）；
    4. 更新在同一事务内执行，失败自动回滚；
    5. 幂等：计划行 plan_qty 已全部为空时直接提示并退出。

用法：
    python -I scripts/cleanup_gd202612240001_plan_qty.py           # 预演
    python -I scripts/cleanup_gd202612240001_plan_qty.py --apply   # 执行
"""
import os
import sys
from datetime import date, datetime
from decimal import Decimal

import pymysql

TARGET = dict(host='8.148.27.237', port=3306, user='erp_db_shaoyang',
              password=os.environ.get('ERP_SHAOYANG_PASSWORD', '89749050'),
              database='erp_db_shaoyang')

WORK_ORDER_CODE = 'GD202612240001'
OPERATOR_ID = 1

BASE_DIR = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT_DIR = os.path.join(BASE_DIR, 'deliverables', 'gd202612240001-cleanup')
BACKUP_PATH = os.path.join(OUT_DIR, 'backup-20261224-plan-qty.sql')
LOG_PATH = os.path.join(OUT_DIR, 'apply-log-20261224.txt')


def log(msg):
    line = f'[{datetime.now():%Y-%m-%d %H:%M:%S}] {msg}'
    print(line)
    with open(LOG_PATH, 'a', encoding='utf-8') as f:
        f.write(line + '\n')


def lit(v):
    if v is None:
        return 'NULL'
    if isinstance(v, bool):
        return '1' if v else '0'
    if isinstance(v, (int, float, Decimal)):
        return str(v)
    if isinstance(v, datetime):
        return "'" + v.strftime('%Y-%m-%d %H:%M:%S') + "'"
    if isinstance(v, date):
        return "'" + v.strftime('%Y-%m-%d') + "'"
    if isinstance(v, (bytes, bytearray)):
        return '0x' + bytes(v).hex()
    s = str(v).replace('\\', '\\\\').replace("'", "\\'").replace('\n', '\\n').replace('\r', '\\r')
    return "'" + s + "'"


def fetch(cur, sql, args=None):
    cur.execute(sql, args or ())
    return cur.fetchall()


def update_sql(table, pk, row):
    sets = ', '.join(f'`{c}`={lit(v)}' for c, v in row.items() if c != pk)
    return f'UPDATE `{table}` SET {sets} WHERE `{pk}`={lit(row[pk])};'


def main():
    try:
        sys.stdout.reconfigure(encoding='utf-8')
    except Exception:
        pass
    apply = '--apply' in sys.argv
    os.makedirs(OUT_DIR, exist_ok=True)

    if TARGET['host'] != '8.148.27.237' or TARGET['database'] != 'erp_db_shaoyang':
        print('目标库校验失败（只允许 8.148.27.237/erp_db_shaoyang），终止')
        sys.exit(1)

    conn = pymysql.connect(charset='utf8mb4', connect_timeout=10, read_timeout=120,
                           autocommit=False, **TARGET)
    cur = conn.cursor(pymysql.cursors.DictCursor)

    orders = fetch(cur, 'SELECT * FROM work_order WHERE work_order_code=%s', (WORK_ORDER_CODE,))
    if not orders:
        raise SystemExit(f'工单 {WORK_ORDER_CODE} 不存在，终止')
    work_order = orders[0]
    wo_id = work_order['work_order_id']
    if work_order['is_deleted'] != 0:
        raise SystemExit(f'工单 {WORK_ORDER_CODE} 已删除，终止')

    plans = fetch(cur, 'SELECT * FROM work_order_process_plan WHERE work_order_id=%s AND is_deleted=0 '
                       'ORDER BY step_order', (wo_id,))
    if not plans:
        raise SystemExit(f'工单 {WORK_ORDER_CODE} 无工序计划行，终止')

    # 幂等检查：计划行存在且 plan_qty 已全为空
    if all(p['plan_qty'] is None for p in plans):
        print('目标计划行 plan_qty 已全部为空，疑似已执行过，未做任何修改')
        conn.close()
        return

    print('=== 变更集 ===')
    print(f'工单 {WORK_ORDER_CODE} id={wo_id} 计划数量(batch_qty)={work_order["batch_qty"]}')
    for p in plans:
        print(f'UPDATE work_order_process_plan id={p["id"]} 工序顺序={p["step_order"]} '
              f'plan_qty {p["plan_qty"]} -> NULL')

    # 备份 SQL：整行回滚语句
    lines = [
        f'-- {WORK_ORDER_CODE} 排产计划加工数量清理前备份（8.148.27.237/erp_db_shaoyang）',
        f'-- 生成时间：{datetime.now():%Y-%m-%d %H:%M:%S}',
        '-- 回滚：恢复各计划行 plan_qty 等原始字段',
        '',
    ]
    for p in plans:
        lines.append(f'-- work_order_process_plan id={p["id"]}')
        lines.append(update_sql('work_order_process_plan', 'id', p))
    lines.append('')
    backup_sql = '\n'.join(lines)

    if not apply:
        print('\n[dry-run] 未执行任何写入。确认后加 --apply 执行。')
        print(f'[dry-run] 备份 SQL 长度 {len(backup_sql)} 字符，apply 时写入 {BACKUP_PATH}')
        conn.close()
        return

    with open(BACKUP_PATH, 'w', encoding='utf-8') as f:
        f.write(backup_sql)
    log(f'备份已写入 {BACKUP_PATH}')

    now = datetime.now().replace(microsecond=0)
    plan_ids = [p['id'] for p in plans]
    ph = ','.join(['%s'] * len(plan_ids))
    try:
        with conn.cursor() as c:
            c.execute(f'UPDATE work_order_process_plan SET plan_qty=NULL, version=version+1, '
                      f'updated_by=%s, updated_time=%s WHERE id IN ({ph}) AND work_order_id=%s',
                      (OPERATOR_ID, now, *plan_ids, wo_id))
            log(f'work_order_process_plan plan_qty 置空 {c.rowcount} 行')
        conn.commit()
        log('事务提交成功')
    except Exception as e:  # noqa: BLE001
        conn.rollback()
        log(f'执行失败，已回滚：{e}')
        raise
    finally:
        conn.close()


if __name__ == '__main__':
    main()
