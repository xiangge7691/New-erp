#!/usr/bin/env python
# -*- coding: utf-8 -*-
"""
成品入库单关联计划信息补数脚本

执行 src/main/resources/Data/migration/fix_stock_in_finished_relations.sql：
    1. 按工单与生产计划补齐 stock_in.plan_number / plan_title（仅补空值，幂等）；
    2. 执行前后输出待补数与剩余为空的成品入库单，便于核对。

用法：
    set ERP_DB_PASSWORD=****** && python scripts/apply_stock_in_finished_relations_fix.py --target test
    set ERP_DB_PASSWORD=****** && python scripts/apply_stock_in_finished_relations_fix.py --target prod

目标库：
    test = 192.168.5.100/erp_db（测试库）
    prod = 8.148.27.237/erp_db1（线上库，仅执行本补数脚本，不写入测试数据）

数据库口令一律从环境变量读取，禁止写入仓库：
    ERP_DB_PASSWORD          连接口令（两个目标共用，库不同口令不同时按目标分别设置）
    ERP_PROD_DB_PASSWORD     可选，线上库专用口令，优先于 ERP_DB_PASSWORD
    ERP_DB_USER / ERP_DB_HOST 可选，覆盖默认账号与主机
"""
import argparse
import os
import sys

import pymysql

BASE_DIR = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SQL_PATH = os.path.join(BASE_DIR, 'src', 'main', 'resources', 'Data', 'migration',
                        'fix_stock_in_finished_relations.sql')

TARGETS = {
    'test': dict(host='192.168.5.100', port=3306, user='root',
                 password_env='ERP_DB_PASSWORD', database='erp_db'),
    'prod': dict(host='8.148.27.237', port=3306, user='erp_db1',
                 password_env='ERP_PROD_DB_PASSWORD', database='erp_db1'),
}

PRE_CHECK = """
SELECT COUNT(*) FROM stock_in si
 JOIN work_order wo ON wo.work_order_id = si.work_order_id
 LEFT JOIN production_plan pp ON pp.id = wo.plan_id
 WHERE si.in_type = '成品入库' AND si.work_order_id IS NOT NULL
   AND si.is_deleted = 0
   AND (si.plan_number IS NULL OR si.plan_number = '')
   AND pp.plan_number IS NOT NULL
"""

POST_CHECK = """
SELECT si.in_id, si.in_code, si.work_order_code, si.plan_number, si.plan_title
  FROM stock_in si
  LEFT JOIN work_order wo ON wo.work_order_id = si.work_order_id
  LEFT JOIN production_plan pp ON pp.id = wo.plan_id
 WHERE si.in_type = '成品入库' AND si.work_order_id IS NOT NULL
   AND si.is_deleted = 0
   AND (si.plan_number IS NULL OR si.plan_number = '')
   AND pp.plan_number IS NOT NULL
"""


def load_statements(path):
    """按 ASCII 分号拆分 SQL（脚本内注释使用全角分号，不会误拆）"""
    with open(path, encoding='utf-8') as f:
        sql = f.read()
    return [s.strip() for s in sql.split(';') if s.strip()]


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--target', choices=sorted(TARGETS), required=True)
    args = parser.parse_args()
    target = TARGETS[args.target]
    password = os.environ.get(target['password_env']) or os.environ.get('ERP_DB_PASSWORD')
    if not password:
        print('缺少数据库口令：请设置环境变量 ' + target['password_env']
              + '（或 ERP_DB_PASSWORD）', file=sys.stderr)
        sys.exit(2)
    conf = dict(
        host=os.environ.get('ERP_DB_HOST', target['host']),
        port=int(os.environ.get('ERP_DB_PORT', str(target['port']))),
        user=os.environ.get('ERP_DB_USER', target['user']),
        password=password,
        database=os.environ.get('ERP_DB_NAME', target['database']),
    )

    conn = pymysql.connect(charset='utf8mb4', autocommit=False, **conf)
    try:
        with conn.cursor() as cur:
            cur.execute(PRE_CHECK)
            before = cur.fetchone()[0]
            print(f'[{args.target}] 待补数成品入库单：{before} 行')

            affected = 0
            for stmt in load_statements(SQL_PATH):
                # 去掉行首注释后再判断，只执行 UPDATE；校验 SELECT 由下方 POST_CHECK 统一处理
                body = '\n'.join(line for line in stmt.splitlines()
                                 if not line.strip().startswith('--')).strip()
                if not body.upper().startswith('UPDATE'):
                    continue
                affected += cur.execute(body)
            conn.commit()
            print(f'[{args.target}] 已更新：{affected} 行')

            cur.execute(POST_CHECK)
            remaining = cur.fetchall()
            print(f'[{args.target}] 补数后仍有计划编号缺口：{len(remaining)} 行')
            for row in remaining[:20]:
                print('   ', row)
    except Exception:
        conn.rollback()
        raise
    finally:
        conn.close()


if __name__ == '__main__':
    try:
        main()
    except Exception as exc:  # noqa: BLE001
        print(f'执行失败：{exc}', file=sys.stderr)
        sys.exit(1)
