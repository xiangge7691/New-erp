-- ===================================
-- 回滚：生产工序中间品请检门禁
-- ===================================

DROP INDEX `idx_inspection_task_gate` ON `inspection_task`;

ALTER TABLE `inspection_task`
  DROP COLUMN `step_order`,
  DROP COLUMN `process_type_id`;

ALTER TABLE `inspection_request`
  DROP COLUMN `gate_flag`,
  DROP COLUMN `step_order`,
  DROP COLUMN `process_type_id`;

ALTER TABLE `work_order_process_plan`
  DROP COLUMN `intermediate_inspection_items`,
  DROP COLUMN `require_intermediate_inspection`;

ALTER TABLE `preparation_process_template`
  DROP COLUMN `intermediate_inspection_items`,
  DROP COLUMN `require_intermediate_inspection`;
