-- ===================================
-- 成品入库单关联信息补数：计划编号 / 计划标题
-- 背景：
--   早期自动生成的成品入库单未写入 plan_number / plan_title，列表页“关联生产计划编号/
--   标题”为空。成品入库单通过 work_order_id 关联工单，工单再关联生产计划；
--   计划编号只能从 production_plan.plan_number 取（work_order.plan_number 非表字段）。
-- 规则：
--   仅补齐为空的字段，不覆盖单据已有值；不处理已软删除的入库单。
--   关联制剂名称非 stock_in 表字段（查询时按工单回填），无需在库内补数。
-- 幂等：可重复执行，结果一致。
-- ===================================

UPDATE stock_in si
JOIN work_order wo ON wo.work_order_id = si.work_order_id
LEFT JOIN production_plan pp ON pp.id = wo.plan_id
SET si.plan_number = COALESCE(NULLIF(si.plan_number, ''), pp.plan_number),
    si.plan_title  = COALESCE(NULLIF(si.plan_title, ''), pp.plan_name, NULLIF(wo.plan_name, ''))
WHERE si.in_type = '成品入库'
  AND si.work_order_id IS NOT NULL
  AND si.is_deleted = 0;

-- 校验：仍存在计划编号为空的成品入库单（工单无关联计划属正常情况），用于人工确认
SELECT si.in_id, si.in_code, si.work_order_code, si.plan_number, si.plan_title
  FROM stock_in si
  LEFT JOIN work_order wo ON wo.work_order_id = si.work_order_id
  LEFT JOIN production_plan pp ON pp.id = wo.plan_id
 WHERE si.in_type = '成品入库'
   AND si.work_order_id IS NOT NULL
   AND si.is_deleted = 0
   AND si.plan_number IS NULL
   AND pp.plan_number IS NOT NULL;
