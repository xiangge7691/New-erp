#!/usr/bin/env python
# -*- coding: utf-8 -*-
"""
执行盘点明细手工添加标识列迁移（add_check_order_detail_manual_add.sql）

目标库（仅测试库）：
    test = 8.134.48.54 / erp_db

安全约束：
    1. 仅允许 --target test，硬校验库名 erp_db，拒绝其它库；
    2. 默认 dry-run，只打印是否缺少列；传 --apply 才执行 ALTER；
    3. 幂等：列已存在时直接退出。

用法：
    python -I scripts/apply_check_order_detail_manual_add.py --target test
    python -I scripts/apply_check_order_detail_manual_add.py --target test --apply
"""
import argparse
import os
import sys

import pymysql

TARGETS = {
    'test': dict(host='8.134.48.54', port=3306, user='erp_db',
                 database='erp_db', charset='utf8mb4', connect_timeout=15),
}

ALTER_SQL = (
    "ALTER TABLE `check_order_detail` "
    "ADD COLUMN `manual_add` TINYINT NOT NULL DEFAULT 0 "
    "COMMENT '是否手工添加的物料明细：1是/0否' AFTER `unit`"
)


def has_column(cur, database):
    cur.execute(
        "SELECT COUNT(*) FROM information_schema.COLUMNS "
        "WHERE TABLE_SCHEMA = %s AND TABLE_NAME = 'check_order_detail' AND COLUMN_NAME = 'manual_add'",
        (database,))
    return cur.fetchone()[0] > 0


def main():
    parser = argparse.ArgumentParser(description='盘点明细 manual_add 列迁移（仅测试库）')
    parser.add_argument('--target', required=True, choices=['test'], help='目标库（仅支持 test）')
    parser.add_argument('--apply', action='store_true', help='执行迁移（默认 dry-run）')
    args = parser.parse_args()

    cfg = dict(TARGETS[args.target])
    cfg['password'] = os.environ.get('ERP_DB_PASSWORD', '89749050')
    if cfg['database'] != 'erp_db':
        raise SystemExit('拒绝执行：目标库不是 erp_db')
    print(f"目标库：{cfg['host']}:{cfg['port']}/{cfg['database']}")

    conn = pymysql.connect(**cfg)
    try:
        cur = conn.cursor()
        if has_column(cur, cfg['database']):
            print('manual_add 列已存在，无需迁移')
            return
        if not args.apply:
            print('dry-run：缺少 manual_add 列，需执行：')
            print('  ' + ALTER_SQL)
            print('确认后追加 --apply 执行')
            return
        cur.execute(ALTER_SQL)
        conn.commit()
        print('迁移完成：已添加 manual_add 列')
    finally:
        conn.close()


if __name__ == '__main__':
    main()
