-- ===================================
-- 工单状态修复：审核放行后自动入库未推进到“已入库”
-- 背景：
--   审核放行通过后会回填 audit_release_time（状态→已放行），并自动生成成品入库单、
--   回填 inbound_time；旧版状态推导固定优先“已放行”，导致自动入库后工单仍停留在
--   “已放行”，生产任务页无法归档（仅“已入库”可归档）。
-- 规则（与 WorkOrderStatusPolicy.resolve 一致）：
--   inbound_time 有值且不早于 audit_release_time → 已入库；
--   inbound_time 早于 audit_release_time（先入库后放行）→ 保持已放行。
-- 幂等：可重复执行，结果一致。
-- ===================================

UPDATE work_order
SET current_status = '已入库',
    updated_time = NOW()
WHERE is_deleted = 0
  AND archive_time IS NULL
  AND (current_status IS NULL OR current_status NOT IN ('已归档', '异常', '不合格', '作废'))
  AND inbound_time IS NOT NULL
  AND audit_release_time IS NOT NULL
  AND inbound_time >= audit_release_time
  AND current_status <> '已入库';

-- 校验：放行后入库（入库时间不早于放行时间）但状态仍不是“已入库”的工单，应为 0 行
SELECT work_order_id, work_order_code, current_status, audit_release_time, inbound_time
  FROM work_order
 WHERE is_deleted = 0
   AND archive_time IS NULL
   AND inbound_time IS NOT NULL
   AND audit_release_time IS NOT NULL
   AND inbound_time >= audit_release_time
   AND current_status <> '已入库';
